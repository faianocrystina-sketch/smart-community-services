package com.community.assistant;

import com.community.knowledge.KnowledgeCatalog;
import com.community.persistence.Db;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Fictional, published operating guides; no personal records are placed in the knowledge index. */
@Component
@Profile("demo")
@Order(40)
public class IntelligentDemo implements CommandLineRunner {
    private final Db db;
    private final KnowledgeCatalog catalog;

    public IntelligentDemo(Db db, KnowledgeCatalog catalog) {
        this.db = db;
        this.catalog = catalog;
    }

    @Override
    public void run(String... args) {
        guide(
                "活动室与公共场地预约指南",
                "预约 活动室 场地 人数 时段 候补",
                "完成房屋认证后，在资源预约页选择日期、场地和具体时段，填写人数及用途。人数不能超过场地容纳人数，名额在确认时核验。多个连续时段必须全部有名额才能成功。你也可以告诉智能助手日期、人数和时间，先核对方案，再确认草稿。方案展示不代表已占位。实际开放时间和容量以资源页面为准。");
        guide(
                "预约候补、签到和临时关闭说明",
                "候补 递补 取消 签到 关闭",
                "时段满额时可以加入候补。空出名额后按申请顺序提供临时占位，需在收到通知后的十五分钟内确认。逾期未确认会释放占位并递补下一位。到场后联系资源管理人员登记签到。临时关闭资源会取消受影响预约并发送通知，请留意消息中心。");
        guide(
                "家庭成员加入与账单管理权限",
                "家庭 邀请 租户 业主 成员 到期 账单 权限",
                "业主、租户和家庭成员都需要审核有效的家庭关系。邀请被接受后仍须审核，邀请本身不会授予账单权限。管理员可以指定账单管理成员；每人最多一套有效房屋。家庭成员退出、到期或账单权限撤销后，不能再查看该家庭账单和助手中的历史账单说明。");
        guide(
                "账单差额核对与费用异议",
                "账单 差额 收费 明细 异议 调整 物业费",
                "账单金额由已批准收费规则计算。账单对比展示当前账单和较早账期的对比账单，差额由后端计算；两张账单的差额不一定等于整个账期费用差额。请检查收费项目、单价、数量和调整记录。仍有疑问可在账单详情或智能助手中提交异议草稿，确认后由财务答复。模型说明仅供辅助，不能修改金额或减免费用。");
        guide(
                "线下收款登记与复核说明",
                "收款 缴费 线下 凭据 复核 冲正",
                "本平台课程演示只支持线下收款登记，不提供真实在线支付。财务登记凭据和金额后，必须由另一位有财务权限的人员核实。复核通过才计入已收金额。已发布账单保留原始明细，更正产生调整记录；错误收款使用冲正并保留原因和操作记录。");
        guide(
                "公共设施巡检与维修复检",
                "设施 巡检 异常 图片 维修 复检",
                "物业按巡检计划检查公共设施，记录每项结果和必要图片。异常结果关联维修工单，同一个巡检异常不会重复建单。维修人员提交处理结果后，由巡检人员复检；仍异常则继续维修，复检合格后完成闭环。居民可以在设施页面查看公开资料，私人报修图片和描述受归属权限保护。");
        guide(
                "智能助手图片和办理确认规则",
                "智能 助手 图片 隐私 草稿 确认 模型",
                "智能助手只接受你本人上传的图片。勾选同意后，所选图片或必要账单核对信息才会发送给配置的模型服务。识别结果是疑似现象，需你核对现场。模型没有改账、派单或删除数据权限。报修、预约和账单异议都先生成十五分钟有效的草稿，点击确认后业务服务再次检查账号权限、状态和容量。重复点击确认不会重复办理。");
        db.update(
                "INSERT IGNORE INTO"
                    + " knowledge_revisions(knowledge_id,version,title,keywords,content,status,scope,valid_from,valid_until)"
                    + " SELECT"
                    + " id,version,title,keywords,content,status,scope,valid_from,valid_until FROM"
                    + " knowledge");
        for (var row : db.list("SELECT * FROM knowledge")) catalog.ensureChunks(row);
    }

    private void guide(String title, String keywords, String content) {
        if (db.one("SELECT id FROM knowledge WHERE title=#{p.title}", "title", title) != null)
            return;
        db.insert(
                "INSERT INTO knowledge(title,keywords,content,status,scope)"
                        + " VALUES(#{p.title},#{p.keywords},#{p.content},'PUBLISHED','课程演示社区')",
                "title",
                title,
                "keywords",
                keywords,
                "content",
                content);
    }
}
