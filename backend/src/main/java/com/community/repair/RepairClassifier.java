package com.community.repair;

import org.springframework.stereotype.Component;
import java.util.*;

@Component
public class RepairClassifier {
    private static final Map<String,List<String>> KEYWORDS = Map.of(
        "PLUMBING",List.of("漏水","水管","水龙头","停水","电路","跳闸","停电","插座","水电","下水道"),
        "FACILITY",List.of("电梯","路灯","座椅","健身器材","门禁","护栏","公共设施","单元门"),
        "ENVIRONMENT",List.of("垃圾","卫生","保洁","绿化","异味","积水","落叶","环境"),
        "OTHER",List.of("其他","咨询"));
    public record Result(String category,String reason,boolean confident) {}
    public Result classify(String description) {
        int best=0;String category="OTHER";boolean tie=false;List<String> matched=List.of();
        for(var entry:KEYWORDS.entrySet()) {
            var hits=entry.getValue().stream().filter(description::contains).toList();
            if(hits.size()>best){best=hits.size();category=entry.getKey();matched=hits;tie=false;}
            else if(hits.size()==best && best>0) tie=true;
        }
        if(best==0) return new Result("OTHER","未命中分类关键词，等待人工分派",false);
        if(tie) return new Result("OTHER","多个类别关键词分数相同，等待人工分派",false);
        return new Result(category,"命中关键词："+String.join("、",matched),true);
    }
}
