package com.community.household;

import com.community.auth.Actor;
import com.community.common.ApiException;
import com.community.common.Input;
import com.community.common.Notifications;
import com.community.persistence.Db;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class HouseholdService {
    private static final String EFFECTIVE = "m.status='ACTIVE' AND (m.expires_at IS NULL OR m.expires_at>CURRENT_TIMESTAMP)";
    private static final String MEMBERS = "SELECT m.id,m.user_id,u.display_name,u.username,m.house_id,CONCAT(h.building,' · ',h.unit,' · ',h.room) house_label,m.identity,CASE WHEN m.status='ACTIVE' AND m.expires_at<=CURRENT_TIMESTAMP THEN 'EXPIRED' ELSE m.status END status,m.can_manage_bills,m.expires_at,m.reason,m.created_at,m.reviewed_at FROM household_members m JOIN users u ON u.id=m.user_id JOIN houses h ON h.id=m.house_id ";
    private static final String INVITATIONS = "SELECT i.id,i.house_id,CONCAT(h.building,' · ',h.unit,' · ',h.room) house_label,i.inviter_id,u.display_name inviter_name,i.invitee_id,t.display_name invitee_name,i.identity,i.member_expires_at,i.expires_at,CASE WHEN i.status='PENDING' AND i.expires_at<=CURRENT_TIMESTAMP THEN 'EXPIRED' ELSE i.status END status,i.member_id,i.created_at FROM household_invitations i JOIN houses h ON h.id=i.house_id JOIN users u ON u.id=i.inviter_id JOIN users t ON t.id=i.invitee_id ";
    private final Db db;
    private final Actor actor;
    private final Notifications notifications;

    public HouseholdService(Db db, Actor actor, Notifications notifications) {
        this.db = db;
        this.actor = actor;
        this.notifications = notifications;
    }

    public Map<String, Object> current() {
        var user = actor.role("RESIDENT", "ADMIN");
        long id = Actor.id(user);
        var member = db.one(MEMBERS + "WHERE m.user_id=#{p.id} AND " + EFFECTIVE, "id", id);
        Long house = member == null ? null : Input.id(member, "houseId");
        var result = new LinkedHashMap<String, Object>();
        result.put("membership", member == null ? null : normalize(member));
        result.put("members", house == null ? List.of() : db.list(MEMBERS + "WHERE m.house_id=#{p.house} ORDER BY m.id DESC", "house", house).stream().map(this::normalize).toList());
        result.put("applications", db.list(MEMBERS + "WHERE m.user_id=#{p.id} ORDER BY m.id DESC", "id", id).stream().map(this::normalize).toList());
        result.put("invitations", db.list(INVITATIONS + "WHERE i.invitee_id=#{p.id} OR (i.house_id=#{p.house} AND i.inviter_id=#{p.id}) ORDER BY i.id DESC", "id", id, "house", house));
        return result;
    }

    public Map<String, Object> list(int page, int size, String status, Long houseId) {
        actor.role("ADMIN");
        int offset = Pages.offset(page, size);
        String where = "WHERE (#{p.house} IS NULL OR m.house_id=#{p.house}) AND (#{p.status}='' OR CASE WHEN m.status='ACTIVE' AND m.expires_at<=CURRENT_TIMESTAMP THEN 'EXPIRED' ELSE m.status END=#{p.status}) ";
        var items = db.list(MEMBERS + where + "ORDER BY m.id DESC LIMIT #{p.size} OFFSET #{p.offset}", "house", houseId, "status", status, "size", size, "offset", offset).stream().map(this::normalize).toList();
        var count = db.one("SELECT COUNT(*) total FROM household_members m " + where, "house", houseId, "status", status);
        return Pages.result(items, (Number) count.get("total"), page, size);
    }

    @Transactional
    public Map<String, Object> apply(Map<String, Object> body) {
        long user = Actor.id(actor.role("RESIDENT"));
        long house = Input.number(body, "houseId");
        String identity = Input.choice(body, "identity", "OWNER", "TENANT", "FAMILY");
        LocalDateTime expires = expiration(body, "expiresAt");
        lockApplicant(user);
        Input.required(db.one("SELECT id FROM houses WHERE id=#{p.id}", "id", house));
        long id = newApplication(user, house, identity, expires);
        history(id, user, "APPLY", "申请加入家庭，等待管理员核验身份及权限");
        return member(id);
    }

    @Transactional
    public Map<String, Object> invite(Map<String, Object> body) {
        var owner = actor.verified();
        if (!"OWNER".equals(owner.get("householdIdentity"))) throw ApiException.forbidden();
        String name = Input.text(body, "username", 40);
        String identity = Input.choice(body, "identity", "OWNER", "TENANT", "FAMILY");
        var expires = expiration(body, "expiresAt");
        var target = Input.required(db.one("SELECT id FROM users WHERE username=#{p.name} AND role='RESIDENT' AND enabled=TRUE", "name", name));
        long user = Input.id(target, "id");
        if (user == Actor.id(owner)) throw ApiException.bad("不能邀请自己");
        long id = db.insert("INSERT INTO household_invitations(house_id,inviter_id,invitee_id,identity,member_expires_at,expires_at) VALUES(#{p.house},#{p.owner},#{p.user},#{p.identity},#{p.expires},DATE_ADD(CURRENT_TIMESTAMP,INTERVAL 7 DAY))", "house", owner.get("houseId"), "owner", Actor.id(owner), "user", user, "identity", identity, "expires", expires);
        notifications.send(user, "收到家庭邀请", owner.get("displayName") + " 邀请您加入家庭。接受后仍需物业审核，不会直接取得账单权限。");
        return invitation(id);
    }

    @Transactional
    public Map<String, Object> respond(long id, Map<String, Object> body) {
        long user = Actor.id(actor.role("RESIDENT"));
        boolean accept = Input.bool(body, "accept");
        db.one("SELECT id FROM users WHERE id=#{p.id} FOR UPDATE", "id", user);
        var row = Input.required(db.one("SELECT * FROM household_invitations WHERE id=#{p.id} FOR UPDATE", "id", id));
        if (Input.id(row, "inviteeId") != user) throw ApiException.forbidden();
        if (!"PENDING".equals(row.get("status")) || !((LocalDateTime) row.get("expiresAt")).isAfter(LocalDateTime.now())) throw ApiException.conflict("邀请已处理或已过期");
        Long membership = null;
        if (accept) {
            lockApplicant(user);
            var owner = db.one("SELECT m.id FROM household_members m WHERE m.user_id=#{p.user} AND m.house_id=#{p.house} AND m.identity='OWNER' AND " + EFFECTIVE + " FOR UPDATE", "user", row.get("inviterId"), "house", row.get("houseId"));
            if (owner == null) throw ApiException.conflict("邀请人的家庭身份已失效，请重新申请");
            LocalDateTime expires = (LocalDateTime) row.get("memberExpiresAt");
            if (expires != null && !expires.isAfter(LocalDateTime.now())) throw ApiException.conflict("拟加入的家庭有效期已结束");
            membership = newApplication(user, Input.id(row, "houseId"), (String) row.get("identity"), expires);
            history(membership, user, "ACCEPT_INVITATION", "接受家庭邀请，等待管理员审核");
        }
        db.update("UPDATE household_invitations SET status=#{p.status},member_id=#{p.member} WHERE id=#{p.id}", "id", id, "status", accept ? "ACCEPTED" : "DECLINED", "member", membership);
        return invitation(id);
    }

    @Transactional
    public Map<String, Object> review(long id, Map<String, Object> body) {
        long admin = Actor.id(actor.role("ADMIN"));
        boolean approved = Input.bool(body, "approved");
        boolean manager = approved && Input.bool(body, "canManageBills");
        String reason = approved ? Input.optional(body, "reason", 1000) : Input.text(body, "reason", 1000);
        var peek = Input.required(db.one("SELECT user_id FROM household_members WHERE id=#{p.id}", "id", id));
        long user = Input.id(peek, "userId");
        db.one("SELECT id FROM users WHERE id=#{p.id} FOR UPDATE", "id", user);
        expireMemberships(user);
        var row = Input.required(db.one("SELECT * FROM household_members WHERE id=#{p.id} FOR UPDATE", "id", id));
        if (!"PENDING".equals(row.get("status"))) throw ApiException.conflict("该申请已经审核");
        LocalDateTime expires = body.containsKey("expiresAt") ? expiration(body, "expiresAt") : (LocalDateTime) row.get("expiresAt");
        if (approved) {
            if (expires != null && !expires.isAfter(LocalDateTime.now())) throw ApiException.bad("家庭有效期必须晚于当前时间");
            if (active(user) != null) throw ApiException.conflict("该居民已有有效家庭");
            db.update("UPDATE users SET house_id=#{p.house} WHERE id=#{p.user}", "user", user, "house", row.get("houseId"));
        }
        db.update("UPDATE household_members SET status=#{p.status},can_manage_bills=#{p.manager},expires_at=#{p.expires},reason=#{p.reason},reviewed_by=#{p.admin},reviewed_at=CURRENT_TIMESTAMP WHERE id=#{p.id}", "id", id, "status", approved ? "ACTIVE" : "REJECTED", "manager", manager, "expires", expires, "reason", reason, "admin", admin);
        history(id, admin, approved ? "APPROVE" : "REJECT", reason + "；账单管理权限：" + manager);
        notifications.send(user, approved ? "家庭申请已通过" : "家庭申请未通过", approved ? "家庭关系已生效，账单管理权限以管理员审核结果为准。" : reason);
        return member(id);
    }

    @Transactional
    public Map<String, Object> update(long id, Map<String, Object> body) {
        long admin = Actor.id(actor.role("ADMIN"));
        String identity = Input.choice(body, "identity", "OWNER", "TENANT", "FAMILY");
        String reason = Input.text(body, "reason", 1000);
        boolean manager = Input.bool(body, "canManageBills");
        LocalDateTime expires = expiration(body, "expiresAt");
        var row = lockMember(id);
        if (!"ACTIVE".equals(row.get("status")) || expired(row)) throw ApiException.conflict("仅能变更有效家庭成员");
        String audit = "身份 " + row.get("identity") + " → " + identity + "；账单管理 " + row.get("canManageBills") + " → " + manager + "；有效期 " + row.get("expiresAt") + " → " + expires + "；" + reason;
        db.update("UPDATE household_members SET identity=#{p.identity},can_manage_bills=#{p.manager},expires_at=#{p.expires},reason=#{p.reason} WHERE id=#{p.id}", "id", id, "identity", identity, "manager", manager, "expires", expires, "reason", reason);
        history(id, admin, "UPDATE", audit);
        notifications.send(Input.id(row, "userId"), "家庭身份或权限已变更", reason);
        return member(id);
    }

    @Transactional
    public Map<String, Object> leave(long id, Map<String, Object> body) {
        var user = actor.role("RESIDENT", "ADMIN");
        String reason = Input.text(body, "reason", 1000);
        var row = lockMember(id);
        if (!"ADMIN".equals(user.get("role")) && Input.id(row, "userId") != Actor.id(user)) throw ApiException.forbidden();
        if ("LEFT".equals(row.get("status"))) return member(id);
        if (!"ACTIVE".equals(row.get("status"))) throw ApiException.conflict("该家庭关系当前不能退出");
        db.update("UPDATE household_members SET status='LEFT',can_manage_bills=FALSE,reason=#{p.reason} WHERE id=#{p.id}", "id", id, "reason", reason);
        db.update("UPDATE users SET house_id=NULL WHERE id=#{p.id}", "id", row.get("userId"));
        history(id, Actor.id(user), "LEAVE", reason);
        notifications.send(Input.id(row, "userId"), "已退出家庭", "家庭服务及账单权限已失效，历史记录仍保留。");
        return member(id);
    }

    public List<Map<String, Object>> history(long id) {
        var user = actor.current();
        var row = member(id);
        if (!"ADMIN".equals(user.get("role")) && Input.id(row, "userId") != Actor.id(user)
            && !row.get("houseId").equals(user.get("houseId"))) throw ApiException.forbidden();
        return db.list("SELECT x.id,COALESCE(u.display_name,'系统') actor_name,x.action,x.note,x.created_at FROM household_history x LEFT JOIN users u ON u.id=x.actor_id WHERE x.member_id=#{p.id} ORDER BY x.id", "id", id);
    }

    /** Invoked in the v1 review transaction to retain compatibility with existing clients. */
    @Transactional
    public void approveLegacy(long user, long house, long admin) {
        expireMemberships(user);
        if (active(user) != null || db.one("SELECT id FROM household_members WHERE user_id=#{p.user} AND status='PENDING' FOR UPDATE", "user", user) != null) throw ApiException.conflict("该居民已有家庭或待审核申请");
        long id = db.insert("INSERT INTO household_members(user_id,house_id,identity,status,can_manage_bills,reason,reviewed_by,reviewed_at) VALUES(#{p.user},#{p.house},'OWNER','ACTIVE',TRUE,'一期认证接口审核通过',#{p.admin},CURRENT_TIMESTAMP)", "user", user, "house", house, "admin", admin);
        history(id, admin, "LEGACY_APPROVE", "通过原房屋认证接口建立业主家庭关系");
    }

    private Map<String, Object> lockMember(long id) {
        var peek = Input.required(db.one("SELECT user_id FROM household_members WHERE id=#{p.id}", "id", id));
        db.one("SELECT id FROM users WHERE id=#{p.id} FOR UPDATE", "id", peek.get("userId"));
        return Input.required(db.one("SELECT * FROM household_members WHERE id=#{p.id} FOR UPDATE", "id", id));
    }

    private void lockApplicant(long user) {
        db.one("SELECT id FROM users WHERE id=#{p.id} FOR UPDATE", "id", user);
        expireMemberships(user);
        if (active(user) != null) throw ApiException.conflict("您已有有效家庭");
        if (db.one("SELECT id FROM household_members WHERE user_id=#{p.user} AND status='PENDING' FOR UPDATE", "user", user) != null
            || db.one("SELECT id FROM bindings WHERE user_id=#{p.user} AND status='PENDING' FOR UPDATE", "user", user) != null) throw ApiException.conflict("已有待审核申请");
    }

    private Map<String, Object> active(long user) {
        return db.one("SELECT m.id FROM household_members m WHERE m.user_id=#{p.user} AND " + EFFECTIVE + " FOR UPDATE", "user", user);
    }

    private void expireMemberships(long user) {
        var old = db.list("SELECT id FROM household_members WHERE user_id=#{p.user} AND status='ACTIVE' AND expires_at<=CURRENT_TIMESTAMP FOR UPDATE", "user", user);
        for (var row : old) {
            db.update("UPDATE household_members SET status='EXPIRED',can_manage_bills=FALSE WHERE id=#{p.id}", "id", row.get("id"));
            history(Input.id(row, "id"), null, "EXPIRE", "家庭有效期届满");
        }
        if (!old.isEmpty()) db.update("UPDATE users SET house_id=NULL WHERE id=#{p.user}", "user", user);
    }

    private long newApplication(long user, long house, String identity, LocalDateTime expires) {
        return db.insert("INSERT INTO household_members(user_id,house_id,identity,expires_at) VALUES(#{p.user},#{p.house},#{p.identity},#{p.expires})", "user", user, "house", house, "identity", identity, "expires", expires);
    }

    private Map<String, Object> member(long id) {
        return normalize(Input.required(db.one(MEMBERS + "WHERE m.id=#{p.id}", "id", id)));
    }

    private Map<String, Object> invitation(long id) {
        return Input.required(db.one(INVITATIONS + "WHERE i.id=#{p.id}", "id", id));
    }

    private Map<String, Object> normalize(Map<String, Object> member) {
        member.put("canManageBills", "ACTIVE".equals(member.get("status")) && Input.truth(member.get("canManageBills")));
        return member;
    }

    private LocalDateTime expiration(Map<String, Object> body, String key) {
        if (body.get(key) == null || "".equals(body.get(key))) return null;
        LocalDateTime value = Input.date(body, key);
        if (!value.isAfter(LocalDateTime.now())) throw ApiException.bad("有效期必须晚于当前时间");
        return value;
    }

    private boolean expired(Map<String, Object> row) {
        return row.get("expiresAt") instanceof LocalDateTime value && !value.isAfter(LocalDateTime.now());
    }

    private void history(long member, Long user, String action, String note) {
        db.insert("INSERT INTO household_history(member_id,actor_id,action,note) VALUES(#{p.member},#{p.user},#{p.action},#{p.note})", "member", member, "user", user, "action", action, "note", note);
    }
}
