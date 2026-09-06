package com.community.knowledge;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;

/** Optional derived index. Every hit is re-authorized against the authoritative MySQL version. */
@Component
public class VectorIndex {
    private final String url;
    private final HttpClient http =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(3))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
    private final JsonMapper json = JsonMapper.builder().build();

    public VectorIndex(@Value("${app.ai.qdrant-url:}") String url) {
        this.url = url.replaceAll("/+$", "");
    }

    public boolean configured() {
        return !url.isBlank();
    }

    private String collection(String model) throws Exception {
        return "community_"
                + HexFormat.of()
                        .formatHex(
                                MessageDigest.getInstance("SHA-256")
                                        .digest(model.getBytes(StandardCharsets.UTF_8)))
                        .substring(0, 16);
    }

    public boolean upsert(
            long point, long knowledge, int version, String model, List<Double> vector) {
        if (!configured()) return false;
        try {
            String path = "/collections/" + collection(model);
            var exists = call("GET", path, null);
            if (exists.statusCode() == 404) {
                var created =
                        call(
                                "PUT",
                                path,
                                Map.of(
                                        "vectors",
                                        Map.of("size", vector.size(), "distance", "Cosine")));
                if (created.statusCode() != 200 && created.statusCode() != 409) return false;
            } else if (exists.statusCode() != 200) return false;
            var result =
                    call(
                            "PUT",
                            path + "/points?wait=true",
                            Map.of(
                                    "points",
                                    List.of(
                                            Map.of(
                                                    "id",
                                                    point,
                                                    "vector",
                                                    vector,
                                                    "payload",
                                                    Map.of(
                                                            "knowledgeId",
                                                            knowledge,
                                                            "version",
                                                            version)))));
            return result.statusCode() == 200;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception error) {
            return false;
        }
    }

    public List<Map<String, Object>> search(String model, List<Double> vector) {
        if (!configured()) return List.of();
        try {
            var response =
                    call(
                            "POST",
                            "/collections/" + collection(model) + "/points/query",
                            Map.of("query", vector, "limit", 30, "with_payload", true));
            if (response.statusCode() != 200 || response.body().length() > 200000) return List.of();
            List<Map<String, Object>> hits = new ArrayList<>();
            for (var point : json.readTree(response.body()).path("result").path("points")) {
                hits.add(
                        Map.of(
                                "chunkId",
                                point.path("id").asLong(),
                                "knowledgeId",
                                point.path("payload").path("knowledgeId").asLong(),
                                "version",
                                point.path("payload").path("version").asInt(),
                                "score",
                                point.path("score").asDouble()));
            }
            return hits;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (Exception error) {
            return List.of();
        }
    }

    private HttpResponse<String> call(String method, String path, Object body) throws Exception {
        var builder =
                HttpRequest.newBuilder(URI.create(url + path))
                        .timeout(Duration.ofSeconds(5))
                        .header("Content-Type", "application/json");
        builder.method(
                method,
                body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
