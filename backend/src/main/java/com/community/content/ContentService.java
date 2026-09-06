package com.community.content;

import com.community.auth.Actor;
import com.community.common.*;
import com.community.persistence.Db;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class ContentService {
    private final Db db;private final Actor actor;private final Notifications notifications;
    private final com.community.knowledge.KnowledgeCatalog knowledge;
    public ContentService(Db db,Actor actor,Notifications notifications,com.community.knowledge.KnowledgeCatalog knowledge){this.db=db;this.actor=actor;this.notifications=notifications;this.knowledge=knowledge;}
    public List<Map<String,Object>> complaints(String q,String status) {
        var user=actor.role("ADMIN","RESIDENT");
        return db.list("SELECT c.*,u.display_name resident_name FROM complaints c JOIN users u ON u.id=c.resident_id WHERE (#{p.admin} OR c.resident_id=#{p.user}) AND (#{p.status}='' OR c.status=#{p.status}) AND (#{p.q}='' OR c.title LIKE CONCAT('%',#{p.q},'%')) ORDER BY c.id DESC LIMIT 200","admin","ADMIN".equals(user.get("role")),"user",Actor.id(user),"status",status,"q",q);
    }
    @Transactional public Map<String,Object> complaint(Map<String,Object> body){
        long userId=Actor.id(actor.verified());
        long id=db.insert("INSERT INTO complaints(title,content,resident_id) VALUES(#{p.title},#{p.content},#{p.user})","title",Input.text(body,"title",120),"content",Input.text(body,"content",5000),"user",userId);
        return complaintDetail(id);
    }
    private Map<String,Object> complaintDetail(long id){return db.one("SELECT c.*,u.display_name resident_name FROM complaints c JOIN users u ON u.id=c.resident_id WHERE c.id=#{p.id}","id",id);}
    @Transactional public Map<String,Object> complaintAction(long id,String action,Map<String,Object> body){
        actor.role("ADMIN");var row=Input.required(db.one("SELECT * FROM complaints WHERE id=#{p.id} FOR UPDATE","id",id));
        if(action.equals("accept")) {
            if(!"PENDING".equals(row.get("status")))throw ApiException.conflict("投诉已受理");
            Input.changed(db.update("UPDATE complaints SET status='PROCESSING' WHERE id=#{p.id} AND status='PENDING'","id",id));
            notifications.send(Input.id(row,"residentId"),"投诉已受理",row.get("title")+" 已受理，物业正在跟进。");
        }else {
            if(!"PROCESSING".equals(row.get("status")))throw ApiException.conflict("仅可办结处理中的投诉");
            String reply=Input.text(body,"reply",5000);
            Input.changed(db.update("UPDATE complaints SET status='CLOSED',reply=#{p.reply},closed_at=CURRENT_TIMESTAMP WHERE id=#{p.id} AND status='PROCESSING'","id",id,"reply",reply));
            notifications.send(Input.id(row,"residentId"),"投诉已有回复",row.get("title")+" 已办结，请查看物业回复。");
        }
        return complaintDetail(id);
    }
    public List<Map<String,Object>> list(String type,String q,String status){
        if(type.equals("knowledge"))return knowledge.list(q,status);
        boolean admin="ADMIN".equals(actor.current().get("role"));String table=table(type);
        return db.list("SELECT * FROM "+table+" WHERE (#{p.admin} OR status='PUBLISHED') AND (#{p.status}='' OR status=#{p.status}) AND (#{p.q}='' OR title LIKE CONCAT('%',#{p.q},'%') OR content LIKE CONCAT('%',#{p.q},'%')) ORDER BY "+(table.equals("announcements")?"pinned DESC,":"")+"id DESC LIMIT 200","admin",admin,"status",status,"q",q);
    }
    public Map<String,Object> detail(String type,long id){
        if(type.equals("knowledge"))return knowledge.detail(id);
        boolean admin="ADMIN".equals(actor.current().get("role"));
        return Input.required(db.one("SELECT * FROM "+table(type)+" WHERE id=#{p.id} AND (#{p.admin} OR status='PUBLISHED')","id",id,"admin",admin));
    }
    @Transactional public Map<String,Object> save(String type,Long id,Map<String,Object> body){
        if(type.equals("knowledge"))return knowledge.save(id,body);
        actor.role("ADMIN");String table=table(type),title=Input.text(body,"title",120),content=Input.text(body,"content",20000);
        String status=table.equals("announcements")?Input.choice(body,"status","DRAFT","PUBLISHED","WITHDRAWN"):Input.choice(body,"status","DRAFT","PUBLISHED");
        if(id!=null) Input.required(db.one("SELECT id FROM "+table+" WHERE id=#{p.id} FOR UPDATE","id",id));
        if(table.equals("announcements")) {
            boolean pinned=Input.bool(body,"pinned");
            if(id==null)id=db.insert("INSERT INTO announcements(title,content,pinned,status) VALUES(#{p.title},#{p.content},#{p.pinned},#{p.status})","title",title,"content",content,"pinned",pinned,"status",status);
            else db.update("UPDATE announcements SET title=#{p.title},content=#{p.content},pinned=#{p.pinned},status=#{p.status} WHERE id=#{p.id}","id",id,"title",title,"content",content,"pinned",pinned,"status",status);
        }else {
            String keywords=Input.optional(body,"keywords",400);
            if(id==null)id=db.insert("INSERT INTO knowledge(title,content,keywords,status) VALUES(#{p.title},#{p.content},#{p.keywords},#{p.status})","title",title,"content",content,"keywords",keywords,"status",status);
            else db.update("UPDATE knowledge SET title=#{p.title},content=#{p.content},keywords=#{p.keywords},status=#{p.status} WHERE id=#{p.id}","id",id,"title",title,"content",content,"keywords",keywords,"status",status);
        }
        return detail(type,id);
    }
    private String table(String type){return switch(type){case "announcements"->"announcements";case "knowledge"->"knowledge";default->throw ApiException.missing();};}
    public List<Map<String,Object>> notifications(){return db.list("SELECT id,title,content,is_read AS `read`,created_at FROM notifications WHERE user_id=#{p.id} ORDER BY id DESC LIMIT 200","id",Actor.id(actor.current()));}
    public Object read(long id){long userId=Actor.id(actor.current());Input.required(db.one("SELECT id FROM notifications WHERE id=#{p.id} AND user_id=#{p.user}","id",id,"user",userId));db.update("UPDATE notifications SET is_read=TRUE WHERE id=#{p.id} AND user_id=#{p.user}","id",id,"user",userId);return Map.of("message","已标记已读");}
    public Map<String,Object> statistics(){
        actor.role("ADMIN");
        var result=db.one("SELECT COUNT(*) total_repairs,COALESCE(SUM(status NOT IN ('COMPLETED','CANCELLED')),0) unfinished_repairs,COALESCE(ROUND(AVG(CASE WHEN status='COMPLETED' THEN TIMESTAMPDIFF(SECOND,created_at,completed_at)/3600.0 END),2),0) average_hours FROM repairs");
        result.put("averageRating",db.one("SELECT COALESCE(ROUND(AVG(score),2),0) value FROM repair_ratings").get("value"));
        result.put("totalRegistrations",db.one("SELECT COUNT(*) value FROM activity_registrations r JOIN activities a ON a.id=r.activity_id WHERE r.active=TRUE AND a.status<>'CANCELLED'").get("value"));
        result.put("categories",db.list("SELECT category,COUNT(*) count FROM repairs GROUP BY category ORDER BY category"));
        result.put("statuses",db.list("SELECT status,COUNT(*) count FROM repairs GROUP BY status ORDER BY status"));return result;
    }
}
