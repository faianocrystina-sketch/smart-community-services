package com.community.repair;

import com.community.common.*;
import com.community.persistence.Db;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class AutoAssignment {
    private final Db db;private final RepairClassifier classifier;private final Notifications notifications;
    public AutoAssignment(Db db,RepairClassifier classifier,Notifications notifications){this.db=db;this.classifier=classifier;this.notifications=notifications;}
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void attempt(long repairId) {
        var repair=db.one("SELECT * FROM repairs WHERE id=#{p.id} FOR UPDATE","id",repairId);
        if(repair==null || !"PENDING".equals(repair.get("status"))) return;
        var result=classifier.classify((String)repair.get("description"));
        db.update("UPDATE repairs SET category=#{p.category},assignment_reason=#{p.reason} WHERE id=#{p.id} AND status='PENDING'","id",repairId,"category",result.category(),"reason",result.reason());
        if(!result.confident()) return;
        // Lock matching staff in stable order so concurrent automatic assignments observe updated workload.
        var staff=db.list("SELECT u.id FROM users u JOIN staff_skills s ON s.user_id=u.id WHERE u.role='STAFF' AND u.enabled=TRUE AND s.category=#{p.category} ORDER BY u.id FOR UPDATE","category",result.category());
        if(staff.isEmpty()) {
            db.update("UPDATE repairs SET assignment_reason=#{p.reason} WHERE id=#{p.id}","id",repairId,"reason",result.reason()+"；暂无可用工作人员，等待人工分派");return;
        }
        long chosen=-1,best=Long.MAX_VALUE;
        for(var person:staff) {
            long id=Input.id(person,"id");
            // Locking read avoids an old REPEATABLE READ snapshot when another allocator just committed.
            long count=db.list("SELECT id FROM repairs WHERE assignee_id=#{p.id} AND status IN ('ASSIGNED','PROCESSING','CONFIRMING') FOR UPDATE","id",id).size();
            if(count<best){best=count;chosen=id;}
        }
        String reason=result.reason()+"；按技能匹配及最少未完成工单分派（当前 "+best+" 单）";
        Input.changed(db.update("UPDATE repairs SET status='ASSIGNED',assignee_id=#{p.staff},assignment_reason=#{p.reason} WHERE id=#{p.id} AND status='PENDING'","id",repairId,"staff",chosen,"reason",reason));
        db.insert("INSERT INTO repair_history(repair_id,actor_id,from_status,to_status,note) VALUES(#{p.id},NULL,'PENDING','ASSIGNED',#{p.note})","id",repairId,"note",reason);
        notifications.send(chosen,"您有新的报修工单",repair.get("title")+"，请及时处理。");
        notifications.send(Input.id(repair,"residentId"),"报修已分派",repair.get("title")+" 已分派给物业工作人员。");
    }
}
