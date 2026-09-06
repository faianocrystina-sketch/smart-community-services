package com.community.operations;

import com.community.persistence.Db;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("demo")
@Order(30)
public class OperationsDemo implements CommandLineRunner {
    private final Db db;
    private final InspectionService inspections;

    public OperationsDemo(Db db, InspectionService inspections) {
        this.db = db;
        this.inspections = inspections;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (db.one("SELECT id FROM assets LIMIT 1") != null) return;
        var staff = db.one("SELECT id FROM users WHERE username='staff'");
        if (staff == null) return;
        long lighting =
                db.insert(
                        "INSERT INTO assets(code,name,category,location,description)"
                            + " VALUES('QHL-LIGHT-01','花园主步道照明','FACILITY','社区花园 · 东侧主步道','12"
                            + " 组庭院灯。检查灯罩、供电及地面固定件，资料为课程虚构。')");
        long water =
                db.insert(
                        "INSERT INTO assets(code,name,category,location,description)"
                            + " VALUES('QHL-WATER-01','1 号楼公共给水阀','PLUMBING','1 号楼 ·"
                            + " 地面设备间','物业巡检对象，记录阀门渗漏、压力表外观和周围积水。')");
        db.insert(
                "INSERT INTO assets(code,name,category,location,description)"
                    + " VALUES('QHL-FIT-01','儿童活动区木质座椅','FACILITY','中央广场 ·"
                    + " 儿童活动区','检查螺丝、边缘与扶手，发现松动后先设置提示。')");
        long template = db.insert("INSERT INTO inspection_templates(name) VALUES('公共设施日常检查 v1')");
        db.update(
                "INSERT INTO inspection_template_items(template_id,item_index,label,required_photo)"
                    + " VALUES(#{p.id},0,'外观与固定件完好',FALSE),(#{p.id},1,'使用功能正常、周围无安全障碍',FALSE)",
                "id",
                template);
        db.insert(
                "INSERT INTO"
                    + " inspection_plans(name,asset_id,template_id,assignee_id,start_date,interval_days)"
                    + " VALUES('花园照明每日巡检',#{p.asset},#{p.template},#{p.staff},CURRENT_DATE,1)",
                "asset",
                lighting,
                "template",
                template,
                "staff",
                staff.get("id"));
        db.insert(
                "INSERT INTO"
                    + " inspection_plans(name,asset_id,template_id,assignee_id,start_date,interval_days)"
                    + " VALUES('公共水阀每周巡检',#{p.asset},#{p.template},#{p.staff},CURRENT_DATE,7)",
                "asset",
                water,
                "template",
                template,
                "staff",
                staff.get("id"));
        db.insert(
                "INSERT INTO"
                    + " resources(name,location,description,people_capacity,slot_minutes,capacity,open_time,close_time)"
                    + " VALUES('邻里活动室','邻里客厅 ·"
                    + " 二层','适合读书、小型生日活动和桌游，使用后请恢复桌椅。',16,60,1,'08:00','20:00')");
        db.insert(
                "INSERT INTO"
                    + " resources(name,location,description,people_capacity,slot_minutes,capacity,open_time,close_time)"
                    + " VALUES('社区羽毛球场','中央运动区','每个固定时段预约一组，居民自备球拍。',8,30,1,'08:00','20:00')");
        db.update("UPDATE repairs SET asset_id=#{p.asset} WHERE title='厨房水龙头持续漏水'", "asset", water);
        inspections.generateSystem(java.time.LocalDate.now());
    }
}
