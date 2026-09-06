package com.community.assistant;

import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/operations/reports")
public class ReportController {
    private final ReportService service;

    public ReportController(ReportService service) {
        this.service = service;
    }

    @GetMapping
    public Object list() {
        return service.list();
    }

    @PostMapping
    public Object create(@RequestBody Map<String, Object> body) {
        return service.create(body);
    }

    @GetMapping("/{id}")
    public Object detail(@PathVariable long id) {
        return service.detail(id);
    }

    @GetMapping("/{id}/sources")
    public Object sources(
            @PathVariable long id,
            @RequestParam String metric,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.sources(id, metric, page, size);
    }

    @PutMapping("/{id}")
    public Object edit(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return service.edit(id, body);
    }

    @PostMapping("/{id}/publish")
    public Object publish(@PathVariable long id) {
        return service.publish(id);
    }
}
