package com.community.operations;

import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class InspectionController {
    private final InspectionService service;

    public InspectionController(InspectionService service) {
        this.service = service;
    }

    @GetMapping("/assets")
    public Object assets(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.assets(q, page, size);
    }

    @GetMapping("/assets/{id}")
    public Object asset(@PathVariable long id) {
        return service.asset(id);
    }

    @PostMapping("/assets")
    public Object createAsset(@RequestBody Map<String, Object> body) {
        return service.saveAsset(null, body);
    }

    @PutMapping("/assets/{id}")
    public Object updateAsset(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return service.saveAsset(id, body);
    }

    @GetMapping("/inspections/assignees")
    public Object assignees() {
        return service.assignees();
    }

    @GetMapping("/inspections/templates")
    public Object templates() {
        return service.templates();
    }

    @PostMapping("/inspections/templates")
    public Object template(@RequestBody Map<String, Object> body) {
        return service.createTemplate(body);
    }

    @GetMapping("/inspections/plans")
    public Object plans() {
        return service.plans();
    }

    @PostMapping("/inspections/plans")
    public Object plan(@RequestBody Map<String, Object> body) {
        return service.createPlan(body);
    }

    @PostMapping("/inspections/plans/{id}/toggle")
    public Object toggle(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return service.toggle(id, body);
    }

    @PostMapping("/inspections/generate")
    public Object generate(@RequestBody Map<String, Object> body) {
        return service.generate(body);
    }

    @GetMapping("/inspections/tasks")
    public Object tasks(
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.tasks(status, page, size);
    }

    @GetMapping("/inspections/tasks/{id}")
    public Object task(@PathVariable long id) {
        return service.task(id);
    }

    @PostMapping("/inspections/tasks/{id}/submit")
    public Object submit(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return service.submit(id, body);
    }

    @PostMapping("/inspections/tasks/{id}/skip")
    public Object skip(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return service.skip(id, body);
    }
}
