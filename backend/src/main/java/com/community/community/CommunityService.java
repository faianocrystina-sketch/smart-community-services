package com.community.community;

import com.community.auth.*;
import com.community.common.*;
import com.community.persistence.Db;
import com.community.household.HouseholdService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class CommunityService {
    private final Db db; private final Actor actor; private final Notifications notifications; private final PasswordEncoder passwords;
    private final HouseholdService households;
    private final Access access;
    private static final String BINDINGS = "SELECT b.*,u.display_name,CONCAT(h.building,' · ',h.unit,' · ',h.room) house_label FROM bindings b JOIN users u ON u.id=b.user_id JOIN houses h ON h.id=b.house_id ";
    public CommunityService(Db db, Actor actor, Notifications notifications, PasswordEncoder passwords, HouseholdService households, Access access) { this.db=db;this.actor=actor;this.notifications=notifications;this.passwords=passwords;this.households=households;this.access=access; }
    public List<Map<String,Object>> houses() {
        actor.current(); return db.list("SELECT *,CONCAT(building,' · ',unit,' · ',room) label FROM houses ORDER BY building,unit,room LIMIT 200");
    }
    @Transactional public Map<String,Object> house(Map<String,Object> body) {
        actor.role("ADMIN"); long id = db.insert("INSERT INTO houses(building,unit,room) VALUES(#{p.building},#{p.unit},#{p.room})", "building",Input.text(body,"building",40),"unit",Input.text(body,"unit",40),"room",Input.text(body,"room",40));
        return db.one("SELECT *,CONCAT(building,' · ',unit,' · ',room) label FROM houses WHERE id=#{p.id}","id",id);
    }
    public List<Map<String,Object>> bindings(String q,String status) {
        var user=actor.role("ADMIN","RESIDENT");
        return db.list(BINDINGS + "WHERE (#{p.admin} OR b.user_id=#{p.user}) AND (#{p.status}='' OR b.status=#{p.status}) AND (#{p.q}='' OR u.display_name LIKE CONCAT('%',#{p.q},'%')) ORDER BY b.id DESC LIMIT 200",
            "admin","ADMIN".equals(user.get("role")),"user",Actor.id(user),"q",q,"status",status);
    }
    @Transactional public Map<String,Object> apply(Map<String,Object> body) {
        long userId=Actor.id(actor.role("RESIDENT")), houseId=Input.number(body,"houseId");
        var user=db.one("SELECT house_id FROM users WHERE id=#{p.id} FOR UPDATE","id",userId);
        if(db.one("SELECT id FROM household_members WHERE user_id=#{p.user} AND (status='PENDING' OR (status='ACTIVE' AND (expires_at IS NULL OR expires_at>CURRENT_TIMESTAMP))) FOR UPDATE","user",userId)!=null) throw ApiException.conflict("您已有有效家庭或待审核申请");
        Input.required(db.one("SELECT id FROM houses WHERE id=#{p.id}","id",houseId));
        if(db.one("SELECT id FROM bindings WHERE user_id=#{p.user} AND status='PENDING' FOR UPDATE","user",userId)!=null) throw ApiException.conflict("已有待审核申请");
        long id=db.insert("INSERT INTO bindings(user_id,house_id) VALUES(#{p.user},#{p.house})","user",userId,"house",houseId);
        return db.one(BINDINGS+"WHERE b.id=#{p.id}","id",id);
    }
    @Transactional public Map<String,Object> review(long id,Map<String,Object> body) {
        actor.role("ADMIN"); boolean approved=Input.bool(body,"approved");
        String reason=approved?Input.optional(body,"reason",500):Input.text(body,"reason",500);
        var peek=Input.required(db.one("SELECT * FROM bindings WHERE id=#{p.id}","id",id));
        var user=db.one("SELECT house_id FROM users WHERE id=#{p.id} FOR UPDATE","id",Input.id(peek,"userId"));
        var binding=Input.required(db.one("SELECT * FROM bindings WHERE id=#{p.id} FOR UPDATE","id",id));
        if(!"PENDING".equals(binding.get("status"))) throw ApiException.conflict("申请已审核");
        if(approved) households.approveLegacy(Input.id(binding,"userId"),Input.id(binding,"houseId"),Actor.id(actor.current()));
        db.update("UPDATE bindings SET status=#{p.status},reason=#{p.reason} WHERE id=#{p.id}","id",id,"status",approved?"APPROVED":"REJECTED","reason",reason);
        if(approved) db.update("UPDATE users SET house_id=#{p.house} WHERE id=#{p.user}","house",binding.get("houseId"),"user",binding.get("userId"));
        notifications.send(Input.id(binding,"userId"),approved?"房屋认证已通过":"房屋认证未通过",approved?"您现在可以使用报修、投诉和活动报名服务。":reason);
        return db.one(BINDINGS+"WHERE b.id=#{p.id}","id",id);
    }
    public List<Map<String,Object>> staff() {
        access.require("DISPATCH"); return db.list("SELECT id,username,display_name,phone,role,enabled,house_id,NULL house_label FROM users WHERE role='STAFF' ORDER BY id LIMIT 200").stream().map(this::skills).toList();
    }
    private Map<String,Object> skills(Map<String,Object> user) {
        user.put("skills",db.list("SELECT category FROM staff_skills WHERE user_id=#{p.id} ORDER BY category","id",user.get("id")).stream().map(row->row.get("category")).toList()); return actor.enrich(user);
    }
    @Transactional public Map<String,Object> createStaff(Map<String,Object> body) {
        actor.role("ADMIN"); List<String> skills=validSkills(body);
        long id=db.insert("INSERT INTO users(username,password_hash,display_name,phone,role) VALUES(#{p.username},#{p.hash},#{p.name},#{p.phone},'STAFF')","username",AuthController.validUsername(body),"hash",passwords.encode(AuthController.validPassword(body,"password")),"name",Input.text(body,"displayName",40),"phone",AuthController.phone(body));
        saveSkills(id,skills);savePermissions(id,body,true);return staffDetail(id);
    }
    @Transactional public Map<String,Object> updateStaff(long id,Map<String,Object> body) {
        actor.role("ADMIN");List<String> skills=validSkills(body);
        Input.required(db.one("SELECT id FROM users WHERE id=#{p.id} AND role='STAFF' FOR UPDATE","id",id));
        boolean enabled=Input.bool(body,"enabled");
        if(!enabled && db.one("SELECT id FROM repairs WHERE assignee_id=#{p.id} AND status IN ('ASSIGNED','PROCESSING','CONFIRMING') LIMIT 1 FOR UPDATE","id",id)!=null) throw ApiException.conflict("请先处理或改派该工作人员的未完成工单");
        db.update("UPDATE users SET display_name=#{p.name},phone=#{p.phone},enabled=#{p.enabled} WHERE id=#{p.id}","id",id,"name",Input.text(body,"displayName",40),"phone",AuthController.phone(body),"enabled",enabled);
        saveSkills(id,skills);savePermissions(id,body,false);return staffDetail(id);
    }
    private Map<String,Object> staffDetail(long id) {
        return skills(Input.required(db.one("SELECT id,username,display_name,phone,role,enabled,house_id,NULL house_label FROM users WHERE id=#{p.id} AND role='STAFF'","id",id)));
    }
    private void savePermissions(long id,Map<String,Object> body,boolean creating) {
        if(!body.containsKey("permissions")&&!creating)return;
        Object raw=body.getOrDefault("permissions",List.of("INSPECTION"));
        if(!(raw instanceof List<?> list)||list.size()>4)throw ApiException.bad("岗位权限格式不正确");
        var permissions=new LinkedHashSet<String>();
        for(Object value:list){if(!(value instanceof String s)||!Access.PERMISSIONS.contains(s))throw ApiException.bad("岗位权限不正确");permissions.add(s);}
        db.update("DELETE FROM staff_permissions WHERE user_id=#{p.id}","id",id);
        for(String permission:permissions)db.update("INSERT INTO staff_permissions(user_id,permission) VALUES(#{p.id},#{p.permission})","id",id,"permission",permission);
    }
    private List<String> validSkills(Map<String,Object> body) {
        if(!(body.get("skills") instanceof List<?> list) || list.isEmpty() || list.size()>4) throw ApiException.bad("请选择 1—4 项技能");
        var result=new ArrayList<String>();
        for(Object value:list) { if(!(value instanceof String s)||!Set.of("PLUMBING","FACILITY","ENVIRONMENT","OTHER").contains(s)) throw ApiException.bad("技能类别不正确"); result.add(s); }
        return result.stream().distinct().toList();
    }
    private void saveSkills(long id,List<String> skills) {
        db.update("DELETE FROM staff_skills WHERE user_id=#{p.id}","id",id);
        for(String skill:skills) db.update("INSERT INTO staff_skills(user_id,category) VALUES(#{p.id},#{p.category})","id",id,"category",skill);
    }
}
