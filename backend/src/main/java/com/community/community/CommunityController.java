package com.community.community;

import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @RequestMapping("/api/v1")
public class CommunityController {
    private final CommunityService service;
    public CommunityController(CommunityService service){this.service=service;}
    @GetMapping("/houses") public Object houses(){return service.houses();}
    @PostMapping("/houses") public Object house(@RequestBody Map<String,Object> body){return service.house(body);}
    @GetMapping("/bindings") public Object bindings(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String status){return service.bindings(q,status);}
    @PostMapping("/bindings") public Object apply(@RequestBody Map<String,Object> body){return service.apply(body);}
    @PostMapping("/bindings/{id}/review") public Object review(@PathVariable long id,@RequestBody Map<String,Object> body){return service.review(id,body);}
    @GetMapping("/staff") public Object staff(){return service.staff();}
    @PostMapping("/staff") public Object createStaff(@RequestBody Map<String,Object> body){return service.createStaff(body);}
    @PutMapping("/staff/{id}") public Object updateStaff(@PathVariable long id,@RequestBody Map<String,Object> body){return service.updateStaff(id,body);}
}
