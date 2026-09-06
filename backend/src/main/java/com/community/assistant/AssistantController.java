package com.community.assistant;

import com.community.auth.Actor;
import com.community.common.*;
import com.community.knowledge.VectorIndex;
import com.community.persistence.Db;

import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/assistant")
public class AssistantController {
    private final AssistantService service;
    private final DraftService drafts;
    private final ModelGateway model;
    private final VectorIndex vector;
    private final Actor actor;
    private final Db db;

    public AssistantController(
            AssistantService service,
            DraftService drafts,
            ModelGateway model,
            VectorIndex vector,
            Actor actor,
            Db db) {
        this.service = service;
        this.drafts = drafts;
        this.model = model;
        this.vector = vector;
        this.actor = actor;
        this.db = db;
    }

    @GetMapping("/capabilities")
    public Object capabilities() {
        actor.current();
        var values = new LinkedHashMap<>(model.capabilities());
        values.put("vector", Map.of("configured", vector.configured()));
        return values;
    }

    @GetMapping("/conversations")
    public Object conversations() {
        return service.conversations();
    }

    @GetMapping("/conversations/{id}")
    public Object conversation(@PathVariable long id) {
        return service.conversation(id);
    }

    @PostMapping("/messages")
    public Object message(@RequestBody Map<String, Object> body) {
        return service.message(body);
    }

    @PostMapping("/drafts")
    public Object draft(@RequestBody Map<String, Object> body) {
        return drafts.create(body);
    }

    @GetMapping("/drafts/{id}")
    public Object draft(@PathVariable long id) {
        return drafts.detail(id);
    }

    @PostMapping("/drafts/{id}/confirm")
    public Object confirm(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return drafts.confirm(id, body);
    }

    @PostMapping("/feedback")
    public Object feedback(@RequestBody Map<String, Object> body) {
        return service.feedback(body);
    }

    @GetMapping("/runs")
    public Object runs(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        actor.role("ADMIN");
        if (page < 1 || page > 100000 || size < 1 || size > 100) throw ApiException.bad("分页参数不正确");
        return Map.of(
                "items",
                db.list(
                        "SELECT * FROM ai_runs ORDER BY id DESC LIMIT #{p.size} OFFSET #{p.offset}",
                        "size",
                        size,
                        "offset",
                        (page - 1) * size),
                "total",
                db.one("SELECT COUNT(*) n FROM ai_runs").get("n"),
                "page",
                page,
                "size",
                size);
    }

    @PostMapping("/providers/test")
    public Object test(@RequestBody Map<String, Object> body) {
        actor.role("ADMIN");
        String kind = Input.choice(body, "kind", "text", "vision", "embedding");
        if (kind.equals("embedding")) {
            long start = System.nanoTime();
            var values = model.embed("社区物业服务中心");
            return Map.of(
                    "success",
                    values.isPresent(),
                    "mode",
                    values.isPresent() ? "EMBEDDING" : "RULES",
                    "model",
                    model.embeddingModel(),
                    "reason",
                    values.isPresent() ? "向量维度 " + values.get().size() : "未配置或向量服务调用失败",
                    "latencyMs",
                    (System.nanoTime() - start) / 1000000);
        }
        List<String> images =
                kind.equals("vision")
                        ? List.of(
                                "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/l9sAAAAASUVORK5CYII=")
                        : List.of();
        return model.generate(
                        "PROVIDER_TEST",
                        "请用中文简短回答。不要执行操作。",
                        images.isEmpty() ? "请回复：社区服务模型连接成功。" : "这是一张极小的测试图片。只需说明已收到图片，不要猜测场景。",
                        images,
                        false)
                .summary();
    }
}
