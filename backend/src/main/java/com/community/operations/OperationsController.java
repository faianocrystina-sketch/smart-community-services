package com.community.operations;

import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class OperationsController {
    private final OperationsService service;
    private final RepairSimilarity similarity;
    private final OperationsRules rules;
    private final com.community.auth.Access access;

    public OperationsController(
            OperationsService service,
            RepairSimilarity similarity,
            OperationsRules rules,
            com.community.auth.Access access) {
        this.service = service;
        this.similarity = similarity;
        this.rules = rules;
        this.access = access;
    }

    @GetMapping("/operations/incidents")
    public Object incidents(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.incidents(page, size);
    }

    @PostMapping("/operations/incidents")
    public Object incident(@RequestBody Map<String, Object> body) {
        return service.createIncident(body);
    }

    @PostMapping("/operations/incidents/{id}/link")
    public Object link(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return service.link(id, body);
    }

    @PostMapping("/operations/incidents/{id}/close")
    public Object closeIncident(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return service.closeIncident(id, body);
    }

    @GetMapping("/repairs/{id}/similar")
    public Object similar(@PathVariable long id) {
        return similarity.candidates(id);
    }

    @PostMapping("/repairs/{id}/similar")
    public Object semantic(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return similarity.semantic(id, body);
    }

    @GetMapping("/operations/rules")
    public Object rules() {
        access.require("DISPATCH");
        return rules.values();
    }

    @PostMapping("/repairs/{id}/{action:priority|pause|resume}")
    public Object sla(
            @PathVariable long id,
            @PathVariable String action,
            @RequestBody Map<String, Object> body) {
        return service.sla(id, action, body);
    }

    @GetMapping("/operations/duty")
    public Object duty() {
        return service.duty();
    }

    @PutMapping("/operations/duty/{id}")
    public Object saveDuty(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return service.saveDuty(id, body);
    }

    @GetMapping("/operations/todos")
    public Object todos() {
        return service.todos();
    }

    @GetMapping("/operations/alerts")
    public Object alerts(
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.alerts(status, page, size);
    }

    @PostMapping("/operations/alerts/refresh")
    public Object refresh() {
        return service.refresh();
    }

    @PostMapping("/operations/alerts/{id}/close")
    public Object closeAlert(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return service.closeAlert(id, body);
    }
}
