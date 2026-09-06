package com.community.reservation;

import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class ReservationController {
    private final ReservationService service;

    public ReservationController(ReservationService service) {
        this.service = service;
    }

    @GetMapping("/resources")
    public Object resources(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "0") int people,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.resources(q, people, page, size);
    }

    @PostMapping("/resources")
    public Object createResource(@RequestBody Map<String, Object> body) {
        return service.save(null, body);
    }

    @PutMapping("/resources/{id}")
    public Object updateResource(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return service.save(id, body);
    }

    @GetMapping("/resources/available")
    public Object available(
            @RequestParam String date,
            @RequestParam(defaultValue = "1") int people,
            @RequestParam(defaultValue = "") String q) {
        return service.available(date, people, q);
    }

    @GetMapping("/resources/{id}/slots")
    public Object slots(@PathVariable long id, @RequestParam String date) {
        return service.slots(id, date);
    }

    @PostMapping("/resources/{id}/close")
    public Object close(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return service.close(id, body);
    }

    @GetMapping("/reservations")
    public Object reservations(
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.list(status, page, size);
    }

    @PostMapping("/reservations")
    public Object create(@RequestBody Map<String, Object> body) {
        return service.create(body);
    }

    @GetMapping("/reservations/{id}")
    public Object detail(@PathVariable long id) {
        return service.detail(id);
    }

    @PostMapping("/reservations/{id}/cancel")
    public Object cancel(@PathVariable long id) {
        return service.cancel(id);
    }

    @PostMapping("/reservations/{id}/checkin")
    public Object checkin(@PathVariable long id) {
        return service.checkin(id);
    }

    @GetMapping("/reservations/waitlist")
    public Object waitlist() {
        return service.waitlist();
    }

    @PostMapping("/reservations/waitlist")
    public Object join(@RequestBody Map<String, Object> body) {
        return service.joinWaitlist(body);
    }

    @PostMapping("/reservations/waitlist/{id}/confirm")
    public Object confirm(@PathVariable long id) {
        return service.waitAction(id, true);
    }

    @PostMapping("/reservations/waitlist/{id}/cancel")
    public Object cancelWait(@PathVariable long id) {
        return service.waitAction(id, false);
    }
}
