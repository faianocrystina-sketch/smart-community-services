package com.community.knowledge;

import com.community.auth.Actor;
import com.community.common.Input;
import com.community.persistence.Db;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @RequestMapping("/api/v1/assistant")
public class KnowledgeController {
    private final KnowledgeRetrieval retrieval;
    public KnowledgeController(KnowledgeRetrieval retrieval){this.retrieval=retrieval;}
    @PostMapping("/ask") public Object ask(@RequestBody Map<String,Object> body){
        return retrieval.answer(Input.text(body,"question",1000));
    }
    private String abbreviate(String text,int length){return text.length()>length?text.substring(0,length)+"……":text;}
}
