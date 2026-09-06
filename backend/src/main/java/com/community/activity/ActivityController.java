package com.community.activity;

import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @RequestMapping("/api/v1/activities")
public class ActivityController {
    private final ActivityService service;
    public ActivityController(ActivityService service){this.service=service;}
    @GetMapping public Object list(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String status){return service.list(q,status);}
    @GetMapping("/{id}") public Object detail(@PathVariable long id){return service.detail(id);}
    @PostMapping public Object create(@RequestBody Map<String,Object> body){return service.save(null,body);}
    @PutMapping("/{id}") public Object update(@PathVariable long id,@RequestBody Map<String,Object> body){return service.save(id,body);}
    @PostMapping("/{id}/cancel") public Object cancel(@PathVariable long id){return service.cancel(id);}
    @PostMapping("/{id}/register") public Object register(@PathVariable long id){return service.register(id,true);}
    @PostMapping("/{id}/unregister") public Object unregister(@PathVariable long id){return service.register(id,false);}
}
