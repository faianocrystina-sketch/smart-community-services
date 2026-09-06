package com.community.billing;

import com.community.auth.Access;
import com.community.auth.Actor;
import com.community.common.ApiException;
import com.community.common.Input;
import com.community.common.Notifications;
import com.community.household.Pages;
import com.community.persistence.Db;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class BillingService {
    private static final String BILLS = "SELECT b.*,CONCAT(h.building,' · ',h.unit,' · ',h.room) house_label,(b.total_amount-b.paid_amount) outstanding_amount FROM bills b JOIN houses h ON h.id=b.house_id ";
    private static final String PAYMENTS = "SELECT p.*,u.display_name registered_by_name,r.display_name reviewed_by_name FROM payment_records p JOIN users u ON u.id=p.registered_by LEFT JOIN users r ON r.id=p.reviewed_by ";
    private static final String DISPUTES = "SELECT d.*,u.display_name resident_name FROM bill_disputes d JOIN users u ON u.id=d.resident_id ";
    private final Db db;
    private final Actor actor;
    private final Access access;
    private final Notifications notifications;

    public BillingService(Db db, Actor actor, Access access, Notifications notifications) {
        this.db = db;
        this.actor = actor;
        this.access = access;
        this.notifications = notifications;
    }

    public Map<String, Object> list(int page, int size, String period, String status, Long houseId) {
        var user = actor.current();
        boolean finance = access.has(user, "FINANCE");
        if (!finance) {
            requireResidentManager(user);
            if (houseId != null && houseId.longValue() != Input.id(user, "houseId")) throw ApiException.forbidden();
            houseId = Input.id(user, "houseId");
        }
        int offset = Pages.offset(page, size);
        String where = "WHERE (#{p.house} IS NULL OR b.house_id=#{p.house}) AND (#{p.period}='' OR b.period=#{p.period}) AND (#{p.status}='' OR b.status=#{p.status}) ";
        var rows = db.list(BILLS + where + "ORDER BY b.period DESC,b.id DESC LIMIT #{p.size} OFFSET #{p.offset}", "house", houseId, "period", period, "status", status, "size", size, "offset", offset).stream().map(Money::row).toList();
        Number total = (Number) db.one("SELECT COUNT(*) total FROM bills b " + where, "house", houseId, "period", period, "status", status).get("total");
        return Pages.result(rows, total, page, size);
    }

    /** Authorized bill facts for both REST and the assistant's restricted tool set. */
    public Map<String, Object> detail(long id) {
        var user = actor.current();
        String latest = currentRead();
        var bill = Input.required(db.one(BILLS + "WHERE b.id=#{p.id}" + latest, "id", id));
        authorize(bill, user);
        bill.put("items", db.list("SELECT id,rule_id,rule_code,rule_name,rule_version,unit,unit_price,quantity,amount,description FROM bill_items WHERE bill_id=#{p.id} ORDER BY id" + latest, "id", id));
        bill.put("adjustments", db.list("SELECT x.id,x.kind,x.amount,x.reason,u.display_name actor_name,x.payment_id,x.created_at FROM bill_adjustments x JOIN users u ON u.id=x.actor_id WHERE x.bill_id=#{p.id} ORDER BY x.id" + latest, "id", id));
        bill.put("payments", db.list(PAYMENTS + "WHERE p.bill_id=#{p.id} ORDER BY p.id DESC" + latest, "id", id));
        bill.put("disputes", db.list(DISPUTES + "WHERE d.bill_id=#{p.id} ORDER BY d.id DESC" + latest, "id", id));
        return Money.row(bill);
    }

    public Map<String, Object> comparison(long id) {
        return comparison(id, null);
    }

    public Map<String, Object> comparison(long id, Long previousId) {
        var user = actor.current();
        var current = Input.required(db.one(BILLS + "WHERE b.id=#{p.id}", "id", id));
        authorize(current, user);
        Map<String, Object> previous = previousId == null
            ? db.one(BILLS + "WHERE b.house_id=#{p.house} AND b.period<#{p.period} ORDER BY b.period DESC,b.id DESC LIMIT 1", "house", current.get("houseId"), "period", current.get("period"))
            : Input.required(db.one(BILLS + "WHERE b.id=#{p.id}", "id", previousId));
        if (previous != null) {
            authorize(previous, user);
            if (!previous.get("houseId").equals(current.get("houseId")) || Input.id(previous, "id") == id) throw ApiException.bad("只能对比同一房屋的不同账单");
        }
        var differences = new LinkedHashMap<String, Map<String, Object>>();
        addItems(differences, id, "currentAmount");
        if (previous != null) addItems(differences, Input.id(previous, "id"), "previousAmount");
        BigDecimal currentAdjustment = Money.value(current.get("totalAmount")).subtract(Money.value(current.get("originalAmount")));
        BigDecimal previousAdjustment = previous == null ? BigDecimal.ZERO : Money.value(previous.get("totalAmount")).subtract(Money.value(previous.get("originalAmount")));
        if (currentAdjustment.signum() != 0 || previousAdjustment.signum() != 0) {
            var adjustment = differenceRow("_ADJUSTMENTS_", "已记录收费调整");
            adjustment.put("currentAmount", currentAdjustment);
            adjustment.put("previousAmount", previousAdjustment);
            differences.put("_ADJUSTMENTS_", adjustment);
        }
        for (var difference : differences.values()) difference.put("difference", Money.value(difference.get("currentAmount")).subtract(Money.value(difference.get("previousAmount"))));
        var result = new LinkedHashMap<String, Object>();
        BigDecimal currentAmount = Money.value(current.get("totalAmount"));
        BigDecimal previousAmount = previous == null ? new BigDecimal("0.00") : Money.value(previous.get("totalAmount"));
        result.put("billId", id);
        result.put("previousBillId", previous == null ? null : previous.get("id"));
        result.put("currentPeriod", current.get("period"));
        result.put("previousPeriod", previous == null ? null : previous.get("period"));
        result.put("currentAmount", currentAmount);
        result.put("previousAmount", previousAmount);
        result.put("difference", currentAmount.subtract(previousAmount));
        result.put("items", new ArrayList<>(differences.values()));
        return Money.row(result);
    }

    @Transactional
    public Map<String, Object> dispute(long id, Map<String, Object> body) {
        var user = actor.role("RESIDENT");
        String content = Input.text(body, "content", 3000);
        var bill = lockBill(id);
        // Locking family read observes any departure/expiry that occurred before obtaining the bill lock.
        requireCurrentHouseManager(user, Input.id(bill, "houseId"));
        if (db.one("SELECT id FROM bill_disputes WHERE bill_id=#{p.id} AND status='PENDING' FOR UPDATE", "id", id) != null) throw ApiException.conflict("该账单已有待回复异议");
        long dispute = db.insert("INSERT INTO bill_disputes(bill_id,resident_id,content) VALUES(#{p.bill},#{p.user},#{p.content})", "bill", id, "user", Actor.id(user), "content", content);
        for (var finance : db.list("SELECT DISTINCT u.id FROM users u LEFT JOIN staff_permissions p ON p.user_id=u.id WHERE u.enabled=TRUE AND (u.role='ADMIN' OR (u.role='STAFF' AND p.permission='FINANCE'))")) notifications.send(Input.id(finance, "id"), "账单异议待回复", "账单 #" + id + " 收到居民异议，请核查收费依据。");
        return disputeDetail(dispute);
    }

    public Map<String, Object> disputes(int page, int size, String status) {
        access.require("FINANCE");
        int offset = Pages.offset(page, size);
        var items = db.list(DISPUTES + "WHERE (#{p.status}='' OR d.status=#{p.status}) ORDER BY d.id DESC LIMIT #{p.size} OFFSET #{p.offset}", "status", status, "size", size, "offset", offset);
        Number total = (Number) db.one("SELECT COUNT(*) total FROM bill_disputes WHERE (#{p.status}='' OR status=#{p.status})", "status", status).get("total");
        return Pages.result(items, total, page, size);
    }

    @Transactional
    public Map<String, Object> reply(long id, Map<String, Object> body) {
        long finance = Actor.id(access.require("FINANCE"));
        String reply = Input.text(body, "reply", 3000);
        var peek = Input.required(db.one("SELECT bill_id FROM bill_disputes WHERE id=#{p.id}", "id", id));
        lockBill(Input.id(peek, "billId"));
        var dispute = Input.required(db.one("SELECT * FROM bill_disputes WHERE id=#{p.id} FOR UPDATE", "id", id));
        if (!"PENDING".equals(dispute.get("status"))) throw ApiException.conflict("异议已回复，不可覆盖历史回复");
        db.update("UPDATE bill_disputes SET status='REPLIED',reply=#{p.reply},replied_by=#{p.user},replied_at=CURRENT_TIMESTAMP WHERE id=#{p.id}", "id", id, "reply", reply, "user", finance);
        notifications.send(Input.id(dispute, "residentId"), "账单异议已有回复", "账单 #" + dispute.get("billId") + " 的异议已回复，请到账单中心查看核查结果。");
        return disputeDetail(id);
    }

    @Transactional
    public Map<String, Object> adjust(long id, Map<String, Object> body) {
        long finance = Actor.id(access.require("FINANCE"));
        BigDecimal delta = Money.input(body, "amount", 2, true);
        String reason = Input.text(body, "reason", 1000);
        var bill = lockBill(id);
        noPendingDispute(id);
        BigDecimal paid = Money.value(bill.get("paidAmount"));
        if ("SETTLED".equals(bill.get("status")) && paid.signum() > 0) throw ApiException.conflict("已结清账单须先冲正收款，再重新核对调整");
        BigDecimal total = Money.value(bill.get("totalAmount")).add(delta);
        if (total.signum() < 0 || total.compareTo(paid) < 0) throw ApiException.bad("调整后金额不能为负或少于已复核收款，必要时先冲正");
        db.insert("INSERT INTO bill_adjustments(bill_id,kind,amount,reason,actor_id) VALUES(#{p.bill},'CHARGE',#{p.amount},#{p.reason},#{p.actor})", "bill", id, "amount", delta, "reason", reason, "actor", finance);
        db.update("UPDATE bills SET total_amount=#{p.total},status=#{p.status} WHERE id=#{p.id}", "id", id, "total", total, "status", total.compareTo(paid) == 0 ? "SETTLED" : "PUBLISHED");
        notifyHouse(Input.id(bill, "houseId"), "账单收费已调整", "账单 #" + id + " 调整 " + delta.toPlainString() + " 元。" + reason);
        return detail(id);
    }

    @Transactional
    public Map<String, Object> registerPayment(long id, Map<String, Object> body) {
        long finance = Actor.id(access.require("FINANCE"));
        String reference = Input.text(body, "reference", 120).toUpperCase(java.util.Locale.ROOT);
        BigDecimal amount = Money.input(body, "amount", 2, false);
        String method = Input.choice(body, "method", "CASH", "BANK_TRANSFER", "OTHER");
        LocalDateTime receivedAt = Input.date(body, "receivedAt");
        if (receivedAt.isAfter(LocalDateTime.now().plusMinutes(5))) throw ApiException.bad("线下收款时间不能晚于当前时间");
        String note = Input.optional(body, "note", 1000);
        var bill = lockBill(id);
        BigDecimal outstanding = Money.value(bill.get("totalAmount")).subtract(Money.value(bill.get("paidAmount")));
        if (amount.compareTo(outstanding) > 0) throw ApiException.conflict("登记金额超过当前待核对余额");
        if (db.one("SELECT id FROM payment_records WHERE reference=#{p.reference} FOR UPDATE", "reference", reference) != null) throw ApiException.conflict("此线下凭据已登记，不能重复入账");
        long payment = db.insert("INSERT INTO payment_records(bill_id,reference,amount,method,received_at,note,registered_by) VALUES(#{p.bill},#{p.reference},#{p.amount},#{p.method},#{p.received},#{p.note},#{p.user})", "bill", id, "reference", reference, "amount", amount, "method", method, "received", receivedAt, "note", note, "user", finance);
        return payment(payment);
    }

    public Map<String, Object> payments(int page, int size, String status) {
        access.require("FINANCE");
        int offset = Pages.offset(page, size);
        var items = db.list(PAYMENTS + "WHERE (#{p.status}='' OR p.status=#{p.status}) ORDER BY p.id DESC LIMIT #{p.size} OFFSET #{p.offset}", "status", status, "size", size, "offset", offset).stream().map(Money::row).toList();
        Number total = (Number) db.one("SELECT COUNT(*) total FROM payment_records WHERE (#{p.status}='' OR status=#{p.status})", "status", status).get("total");
        return Pages.result(items, total, page, size);
    }

    @Transactional
    public Map<String, Object> reviewPayment(long id, Map<String, Object> body) {
        long finance = Actor.id(access.require("FINANCE"));
        boolean approved = Input.bool(body, "approved");
        String reason = approved ? Input.optional(body, "reason", 1000) : Input.text(body, "reason", 1000);
        var peek = Input.required(db.one("SELECT bill_id FROM payment_records WHERE id=#{p.id}", "id", id));
        long billId = Input.id(peek, "billId");
        var bill = lockBill(billId);
        var payment = Input.required(db.one("SELECT * FROM payment_records WHERE id=#{p.id} FOR UPDATE", "id", id));
        if (Input.id(payment, "registeredBy") == finance) throw ApiException.forbidden();
        if (approved && "APPROVED".equals(payment.get("status"))) return payment(id);
        if (!"PENDING".equals(payment.get("status"))) throw ApiException.conflict("此收款记录已复核或冲正");
        if (approved) {
            noPendingDispute(billId);
            BigDecimal total = Money.value(bill.get("totalAmount"));
            BigDecimal paid = Money.value(bill.get("paidAmount")).add(Money.value(payment.get("amount")));
            if (paid.compareTo(total) > 0) throw ApiException.conflict("其他收款或调整已改变余额，不能超额复核");
            db.update("UPDATE bills SET paid_amount=#{p.paid},status=#{p.status} WHERE id=#{p.id}", "id", billId, "paid", paid, "status", paid.compareTo(total) == 0 ? "SETTLED" : "PUBLISHED");
            notifyHouse(Input.id(bill, "houseId"), paid.compareTo(total) == 0 ? "家庭账单已结清" : "线下收款已复核", "账单 #" + billId + " 线下登记 " + payment.get("reference") + " 已完成复核。本记录不代表线上支付。");
        }
        db.update("UPDATE payment_records SET status=#{p.status},reviewed_by=#{p.user},reason=#{p.reason},reviewed_at=CURRENT_TIMESTAMP WHERE id=#{p.id}", "id", id, "status", approved ? "APPROVED" : "REJECTED", "user", finance, "reason", reason);
        return payment(id);
    }

    @Transactional
    public Map<String, Object> reverse(long id, Map<String, Object> body) {
        long finance = Actor.id(access.require("FINANCE"));
        long paymentId = Input.number(body, "paymentId");
        String reason = Input.text(body, "reason", 1000);
        var bill = lockBill(id);
        var payment = Input.required(db.one("SELECT * FROM payment_records WHERE id=#{p.id} FOR UPDATE", "id", paymentId));
        if (Input.id(payment, "billId") != id) throw ApiException.bad("收款记录不属于该账单");
        if ("REVERSED".equals(payment.get("status"))) return detail(id);
        if (!"APPROVED".equals(payment.get("status"))) throw ApiException.conflict("仅已复核收款可以冲正");
        noPendingDispute(id);
        BigDecimal amount = Money.value(payment.get("amount"));
        BigDecimal paid = Money.value(bill.get("paidAmount")).subtract(amount);
        if (paid.signum() < 0) throw ApiException.conflict("账单余额不一致，请人工核对");
        db.insert("INSERT INTO bill_adjustments(bill_id,kind,amount,reason,actor_id,payment_id) VALUES(#{p.bill},'PAYMENT_REVERSAL',#{p.amount},#{p.reason},#{p.actor},#{p.payment})", "bill", id, "amount", amount, "reason", reason, "actor", finance, "payment", paymentId);
        db.update("UPDATE payment_records SET status='REVERSED' WHERE id=#{p.id}", "id", paymentId);
        db.update("UPDATE bills SET paid_amount=#{p.paid},status=CASE WHEN total_amount=#{p.paid} THEN 'SETTLED' ELSE 'PUBLISHED' END WHERE id=#{p.id}", "id", id, "paid", paid);
        notifyHouse(Input.id(bill, "houseId"), "账单收款记录已冲正", "账单 #" + id + " 的线下登记已冲正，原登记及复核信息保留。" + reason);
        return detail(id);
    }

    private Map<String, Object> lockBill(long id) {
        return Input.required(db.one("SELECT * FROM bills WHERE id=#{p.id} FOR UPDATE", "id", id));
    }

    private void noPendingDispute(long id) {
        if (db.one("SELECT id FROM bill_disputes WHERE bill_id=#{p.id} AND status='PENDING' FOR UPDATE", "id", id) != null) throw ApiException.conflict("账单有待回复异议，请先核查回复后再调整或复核");
    }

    private void authorize(Map<String, Object> bill, Map<String, Object> user) {
        if (access.has(user, "FINANCE")) return;
        requireResidentManager(user);
        if (Input.id(user, "houseId") != Input.id(bill, "houseId")) throw ApiException.forbidden();
    }

    private void requireResidentManager(Map<String, Object> user) {
        if (!"RESIDENT".equals(user.get("role")) || user.get("houseId") == null || !Input.truth(user.get("canManageBills"))) throw ApiException.forbidden();
    }

    private void requireCurrentHouseManager(Map<String, Object> user, long house) {
        requireResidentManager(user);
        if (db.one("SELECT id FROM household_members WHERE user_id=#{p.user} AND house_id=#{p.house} AND status='ACTIVE' AND can_manage_bills=TRUE AND (expires_at IS NULL OR expires_at>CURRENT_TIMESTAMP) FOR UPDATE", "user", Actor.id(user), "house", house) == null) throw ApiException.forbidden();
    }

    private Map<String, Object> disputeDetail(long id) {
        return Input.required(db.one(DISPUTES + "WHERE d.id=#{p.id}", "id", id));
    }

    private Map<String, Object> payment(long id) {
        return Money.row(Input.required(db.one(PAYMENTS + "WHERE p.id=#{p.id}" + currentRead(), "id", id)));
    }

    // Idempotent retries may have waited behind another transaction; return its committed outcome.
    private String currentRead() {
        return TransactionSynchronizationManager.isActualTransactionActive() ? " FOR SHARE" : "";
    }

    private void notifyHouse(long house, String title, String content) {
        for (var user : db.list("SELECT user_id FROM household_members WHERE house_id=#{p.house} AND status='ACTIVE' AND can_manage_bills=TRUE AND (expires_at IS NULL OR expires_at>CURRENT_TIMESTAMP)", "house", house)) notifications.send(Input.id(user, "userId"), title, content);
    }

    private void addItems(Map<String, Map<String, Object>> differences, long bill, String field) {
        for (var item : db.list("SELECT rule_code,rule_name,amount FROM bill_items WHERE bill_id=#{p.bill} ORDER BY id", "bill", bill)) {
            String code = (String) item.get("ruleCode");
            differences.computeIfAbsent(code, ignored -> differenceRow(code, (String) item.get("ruleName"))).put(field, Money.value(item.get("amount")));
        }
    }

    private Map<String, Object> differenceRow(String code, String name) {
        var row = new LinkedHashMap<String, Object>();
        row.put("ruleCode", code);
        row.put("ruleName", name);
        row.put("currentAmount", new BigDecimal("0.00"));
        row.put("previousAmount", new BigDecimal("0.00"));
        return row;
    }
}
