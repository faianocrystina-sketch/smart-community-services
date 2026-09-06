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
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

@Service
public class BillingRuleService {
    private final Db db;
    private final Access access;
    private final Notifications notifications;
    private static final String HOUSE_LABEL = "CONCAT(h.building,' · ',h.unit,' · ',h.room)";

    public BillingRuleService(Db db, Access access, Notifications notifications) {
        this.db = db;
        this.access = access;
        this.notifications = notifications;
    }

    public Map<String, Object> rules(int page, int size, String status) {
        access.require("FINANCE");
        int offset = Pages.offset(page, size);
        var items = db.list("SELECT * FROM fee_rules WHERE (#{p.status}='' OR status=#{p.status}) ORDER BY id DESC LIMIT #{p.size} OFFSET #{p.offset}", "status", status, "size", size, "offset", offset).stream().map(Money::row).toList();
        return Pages.result(items, (Number) db.one("SELECT COUNT(*) total FROM fee_rules WHERE (#{p.status}='' OR status=#{p.status})", "status", status).get("total"), page, size);
    }

    @Transactional
    public Map<String, Object> saveRule(Long id, Map<String, Object> body) {
        access.require("FINANCE");
        String code = Input.text(body, "code", 40).toUpperCase(java.util.Locale.ROOT);
        if (!code.matches("[A-Z0-9_]{2,40}")) throw ApiException.bad("收费代码需为 2 至 40 位字母、数字或下划线");
        String name = Input.text(body, "name", 120);
        String unit = Input.text(body, "unit", 30);
        String description = Input.text(body, "description", 2000);
        String status = Input.choice(body, "status", "DRAFT", "APPROVED", "DISABLED");
        BigDecimal price = Money.input(body, "unitPrice", 2, false);
        BigDecimal quantity = Money.input(body, "quantity", 3, false);
        Money.product(price, quantity);
        if (id == null) {
            id = db.insert("INSERT INTO fee_rules(code,name,unit,unit_price,quantity,description,status) VALUES(#{p.code},#{p.name},#{p.unit},#{p.price},#{p.quantity},#{p.description},#{p.status})", "code", code, "name", name, "unit", unit, "price", price, "quantity", quantity, "description", description, "status", status);
        } else {
            var old = Input.required(db.one("SELECT * FROM fee_rules WHERE id=#{p.id} FOR UPDATE", "id", id));
            if (!code.equals(old.get("code"))) throw ApiException.bad("收费项目代码不可修改，请建立新项目");
            db.update("UPDATE fee_rules SET name=#{p.name},unit=#{p.unit},unit_price=#{p.price},quantity=#{p.quantity},description=#{p.description},status=#{p.status},version=version+1 WHERE id=#{p.id}", "id", id, "name", name, "unit", unit, "price", price, "quantity", quantity, "description", description, "status", status);
        }
        return Money.row(db.one("SELECT * FROM fee_rules WHERE id=#{p.id}", "id", id));
    }

    public Map<String, Object> batches(int page, int size) {
        access.require("FINANCE");
        int offset = Pages.offset(page, size);
        var items = db.list("SELECT * FROM billing_batches ORDER BY id DESC LIMIT #{p.size} OFFSET #{p.offset}", "size", size, "offset", offset).stream().map(Money::row).toList();
        return Pages.result(items, (Number) db.one("SELECT COUNT(*) total FROM billing_batches").get("total"), page, size);
    }

    public Map<String, Object> batch(long id) {
        access.require("FINANCE");
        String latest = TransactionSynchronizationManager.isActualTransactionActive() ? " FOR SHARE" : "";
        var result = Input.required(db.one("SELECT * FROM billing_batches WHERE id=#{p.id}" + latest, "id", id));
        var lines = db.list("SELECT x.*," + HOUSE_LABEL + " house_label FROM billing_batch_lines x JOIN houses h ON h.id=x.house_id WHERE x.batch_id=#{p.id} ORDER BY x.house_id,x.rule_id" + latest, "id", id);
        for (var line : lines) line.put("duplicate", line.get("existingBillId") != null);
        result.put("lines", lines);
        result.put("bills", db.list("SELECT b.*," + HOUSE_LABEL + " house_label,(b.total_amount-b.paid_amount) outstanding_amount FROM bills b JOIN houses h ON h.id=b.house_id WHERE b.batch_id=#{p.id} ORDER BY b.id" + latest, "id", id));
        return Money.row(result);
    }

    @Transactional
    public Map<String, Object> preview(Map<String, Object> body) {
        long user = Actor.id(access.require("FINANCE"));
        String period = period(body);
        LocalDate due;
        try { due = LocalDate.parse(Input.text(body, "dueDate", 10)); }
        catch (DateTimeParseException error) { throw ApiException.bad("缴费截止日期格式不正确"); }
        if (due.isBefore(YearMonth.parse(period).atDay(1))) throw ApiException.bad("截止日期不能早于账期");
        var houses = ids(body, "houseIds", 100);
        var rules = ids(body, "ruleIds", 20);
        var lines = new ArrayList<Map<String, Object>>();
        BigDecimal total = new BigDecimal("0.00");
        int duplicates = 0;
        // Serialize draft generation with publication so its duplicate evidence has one coherent boundary.
        db.one("SELECT id FROM billing_mutex WHERE id=1 FOR UPDATE");
        for (long house : houses) {
            Input.required(db.one("SELECT id FROM houses WHERE id=#{p.id}", "id", house));
            for (long ruleId : rules) {
                var rule = Input.required(db.one("SELECT * FROM fee_rules WHERE id=#{p.id} FOR UPDATE", "id", ruleId));
                if (!"APPROVED".equals(rule.get("status"))) throw ApiException.conflict("只能使用已批准收费规则生成预览");
                var existing = db.one("SELECT bill_id FROM bill_items WHERE house_id=#{p.house} AND period=#{p.period} AND rule_id=#{p.rule} FOR UPDATE", "house", house, "period", period, "rule", ruleId);
                BigDecimal amount = Money.product(Money.value(rule.get("unitPrice")), Money.value(rule.get("quantity")));
                var line = new LinkedHashMap<String, Object>(rule);
                line.put("houseId", house);
                line.put("amount", amount);
                line.put("existingBillId", existing == null ? null : existing.get("billId"));
                lines.add(line);
                if (existing == null) total = total.add(amount); else duplicates++;
            }
        }
        long batch = db.insert("INSERT INTO billing_batches(period,due_date,new_item_count,duplicate_item_count,total_amount,created_by) VALUES(#{p.period},#{p.due},#{p.count},#{p.duplicates},#{p.total},#{p.user})", "period", period, "due", due, "count", lines.size() - duplicates, "duplicates", duplicates, "total", total, "user", user);
        for (var line : lines) {
            db.insert("INSERT INTO billing_batch_lines(batch_id,house_id,rule_id,rule_code,rule_name,rule_version,unit,unit_price,quantity,amount,description,existing_bill_id) VALUES(#{p.batch},#{p.house},#{p.rule},#{p.code},#{p.name},#{p.version},#{p.unit},#{p.price},#{p.quantity},#{p.amount},#{p.description},#{p.existing})", "batch", batch, "house", line.get("houseId"), "rule", line.get("id"), "code", line.get("code"), "name", line.get("name"), "version", line.get("version"), "unit", line.get("unit"), "price", line.get("unitPrice"), "quantity", line.get("quantity"), "amount", line.get("amount"), "description", line.get("description"), "existing", line.get("existingBillId"));
        }
        return batch(batch);
    }

    @Transactional
    public Map<String, Object> publish(long id) {
        access.require("FINANCE");
        db.one("SELECT id FROM billing_mutex WHERE id=1 FOR UPDATE");
        var batch = Input.required(db.one("SELECT * FROM billing_batches WHERE id=#{p.id} FOR UPDATE", "id", id));
        if ("PUBLISHED".equals(batch.get("status"))) return batch(id);
        var lines = db.list("SELECT * FROM billing_batch_lines WHERE batch_id=#{p.id} AND existing_bill_id IS NULL ORDER BY house_id,rule_id FOR UPDATE", "id", id);
        if (lines.isEmpty()) throw ApiException.conflict("预览没有新收费项目，请选择其他账期或项目");
        var totals = new LinkedHashMap<Long, BigDecimal>();
        for (var line : lines) {
            var rule = Input.required(db.one("SELECT status,version FROM fee_rules WHERE id=#{p.id} FOR UPDATE", "id", line.get("ruleId")));
            if (!"APPROVED".equals(rule.get("status")) || Input.id(rule, "version") != Input.id(line, "ruleVersion")) throw ApiException.conflict("收费规则已变化，请重新预览");
            if (db.one("SELECT id FROM bill_items WHERE house_id=#{p.house} AND period=#{p.period} AND rule_id=#{p.rule} FOR UPDATE", "house", line.get("houseId"), "period", batch.get("period"), "rule", line.get("ruleId")) != null) throw ApiException.conflict("该项目已被其他批次发布，请重新预览");
            totals.merge(Input.id(line, "houseId"), Money.value(line.get("amount")), BigDecimal::add);
        }
        var billIds = new LinkedHashMap<Long, Long>();
        for (var entry : totals.entrySet()) {
            long bill = db.insert("INSERT INTO bills(batch_id,house_id,period,due_date,original_amount,total_amount) VALUES(#{p.batch},#{p.house},#{p.period},#{p.due},#{p.total},#{p.total})", "batch", id, "house", entry.getKey(), "period", batch.get("period"), "due", batch.get("dueDate"), "total", entry.getValue());
            billIds.put(entry.getKey(), bill);
            notifyHouse(entry.getKey(), "家庭账单已发布", batch.get("period") + " 账期新增账单，请到账单中心核对收费依据。 ");
        }
        for (var line : lines) {
            db.insert("INSERT INTO bill_items(bill_id,house_id,period,rule_id,rule_code,rule_name,rule_version,unit,unit_price,quantity,amount,description) VALUES(#{p.bill},#{p.house},#{p.period},#{p.rule},#{p.code},#{p.name},#{p.version},#{p.unit},#{p.price},#{p.quantity},#{p.amount},#{p.description})", "bill", billIds.get(Input.id(line, "houseId")), "house", line.get("houseId"), "period", batch.get("period"), "rule", line.get("ruleId"), "code", line.get("ruleCode"), "name", line.get("ruleName"), "version", line.get("ruleVersion"), "unit", line.get("unit"), "price", line.get("unitPrice"), "quantity", line.get("quantity"), "amount", line.get("amount"), "description", line.get("description"));
        }
        db.update("UPDATE billing_batches SET status='PUBLISHED',published_at=CURRENT_TIMESTAMP WHERE id=#{p.id}", "id", id);
        return batch(id);
    }

    private void notifyHouse(long house, String title, String content) {
        for (var user : db.list("SELECT user_id FROM household_members WHERE house_id=#{p.house} AND status='ACTIVE' AND can_manage_bills=TRUE AND (expires_at IS NULL OR expires_at>CURRENT_TIMESTAMP)", "house", house)) notifications.send(Input.id(user, "userId"), title, content);
    }

    private String period(Map<String, Object> body) {
        String period = Input.text(body, "period", 7);
        try {
            if (!period.matches("[0-9]{4}-[0-9]{2}")) throw new DateTimeParseException("period", period, 0);
            YearMonth.parse(period);
            return period;
        } catch (DateTimeParseException error) { throw ApiException.bad("账期格式应为 YYYY-MM"); }
    }

    private List<Long> ids(Map<String, Object> body, String key, int limit) {
        if (!(body.get(key) instanceof List<?> values) || values.isEmpty() || values.size() > limit) throw ApiException.bad(key + " 至少选择 1 项，最多 " + limit + " 项");
        var ids = new TreeSet<Long>();
        for (Object value : values) {
            if (!(value instanceof Number n) || n.longValue() < 1 || n.doubleValue() != n.longValue() || !ids.add(n.longValue())) throw ApiException.bad(key + " 包含无效或重复编号");
        }
        return List.copyOf(ids);
    }
}
