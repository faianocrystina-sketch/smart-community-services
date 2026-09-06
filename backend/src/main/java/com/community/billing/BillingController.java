package com.community.billing;

import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class BillingController {
    private final BillingService bills;
    private final BillingRuleService rules;

    public BillingController(BillingService bills, BillingRuleService rules) {
        this.bills = bills;
        this.rules = rules;
    }

    @GetMapping("/billing/rules")
    public Object rules(@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size, @RequestParam(defaultValue = "") String status) { return rules.rules(page, size, status); }

    @PostMapping("/billing/rules")
    public Object createRule(@RequestBody Map<String, Object> body) { return rules.saveRule(null, body); }

    @PutMapping("/billing/rules/{id}")
    public Object editRule(@PathVariable long id, @RequestBody Map<String, Object> body) { return rules.saveRule(id, body); }

    @GetMapping("/billing/batches")
    public Object batches(@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) { return rules.batches(page, size); }

    @GetMapping("/billing/batches/{id}")
    public Object batch(@PathVariable long id) { return rules.batch(id); }

    @PostMapping("/billing/batches/preview")
    public Object preview(@RequestBody Map<String, Object> body) { return rules.preview(body); }

    @PostMapping("/billing/batches/{id}/publish")
    public Object publish(@PathVariable long id) { return rules.publish(id); }

    @GetMapping("/bills")
    public Object bills(@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size,
                        @RequestParam(defaultValue = "") String period, @RequestParam(defaultValue = "") String status,
                        @RequestParam(required = false) Long houseId) { return bills.list(page, size, period, status, houseId); }

    @GetMapping("/bills/{id}")
    public Object bill(@PathVariable long id) { return bills.detail(id); }

    @GetMapping("/bills/{id}/compare")
    public Object compare(@PathVariable long id, @RequestParam(required = false) Long previousBillId) { return bills.comparison(id, previousBillId); }

    @PostMapping("/bills/{id}/disputes")
    public Object dispute(@PathVariable long id, @RequestBody Map<String, Object> body) { return bills.dispute(id, body); }

    @GetMapping("/billing/disputes")
    public Object disputes(@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size, @RequestParam(defaultValue = "") String status) { return bills.disputes(page, size, status); }

    @PostMapping("/billing/disputes/{id}/reply")
    public Object reply(@PathVariable long id, @RequestBody Map<String, Object> body) { return bills.reply(id, body); }

    @PostMapping("/bills/{id}/adjustments")
    public Object adjust(@PathVariable long id, @RequestBody Map<String, Object> body) { return bills.adjust(id, body); }

    @PostMapping("/bills/{id}/payments")
    public Object payment(@PathVariable long id, @RequestBody Map<String, Object> body) { return bills.registerPayment(id, body); }

    @GetMapping("/billing/payments")
    public Object payments(@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size, @RequestParam(defaultValue = "") String status) { return bills.payments(page, size, status); }

    @PostMapping("/billing/payments/{id}/review")
    public Object reviewPayment(@PathVariable long id, @RequestBody Map<String, Object> body) { return bills.reviewPayment(id, body); }

    @PostMapping("/bills/{id}/reversals")
    public Object reverse(@PathVariable long id, @RequestBody Map<String, Object> body) { return bills.reverse(id, body); }
}
