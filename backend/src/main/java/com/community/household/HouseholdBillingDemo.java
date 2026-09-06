package com.community.household;

import com.community.common.Input;
import com.community.persistence.Db;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

/** Fictional offline records, seeded only when the demo profile is explicitly enabled. */
@Component
@Profile("demo")
@Order(20)
public class HouseholdBillingDemo implements CommandLineRunner {
    private final Db db;
    private final PasswordEncoder passwords;

    public HouseholdBillingDemo(Db db, PasswordEncoder passwords) {
        this.db = db;
        this.passwords = passwords;
    }

    @Override
    @Transactional
    public void run(String... args) {
        var admin = db.one("SELECT id FROM users WHERE username='admin' AND role='ADMIN'");
        if (admin == null) return;
        long administrator = Input.id(admin, "id");
        boolean firstBillingSeed = db.one("SELECT id FROM fee_rules WHERE code='DEMO_PROPERTY'") == null;
        for (var resident : db.list("SELECT u.id,u.house_id FROM users u WHERE u.role='RESIDENT' AND u.house_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM household_members m WHERE m.user_id=u.id)")) {
            long member = db.insert("INSERT INTO household_members(user_id,house_id,identity,status,can_manage_bills,reason,reviewed_by,reviewed_at) VALUES(#{p.user},#{p.house},'OWNER','ACTIVE',TRUE,'虚构演示家庭',#{p.admin},CURRENT_TIMESTAMP)", "user", resident.get("id"), "house", resident.get("houseId"), "admin", administrator);
            db.insert("INSERT INTO household_history(member_id,actor_id,action,note) VALUES(#{p.member},#{p.admin},'DEMO_APPROVE','课程演示认证数据，非真实住户')", "member", member, "admin", administrator);
        }
        for (var staff : db.list("SELECT id,username FROM users WHERE username IN ('staff','staff2') AND role='STAFF'")) {
            if (db.one("SELECT user_id FROM staff_permissions WHERE user_id=#{p.user} LIMIT 1", "user", staff.get("id")) == null) {
                permission(Input.id(staff, "id"), "INSPECTION");
                if ("staff2".equals(staff.get("username"))) permission(Input.id(staff, "id"), "RESOURCE");
            }
            if (firstBillingSeed && "staff2".equals(staff.get("username"))) permission(Input.id(staff, "id"), "RESOURCE");
        }
        var finance = db.one("SELECT id FROM users WHERE username='finance'");
        long cashier;
        if (finance == null) {
            cashier = db.insert("INSERT INTO users(username,password_hash,display_name,phone,role) VALUES('finance',#{p.hash},'沈予安 · 账务专员','','STAFF')", "hash", passwords.encode("Community123!"));
            permission(cashier, "FINANCE");
        } else cashier = Input.id(finance, "id");

        // Existing demonstration rules are a one-time seed marker; restarts do not rewrite user edits.
        if (!firstBillingSeed) return;
        long property = rule("DEMO_PROPERTY", "物业服务费", "平方米", "2.00", "100.000", "课程演示：每月按 100 平方米 × 2.00 元计算，非实际收费标准。");
        long energy = rule("DEMO_COMMON", "公共能耗分摊", "户", "30.00", "1.000", "课程演示：本期公共照明与水泵能耗分摊 30.00 元，上期为 10.00 元；现场可提交异议核对。");
        YearMonth month = YearMonth.now();
        for (var house : db.list("SELECT DISTINCT house_id FROM household_members WHERE status='ACTIVE' ORDER BY house_id LIMIT 2")) {
            long id = Input.id(house, "houseId");
            seedBill(id, month.minusMonths(1), property, energy, "10.00", administrator, cashier, true);
            seedBill(id, month, property, energy, "30.00", administrator, cashier, false);
        }
    }

    private void permission(long user, String permission) {
        db.update("INSERT IGNORE INTO staff_permissions(user_id,permission) VALUES(#{p.user},#{p.permission})", "user", user, "permission", permission);
    }

    private long rule(String code, String name, String unit, String price, String quantity, String description) {
        return db.insert("INSERT INTO fee_rules(code,name,unit,unit_price,quantity,description,status) VALUES(#{p.code},#{p.name},#{p.unit},#{p.price},#{p.quantity},#{p.description},'APPROVED')", "code", code, "name", name, "unit", unit, "price", new BigDecimal(price), "quantity", new BigDecimal(quantity), "description", description);
    }

    private void seedBill(long house, YearMonth period, long property, long energy, String energyPrice, long admin, long cashier, boolean settled) {
        BigDecimal total = new BigDecimal("200.00").add(new BigDecimal(energyPrice));
        long batch = db.insert("INSERT INTO billing_batches(period,due_date,status,new_item_count,duplicate_item_count,total_amount,created_by,published_at) VALUES(#{p.period},#{p.due},'PUBLISHED',2,0,#{p.total},#{p.admin},CURRENT_TIMESTAMP)", "period", period.toString(), "due", period.atEndOfMonth(), "total", total, "admin", admin);
        long bill = db.insert("INSERT INTO bills(batch_id,house_id,period,due_date,status,original_amount,total_amount,paid_amount) VALUES(#{p.batch},#{p.house},#{p.period},#{p.due},#{p.status},#{p.total},#{p.total},#{p.paid})", "batch", batch, "house", house, "period", period.toString(), "due", period.atEndOfMonth(), "status", settled ? "SETTLED" : "PUBLISHED", "total", total, "paid", settled ? total : BigDecimal.ZERO);
        for (long id : List.of(property, energy)) {
            var rule = db.one("SELECT * FROM fee_rules WHERE id=#{p.id}", "id", id);
            BigDecimal price = id == energy ? new BigDecimal(energyPrice) : new BigDecimal("2.00");
            BigDecimal amount = id == energy ? price : new BigDecimal("200.00");
            String description = id == energy && settled ? "课程演示：上期公共照明能耗分摊 10.00 元。" : (String) rule.get("description");
            Object[] args = {"bill", bill, "batch", batch, "house", house, "period", period.toString(), "rule", id, "code", rule.get("code"), "name", rule.get("name"), "unit", rule.get("unit"), "price", price, "quantity", rule.get("quantity"), "amount", amount, "description", description};
            db.insert("INSERT INTO bill_items(bill_id,house_id,period,rule_id,rule_code,rule_name,rule_version,unit,unit_price,quantity,amount,description) VALUES(#{p.bill},#{p.house},#{p.period},#{p.rule},#{p.code},#{p.name},1,#{p.unit},#{p.price},#{p.quantity},#{p.amount},#{p.description})", args);
            db.insert("INSERT INTO billing_batch_lines(batch_id,house_id,rule_id,rule_code,rule_name,rule_version,unit,unit_price,quantity,amount,description) VALUES(#{p.batch},#{p.house},#{p.rule},#{p.code},#{p.name},1,#{p.unit},#{p.price},#{p.quantity},#{p.amount},#{p.description})", args);
        }
        if (settled) db.insert("INSERT INTO payment_records(bill_id,reference,amount,method,received_at,note,status,registered_by,reviewed_by,reason,reviewed_at) VALUES(#{p.bill},#{p.reference},#{p.amount},'BANK_TRANSFER',CURRENT_TIMESTAMP,'虚构线下凭据，不表示真实资金支付','APPROVED',#{p.cashier},#{p.admin},'课程演示复核',CURRENT_TIMESTAMP)", "bill", bill, "reference", "DEMO-" + period + "-" + house, "amount", total, "cashier", cashier, "admin", admin);
    }
}
