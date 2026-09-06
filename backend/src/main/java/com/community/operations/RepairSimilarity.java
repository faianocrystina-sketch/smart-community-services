package com.community.operations;

import com.community.assistant.ModelGateway;
import com.community.auth.Access;
import com.community.common.*;
import com.community.persistence.Db;

import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Similarity only proposes candidates; it never links incidents or writes a public vector index.
 */
@Service
public class RepairSimilarity {
    private final Db db;
    private final Access access;
    private final ModelGateway model;
    private final OperationsRules rules;

    public RepairSimilarity(Db db, Access access, ModelGateway model, OperationsRules rules) {
        this.db = db;
        this.access = access;
        this.model = model;
        this.rules = rules;
    }

    public List<Map<String, Object>> candidates(long id) {
        access.require("DISPATCH");
        return local(Input.required(db.one("SELECT * FROM repairs WHERE id=#{p.id}", "id", id)));
    }

    private List<Map<String, Object>> local(Map<String, Object> source) {
        var query = terms(source.get("title") + " " + source.get("description"));
        var result = new ArrayList<Map<String, Object>>();
        for (var candidate :
                db.list(
                        "SELECT id,title,description,status,location,asset_id,created_at FROM"
                            + " repairs WHERE id<>#{p.id} AND"
                            + " created_at>=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL #{p.days} DAY) AND"
                            + " status<>'CANCELLED' ORDER BY id DESC LIMIT 200",
                        "id",
                        source.get("id"),
                        "days",
                        rules.repeatWindowDays)) {
            boolean
                    asset =
                            source.get("assetId") != null
                                    && source.get("assetId").equals(candidate.get("assetId")),
                    location = source.get("location").equals(candidate.get("location"));
            double similarity =
                    cosine(
                            query,
                            terms(candidate.get("title") + " " + candidate.get("description")));
            if (!asset && !location && similarity < .12) continue;
            candidate.put("similarity", similarity);
            candidate.put("rankingScore", (asset ? .4 : 0) + (location ? .2 : 0) + .4 * similarity);
            candidate.put("mode", "RULES");
            candidate.put(
                    "reason",
                    (asset ? "同一设施；" : "")
                            + (location ? "相同位置；" : "")
                            + "近 "
                            + rules.repeatWindowDays
                            + " 天记录，按本地字词重合排序，需人工核对");
            result.add(candidate);
        }
        result.sort(
                Comparator.<Map<String, Object>>comparingDouble(
                                r -> ((Number) r.get("rankingScore")).doubleValue())
                        .reversed()
                        .thenComparingLong(r -> -Input.id(r, "id")));
        result.forEach(
                r -> {
                    r.remove("description");
                    r.remove("rankingScore");
                });
        return result.stream().limit(20).toList();
    }

    /**
     * Only this explicit consent endpoint may transmit descriptions; no candidate is persisted
     * externally.
     */
    public List<Map<String, Object>> semantic(long id, Map<String, Object> body) {
        access.require("DISPATCH");
        if (!Boolean.TRUE.equals(body.get("consent")))
            throw ApiException.bad("请明确同意本次发送工单说明后再使用外部语义排序");
        var source = Input.required(db.one("SELECT * FROM repairs WHERE id=#{p.id}", "id", id));
        var fallback = local(source);
        if (!model.embeddingConfigured() || fallback.isEmpty()) return fallback;
        var vector = model.embed(text(source));
        if (vector.isEmpty()) return fallback;
        var sorted = new ArrayList<Map<String, Object>>();
        // Bound external transmission and latency: the current report plus two locally selected
        // candidates.
        for (var candidate : fallback.stream().limit(2).toList()) {
            var row =
                    Input.required(
                            db.one(
                                    "SELECT title,description FROM repairs WHERE id=#{p.id}",
                                    "id",
                                    candidate.get("id")));
            var other = model.embed(text(row));
            if (other.isEmpty() || other.get().size() != vector.get().size()) return fallback;
            var result = new LinkedHashMap<>(candidate);
            result.put("mode", "EMBEDDING");
            result.put("similarity", vectorCosine(vector.get(), other.get()));
            result.put("reason", "已授权本次比较两条候选说明；按向量余弦排序，数值不是诊断准确率，仍需人工核对");
            sorted.add(result);
        }
        sorted.sort(
                Comparator.<Map<String, Object>>comparingDouble(
                                r -> ((Number) r.get("similarity")).doubleValue())
                        .reversed());
        return sorted;
    }

    private static String text(Map<String, Object> row) {
        String value = row.get("title") + "\n" + row.get("description");
        return value.substring(0, Math.min(2000, value.length()));
    }

    private static Set<String> terms(String text) {
        String value = text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        var terms = new HashSet<String>();
        for (int i = 0; i < value.length() - 1; i++) terms.add(value.substring(i, i + 2));
        return terms;
    }

    private static double cosine(Set<String> first, Set<String> second) {
        if (first.isEmpty() || second.isEmpty()) return 0;
        long common = first.stream().filter(second::contains).count();
        return common / Math.sqrt((double) first.size() * second.size());
    }

    private static double vectorCosine(List<Double> a, List<Double> b) {
        double dot = 0, aa = 0, bb = 0;
        for (int i = 0; i < a.size(); i++) {
            dot += a.get(i) * b.get(i);
            aa += a.get(i) * a.get(i);
            bb += b.get(i) * b.get(i);
        }
        return aa == 0 || bb == 0 ? 0 : Math.max(-1, Math.min(1, dot / Math.sqrt(aa * bb)));
    }
}
