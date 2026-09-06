package com.community.knowledge;

import com.community.auth.Actor;
import com.community.common.Input;
import com.community.persistence.Db;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @RequestMapping("/api/v1/assistant")
public class KnowledgeController {
    private final Db db;private final Actor actor;private final ModelClient model;
    public KnowledgeController(Db db,Actor actor,ModelClient model){this.db=db;this.actor=actor;this.model=model;}
    @PostMapping("/ask") public Object ask(@RequestBody Map<String,Object> body){
        actor.current();String question=Input.text(body,"question",1000);
        var sources=db.list("SELECT id,title,keywords,content,status,created_at FROM knowledge WHERE status='PUBLISHED' AND MATCH(title,keywords,content) AGAINST(#{p.q} IN NATURAL LANGUAGE MODE)>0 ORDER BY MATCH(title,keywords,content) AGAINST(#{p.q} IN NATURAL LANGUAGE MODE) DESC,id DESC LIMIT 3","q",question);
        if(sources.isEmpty())return Map.of("answer","暂未找到相关社区资料。您可以前往社区物业服务中心，或通过「投诉建议」提交具体问题。","mode","NO_RESULT","sources",List.of());
        var answer=model.answer(question,sources);
        if(answer.isPresent())return Map.of("answer",answer.get(),"mode","MODEL","sources",sources);
        String result=sources.stream().map(s->"【"+s.get("title")+"】\n"+abbreviate((String)s.get("content"),900)+" ["+s.get("id")+"]").reduce((a,b)->a+"\n\n"+b).orElse("");
        return Map.of("answer",result,"mode","RETRIEVAL","sources",sources);
    }
    private String abbreviate(String text,int length){return text.length()>length?text.substring(0,length)+"……":text;}
}
