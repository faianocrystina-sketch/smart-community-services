package com.community.repair;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Explicit, deterministic dispatch ordering. Counts are never presented as calibrated scores. */
@Component
public class DispatchPolicy {
    public enum Strategy {
        LEAST_OPEN,
        LEAST_PROCESSING_THEN_OPEN
    }

    public record Candidate(long id, long openCount, long processingCount) {
        public Candidate {
            if (id < 1 || openCount < 0 || processingCount < 0 || processingCount > openCount) {
                throw new IllegalArgumentException("Invalid dispatch workload");
            }
        }
    }

    private final String version;
    private final Strategy strategy;

    public DispatchPolicy(
            @Value("${app.dispatch.policy-version:dispatch-2.2}") String version,
            @Value("${app.dispatch.strategy:LEAST_OPEN}") String strategy) {
        if (version == null || !version.matches("[A-Za-z0-9._-]{1,40}")) {
            throw new IllegalArgumentException("app.dispatch.policy-version must be 1-40 letters, digits, dots, underscores or hyphens");
        }
        this.version = version;
        try {
            this.strategy = Strategy.valueOf(strategy.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException error) {
            throw new IllegalArgumentException("app.dispatch.strategy must be LEAST_OPEN or LEAST_PROCESSING_THEN_OPEN", error);
        }
    }

    public Candidate choose(List<Candidate> candidates) {
        Comparator<Candidate> order = Comparator.comparingLong(Candidate::openCount);
        if (strategy == Strategy.LEAST_PROCESSING_THEN_OPEN) {
            order = Comparator.comparingLong(Candidate::processingCount).thenComparing(order);
        }
        return candidates.stream().min(order.thenComparingLong(Candidate::id))
                .orElseThrow(() -> new IllegalArgumentException("At least one eligible candidate is required"));
    }

    public String header() {
        return "调度规则 " + version + " [" + strategy + "]";
    }

    public String ordering() {
        return strategy == Strategy.LEAST_OPEN
                ? "未完成数优先，同负载按人员ID"
                : "处理中数优先，再比较未完成数，同负载按人员ID";
    }
}
