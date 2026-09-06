package com.community.household;

import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/households")
public class HouseholdController {
    private final HouseholdService service;

    public HouseholdController(HouseholdService service) { this.service = service; }

    @GetMapping("/current")
    public Object current() { return service.current(); }

    @GetMapping("/members")
    public Object members(@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size,
                          @RequestParam(defaultValue = "") String status, @RequestParam(required = false) Long houseId) {
        return service.list(page, size, status, houseId);
    }

    @PostMapping("/applications")
    public Object apply(@RequestBody Map<String, Object> body) { return service.apply(body); }

    @PostMapping("/invitations")
    public Object invite(@RequestBody Map<String, Object> body) { return service.invite(body); }

    @PostMapping("/invitations/{id}/respond")
    public Object respond(@PathVariable long id, @RequestBody Map<String, Object> body) { return service.respond(id, body); }

    @PostMapping("/members/{id}/review")
    public Object review(@PathVariable long id, @RequestBody Map<String, Object> body) { return service.review(id, body); }

    @PutMapping("/members/{id}")
    public Object update(@PathVariable long id, @RequestBody Map<String, Object> body) { return service.update(id, body); }

    @PostMapping("/members/{id}/leave")
    public Object leave(@PathVariable long id, @RequestBody Map<String, Object> body) { return service.leave(id, body); }

    @GetMapping("/members/{id}/history")
    public Object history(@PathVariable long id) { return service.history(id); }
}
