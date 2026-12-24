package com.community.assistant;

import com.community.persistence.Db;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;

/**
 * The provider may propose text or structured parameters; this client never executes business
 * actions.
 */
@Component
public class ModelGateway {
    public record Outcome(
            boolean success,
            String content,
            String mode,
            String reason,
            String model,
            long latencyMs,
            int inputTokens,
            int outputTokens) {
        public Map<String, Object> summary() {
            return Map.of(
                    "success",
                    success,
                    "mode",
                    mode,
                    "reason",
                    reason,
                    "model",
                    model,
                    "latencyMs",
                    latencyMs);
        }
    }

    public record Endpoint(String url, String model, String key) {
        public boolean configured() {
            return !model.isBlank() && !key.isBlank();
        }
    }

    private final Db db;
    private final TransactionTemplate tx;
    private final boolean enabled;
    private final boolean disableThinking;
    private final Endpoint text, vision, embedding;
    private final int dailyLimit;
    private final Duration timeout;
    private final HttpClient http;
    private final JsonMapper json = JsonMapper.builder().build();
    private final Semaphore concurrent = new Semaphore(2);

    public ModelGateway(
            Db db,
            TransactionTemplate tx,
            boolean enabled,
            String url,
            String model,
            String key,
            String visionUrl,
            String visionModel,
            String visionKey,
            String embeddingUrl,
            String embeddingModel,
            String embeddingKey,
            long timeoutMs,
            int dailyLimit) {
        this(
                db,
                tx,
                enabled,
                url,
                model,
                key,
                visionUrl,
                visionModel,
                visionKey,
                embeddingUrl,
                embeddingModel,
                embeddingKey,
                timeoutMs,
                dailyLimit,
                false);
    }

    @Autowired
    public ModelGateway(
            Db db,
            TransactionTemplate tx,
            @Value("${app.ai.enabled:false}") boolean enabled,
            @Value("${app.ai.base-url}") String url,
            @Value("${app.ai.model}") String model,
            @Value("${app.ai.api-key:}") String key,
            @Value("${app.ai.vision-base-url}") String visionUrl,
            @Value("${app.ai.vision-model:}") String visionModel,
            @Value("${app.ai.vision-api-key:}") String visionKey,
            @Value("${app.ai.embedding-base-url}") String embeddingUrl,
            @Value("${app.ai.embedding-model:}") String embeddingModel,
            @Value("${app.ai.embedding-api-key:}") String embeddingKey,
            @Value("${app.ai.timeout-ms:15000}") long timeoutMs,
            @Value("${app.ai.daily-limit:300}") int dailyLimit,
            @Value("${app.ai.disable-thinking:false}") boolean disableThinking) {
        this.db = db;
        this.tx = tx;
        this.enabled = enabled;
        this.disableThinking = disableThinking;
        this.text = new Endpoint(url, model, key);
        this.vision = new Endpoint(visionUrl, visionModel, visionKey);
        this.embedding = new Endpoint(embeddingUrl, embeddingModel, embeddingKey);
        this.dailyLimit = Math.max(0, dailyLimit);
        this.timeout = Duration.ofMillis(Math.max(100, Math.min(timeoutMs, 120000)));
        this.http =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
    }

    public Map<String, Object> capabilities() {
        return Map.of(
                "text",
                capability(text),
                "vision",
                capability(vision),
                "embedding",
                capability(embedding),
                "maxImages",
                3);
    }

    private Map<String, Object> capability(Endpoint endpoint) {
        return Map.of("configured", enabled && endpoint.configured(), "model", endpoint.model());
    }

    public boolean embeddingConfigured() {
        return enabled && embedding.configured();
    }

    public String embeddingModel() {
        return embedding.model();
    }

    public boolean configured(boolean images) {
        return enabled && (images ? vision : text).configured();
    }

    public Outcome generate(
            String purpose,
            String system,
            String user,
            List<String> imageData,
            boolean structured) {
        Endpoint endpoint = imageData.isEmpty() ? text : vision;
        String mode = imageData.isEmpty() ? "MODEL" : "VISION_MODEL";
        if (!enabled || !endpoint.configured())
            return unavailable(endpoint, "未配置" + (imageData.isEmpty() ? "文本" : "视觉") + "模型");
        if (!concurrent.tryAcquire()) return unavailable(endpoint, "模型繁忙，请稍后重试");
        long started = System.nanoTime();
        try {
            if (!reserve()) return unavailable(endpoint, "今日模型调用额度已用完");
            Object content = user;
            if (!imageData.isEmpty()) {
                List<Map<String, Object>> parts = new ArrayList<>();
                parts.add(Map.of("type", "text", "text", user));
                imageData.forEach(
                        image ->
                                parts.add(
                                        Map.of(
                                                "type",
                                                "image_url",
                                                "image_url",
                                                Map.of("url", image))));
                content = parts;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", endpoint.model());
            body.put("temperature", 0.1);
            body.put("max_tokens", 1400);
            body.put(
                    "messages",
                    List.of(
                            Map.of("role", "system", "content", system),
                            Map.of("role", "user", "content", content)));
            if (structured) body.put("response_format", Map.of("type", "json_object"));
            if (disableThinking) body.put("enable_thinking", false);
            var response = post(endpoint, "/chat/completions", body);
            // Some compatible providers do not implement response_format. Retry without it, still
            // validate locally.
            if (response.statusCode() == 400 && structured && reserve()) {
                body.remove("response_format");
                response = post(endpoint, "/chat/completions", body);
            }
            long elapsed = (System.nanoTime() - started) / 1_000_000;
            if (response.statusCode() != 200)
                return record(
                        purpose,
                        new Outcome(
                                false,
                                "",
                                "RULES",
                                "模型返回 HTTP " + response.statusCode(),
                                endpoint.model(),
                                elapsed,
                                0,
                                0));
            if (response.body().length() > 200000)
                return record(
                        purpose,
                        new Outcome(false, "", "RULES", "模型响应过长", endpoint.model(), elapsed, 0, 0));
            var root = json.readTree(response.body());
            String answer =
                    root.path("choices").path(0).path("message").path("content").asText("").trim();
            int input = root.path("usage").path("prompt_tokens").asInt(0),
                    output = root.path("usage").path("completion_tokens").asInt(0);
            if (answer.isBlank() || answer.length() > 16000)
                return record(
                        purpose,
                        new Outcome(
                                false,
                                "",
                                "RULES",
                                "模型没有返回有效内容",
                                endpoint.model(),
                                elapsed,
                                input,
                                output));
            if (structured) {
                answer = stripFence(answer);
                if (!json.readTree(answer).isObject())
                    return record(
                            purpose,
                            new Outcome(
                                    false,
                                    "",
                                    "RULES",
                                    "模型结构不符合要求",
                                    endpoint.model(),
                                    elapsed,
                                    input,
                                    output));
            }
            return record(
                    purpose,
                    new Outcome(true, answer, mode, "", endpoint.model(), elapsed, input, output));
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return record(
                    purpose,
                    new Outcome(
                            false,
                            "",
                            "RULES",
                            "模型调用中断",
                            endpoint.model(),
                            (System.nanoTime() - started) / 1_000_000,
                            0,
                            0));
        } catch (Exception error) {
            return record(
                    purpose,
                    new Outcome(
                            false,
                            "",
                            "RULES",
                            error instanceof HttpTimeoutException ? "模型调用超时" : "模型调用或格式校验失败",
                            endpoint.model(),
                            (System.nanoTime() - started) / 1_000_000,
                            0,
                            0));
        } finally {
            concurrent.release();
        }
    }

    public Optional<List<Double>> embed(String value) {
        if (!embeddingConfigured() || !concurrent.tryAcquire()) return Optional.empty();
        long started = System.nanoTime();
        try {
            if (!reserve()) return Optional.empty();
            var response =
                    post(
                            embedding,
                            "/embeddings",
                            Map.of("model", embedding.model(), "input", value));
            if (response.statusCode() != 200 || response.body().length() > 1000000) {
                record(
                        "EMBEDDING",
                        new Outcome(
                                false,
                                "",
                                "RULES",
                                "向量接口返回无效响应",
                                embedding.model(),
                                (System.nanoTime() - started) / 1_000_000,
                                0,
                                0));
                return Optional.empty();
            }
            var root = json.readTree(response.body());
            var array = root.path("data").path(0).path("embedding");
            List<Double> vector = new ArrayList<>();
            for (var node : array) {
                double number = node.asDouble(Double.NaN);
                if (!Double.isFinite(number)) return Optional.empty();
                vector.add(number);
            }
            if (vector.isEmpty() || vector.size() > 8192) return Optional.empty();
            record(
                    "EMBEDDING",
                    new Outcome(
                            true,
                            "",
                            "EMBEDDING",
                            "",
                            embedding.model(),
                            (System.nanoTime() - started) / 1_000_000,
                            root.path("usage").path("total_tokens").asInt(0),
                            0));
            return Optional.of(vector);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception error) {
            record(
                    "EMBEDDING",
                    new Outcome(
                            false,
                            "",
                            "RULES",
                            "向量调用失败",
                            embedding.model(),
                            (System.nanoTime() - started) / 1_000_000,
                            0,
                            0));
            return Optional.empty();
        } finally {
            concurrent.release();
        }
    }

    private boolean reserve() {
        return Boolean.TRUE.equals(
                tx.execute(
                        status -> {
                            db.update(
                                    "INSERT IGNORE INTO ai_daily_usage(day,calls)"
                                            + " VALUES(CURRENT_DATE,0)");
                            var row =
                                    db.one(
                                            "SELECT calls FROM ai_daily_usage WHERE"
                                                    + " day=CURRENT_DATE FOR UPDATE");
                            if (((Number) row.get("calls")).intValue() >= dailyLimit) return false;
                            db.update(
                                    "UPDATE ai_daily_usage SET calls=calls+1 WHERE"
                                            + " day=CURRENT_DATE");
                            return true;
                        }));
    }

    private HttpResponse<String> post(Endpoint endpoint, String path, Object body)
            throws Exception {
        var uri = URI.create(endpoint.url().replaceAll("/+$", "") + path);
        if (!List.of("http", "https").contains(uri.getScheme()))
            throw new IllegalArgumentException("Unsupported protocol");
        return http.send(
                HttpRequest.newBuilder(uri)
                        .timeout(timeout)
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + endpoint.key())
                        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private Outcome record(String purpose, Outcome result) {
        db.insert(
                "INSERT INTO"
                    + " ai_runs(purpose,model,mode,reason,latency_ms,input_tokens,output_tokens)"
                    + " VALUES(#{p.purpose},#{p.model},#{p.mode},#{p.reason},#{p.ms},#{p.input},#{p.output})",
                "purpose",
                purpose,
                "model",
                result.model(),
                "mode",
                result.success() ? result.mode() : "FAILED",
                "reason",
                result.reason(),
                "ms",
                result.latencyMs(),
                "input",
                result.inputTokens(),
                "output",
                result.outputTokens());
        return result;
    }

    private Outcome unavailable(Endpoint endpoint, String reason) {
        return new Outcome(false, "", "RULES", reason, endpoint.model(), 0, 0, 0);
    }

    public static String stripFence(String value) {
        String text = value.trim();
        if (text.startsWith("```")) {
            int newline = text.indexOf('\n');
            int end = text.lastIndexOf("```");
            if (newline > 0 && end > newline) text = text.substring(newline + 1, end).trim();
        }
        return text;
    }
}
