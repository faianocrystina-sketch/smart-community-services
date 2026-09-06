package com.community.repair;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @RequestMapping("/api/v1/repairs")
public class RepairController {
    private static final Logger log=LoggerFactory.getLogger(RepairController.class);
    private final RepairService service;private final AutoAssignment assignment;
    public RepairController(RepairService service,AutoAssignment assignment){this.service=service;this.assignment=assignment;}
    @GetMapping public Object list(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String status){return service.list(q,status);}
    @GetMapping("/{id}") public Object detail(@PathVariable long id){return service.detail(id);}
    @PostMapping public Object create(@RequestBody Map<String,Object> body){
        long id=service.create(body);
        try {assignment.attempt(id);} catch(Exception error){log.warn("Automatic assignment failed for repair {}; queued for manual dispatch",id,error);}
        return service.detail(id);
    }
    @PostMapping("/{id}/{action:assign|start|resolve|confirm|return|cancel|rate}") public Object action(@PathVariable long id,@PathVariable String action,@RequestBody Map<String,Object> body){return service.action(id,action,body);}
}
