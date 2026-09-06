package com.community.demo;

import com.community.persistence.Db;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;

/** Fictional teaching data. This runner is enabled only by the explicit demo profile. */
@Component @Profile("demo") @org.springframework.core.annotation.Order(0)
public class DemoData implements CommandLineRunner {
    private final Db db;private final PasswordEncoder passwords;
    public DemoData(Db db,PasswordEncoder passwords){this.db=db;this.passwords=passwords;}
    @Override @Transactional public void run(String... args){
        if(db.one("SELECT id FROM users LIMIT 1")!=null)return;
        for(int building=1;building<=4;building++)for(int floor=1;floor<=3;floor++)
            db.insert("INSERT INTO houses(building,unit,room) VALUES(#{p.building},'1 单元',#{p.room})","building",building+" 号楼","room",floor+"01 室");
        String hash=passwords.encode("Community123!");
        long admin=user("admin","林知夏 · 社区管家","ADMIN",null,hash);
        long staff=user("staff","陈师傅","STAFF",null,hash);
        long staff2=user("staff2","吴师傅","STAFF",null,hash);
        long resident=user("resident","许清禾","RESIDENT",1L,hash);
        long resident2=user("resident2","陆景明","RESIDENT",4L,hash);
        for(String skill:new String[]{"PLUMBING","FACILITY","OTHER"})db.update("INSERT INTO staff_skills(user_id,category) VALUES(#{p.user},#{p.category})","user",staff,"category",skill);
        for(String skill:new String[]{"ENVIRONMENT","FACILITY","OTHER"})db.update("INSERT INTO staff_skills(user_id,category) VALUES(#{p.user},#{p.category})","user",staff2,"category",skill);
        db.insert("INSERT INTO bindings(user_id,house_id,status,reason) VALUES(#{p.user},1,'APPROVED','演示认证资料')","user",resident);
        db.insert("INSERT INTO bindings(user_id,house_id,status,reason) VALUES(#{p.user},4,'APPROVED','演示认证资料')","user",resident2);
        announcement("关于秋季公共设施检修的温馨提醒","为了让大家住得更安心，物业将于本周三 09:00—12:00 对公共照明与健身设施进行例行检查。请留意现场指引，远离临时围挡。感谢每一位邻居的理解与配合。",true);
        announcement("让旧书遇见新朋友｜社区共享书架开放","社区服务中心一层的共享书架已开放。欢迎带来保存完好的书籍，在扉页留下你的推荐语。开放时间为每日 08:30—18:00，借阅请在服务台登记。",false);
        announcement("文明养宠，从牵好一根绳开始","遛宠请牵绳，及时清理宠物粪便，避开儿童游乐区。社区便民清洁袋可在各楼栋入口领取。让彼此的生活都多一份舒适。",false);
        db.insert("INSERT INTO announcements(title,content,pinned,status) VALUES('下月服务计划（待审核）','本条为管理员草稿，居民不可见。',FALSE,'DRAFT')");
        activity("把秋天种进生活里","和邻居一起认识香草、制作迷你盆栽。活动提供基础园艺材料，欢迎大朋友、小朋友一起参加。请自带水杯。","社区花园 · 东侧廊架",7,24);
        activity("周末邻里读书会","带上一本最近喜欢的书，用十分钟分享一段打动你的文字。我们为每一位参与者准备了书签和一杯热茶。","邻里客厅 · 共享书架旁",10,18);
        activity("旧物新生 · 周末交换集市","让闲置物品找到新的主人。请带来干净、完整、可正常使用的物品，现场以物换物，不进行现金交易。","中央广场",14,40);
        knowledge("如何提交房屋报修？","报修 水管 漏水 维修 进度","完成房屋认证后，在「我的报修」点击「提交报修」，填写问题描述和具体位置，可上传最多五张图片。系统会根据问题类别尝试派单。工作人员完成后，请在详情页确认结果；仍有问题可填写原因退回。确认完成后可进行一次评分。");
        knowledge("社区物业服务中心在哪里？","物业 服务中心 地址 咨询 联系","社区物业服务中心位于 1 号楼旁的邻里客厅一层。服务时间为工作日 08:30—18:00。线上可通过「投诉建议」留言，物业受理后会在站内通知中告知进度。本地址仅用于课程演示。");
        knowledge("房屋认证需要哪些步骤？","房屋 认证 绑定 审核","注册后进入「个人中心」，选择所在楼栋、单元和房号提交认证申请。管理员审核通过后即可使用报修、投诉和活动报名服务。若被驳回，请查看原因并重新申请。不需要上传身份证照片。");
        knowledge("活动报名和取消规则","活动 报名 取消 名额 截止","已认证居民可在活动详情中报名。每人每场活动仅占用一个名额；报名截止前可取消并释放名额，之后仍可在有名额时重新报名。活动取消时，已报名居民会收到站内通知。");
        knowledge("垃圾分类与便民清洁服务","垃圾 分类 卫生 保洁 环境","生活垃圾请分类投放至小区南门旁的分类点。大件废弃物请先到物业服务中心预约清运，勿堆放在消防通道。发现公共区域保洁问题，可通过「我的报修」描述位置和情况。");
        String[] titles={"厨房水龙头持续漏水","2 号楼单元门闭合异常","花园步道落叶需要清理","客厅插座跳闸","儿童活动区座椅松动","楼道照明已修复"};
        String[] descriptions={"厨房水龙头关闭后仍漏水，希望师傅帮忙检查。","单元门无法正常闭合，晚上有较大声响。","花园步道有较多落叶，雨后容易滑倒。","使用电器时插座跳闸，请检查电路。","儿童活动区木制座椅螺丝松动。","一层公共路灯损坏，现已更换灯泡。"};
        String[] statuses={"ASSIGNED","PROCESSING","PENDING","CONFIRMING","COMPLETED","COMPLETED"};
        String[] categories={"PLUMBING","FACILITY","ENVIRONMENT","PLUMBING","FACILITY","FACILITY"};
        for(int i=0;i<titles.length;i++){
            var created=LocalDateTime.now().minusDays(i+1).withNano(0);Long assignee=i==2?null:staff;
            long repair=db.insert("INSERT INTO repairs(title,description,location,category,status,resident_id,assignee_id,assignment_reason,created_at,completed_at) VALUES(#{p.title},#{p.description},#{p.location},#{p.category},#{p.status},#{p.resident},#{p.staff},#{p.reason},#{p.created},#{p.completed})","title",titles[i],"description",descriptions[i],"location",i==2?"社区花园":"1 号楼 · 1 单元 · 101 室","category",categories[i],"status",statuses[i],"resident",i==1?resident2:resident,"staff",assignee,"reason",i==2?"等待人工分派":"演示工单：按对应技能分派","created",created,"completed",i>=4?created.plusHours(6+i):null);
            db.insert("INSERT INTO repair_history(repair_id,actor_id,from_status,to_status,note,created_at) VALUES(#{p.repair},#{p.actor},NULL,'PENDING','居民提交报修',#{p.created})","repair",repair,"actor",i==1?resident2:resident,"created",created);
            if(i!=2)db.insert("INSERT INTO repair_history(repair_id,actor_id,from_status,to_status,note,created_at) VALUES(#{p.repair},#{p.actor},'PENDING','ASSIGNED','根据对应技能分派工作人员',#{p.created})","repair",repair,"actor",admin,"created",created.plusMinutes(5));
            if(i==1||i>=3)db.insert("INSERT INTO repair_history(repair_id,actor_id,from_status,to_status,note,created_at) VALUES(#{p.repair},#{p.actor},'ASSIGNED','PROCESSING','工作人员已到现场处理',#{p.created})","repair",repair,"actor",staff,"created",created.plusHours(1));
            if(i>=3)db.insert("INSERT INTO repair_history(repair_id,actor_id,from_status,to_status,note,created_at) VALUES(#{p.repair},#{p.actor},'PROCESSING','CONFIRMING','已完成检修，请居民确认',#{p.created})","repair",repair,"actor",staff,"created",created.plusHours(3));
            if(i>=4){db.insert("INSERT INTO repair_history(repair_id,actor_id,from_status,to_status,note,created_at) VALUES(#{p.repair},#{p.actor},'CONFIRMING','COMPLETED','居民确认问题已解决',#{p.created})","repair",repair,"actor",resident,"created",created.plusHours(6+i));db.insert("INSERT INTO repair_ratings(repair_id,score,comment) VALUES(#{p.repair},5,'响应及时，处理很仔细，谢谢师傅。')","repair",repair);}
        }
        db.insert("INSERT INTO complaints(title,content,resident_id,status,reply,closed_at) VALUES('夜间广场音响音量建议','希望晚间活动适当降低音响音量，让邻居们安静休息。',#{p.user},'CLOSED','已与活动负责人沟通，将在 20:00 后降低音量，感谢您为社区提出建议。',CURRENT_TIMESTAMP)","user",resident);
        db.insert("INSERT INTO notifications(user_id,title,content) VALUES(#{p.user},'欢迎回到青禾里','您的房屋认证已通过。报修、活动报名和社区问答都可以在这里找到。')","user",resident);
    }
    private long user(String username,String name,String role,Long house,String hash){return db.insert("INSERT INTO users(username,password_hash,display_name,phone,role,house_id) VALUES(#{p.username},#{p.hash},#{p.name},'',#{p.role},#{p.house})","username",username,"hash",hash,"name",name,"role",role,"house",house);}
    private void announcement(String title,String content,boolean pinned){db.insert("INSERT INTO announcements(title,content,pinned,status) VALUES(#{p.title},#{p.content},#{p.pinned},'PUBLISHED')","title",title,"content",content,"pinned",pinned);}
    private void knowledge(String title,String keywords,String content){db.insert("INSERT INTO knowledge(title,keywords,content,status) VALUES(#{p.title},#{p.keywords},#{p.content},'PUBLISHED')","title",title,"keywords",keywords,"content",content);}
    private void activity(String title,String content,String location,int days,int capacity){var start=LocalDateTime.now().plusDays(days).withHour(14).withMinute(0).withSecond(0).withNano(0);db.insert("INSERT INTO activities(title,content,location,starts_at,ends_at,registration_deadline,capacity,status) VALUES(#{p.title},#{p.content},#{p.location},#{p.start},#{p.end},#{p.deadline},#{p.capacity},'PUBLISHED')","title",title,"content",content,"location",location,"start",start,"end",start.plusHours(2),"deadline",start.minusDays(1),"capacity",capacity);}
}
