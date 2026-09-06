package com.community.content;

import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @RequestMapping("/api/v1")
public class ContentController {
    private final ContentService service;
    public ContentController(ContentService service){this.service=service;}
    @GetMapping("/complaints") public Object complaints(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String status){return service.complaints(q,status);}
    @PostMapping("/complaints") public Object complaint(@RequestBody Map<String,Object> body){return service.complaint(body);}
    @PostMapping("/complaints/{id}/{action:accept|reply}") public Object complaintAction(@PathVariable long id,@PathVariable String action,@RequestBody Map<String,Object> body){return service.complaintAction(id,action,body);}
    @GetMapping("/{type:announcements|knowledge}") public Object list(@PathVariable String type,@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String status){return service.list(type,q,status);}
    @GetMapping("/{type:announcements|knowledge}/{id}") public Object detail(@PathVariable String type,@PathVariable long id){return service.detail(type,id);}
    @PostMapping("/{type:announcements|knowledge}") public Object create(@PathVariable String type,@RequestBody Map<String,Object> body){return service.save(type,null,body);}
    @PutMapping("/{type:announcements|knowledge}/{id}") public Object update(@PathVariable String type,@PathVariable long id,@RequestBody Map<String,Object> body){return service.save(type,id,body);}
    @GetMapping("/notifications") public Object notifications(){return service.notifications();}
    @PostMapping("/notifications/{id}/read") public Object read(@PathVariable long id){return service.read(id);}
    @GetMapping("/statistics") public Object statistics(){return service.statistics();}
}
