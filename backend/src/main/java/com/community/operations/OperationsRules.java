package com.community.operations;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/** Versioned operator settings. Every alert/dispatch stores the values that caused its decision. */
@Component
public class OperationsRules {
    public final int repeatWindowDays, repeatThreshold, overdueGraceMinutes, missedGraceDays;

    public OperationsRules(
            @Value("${app.operations.repeat-window-days:30}") int window,
            @Value("${app.operations.repeat-threshold:3}") int threshold,
            @Value("${app.operations.overdue-grace-minutes:0}") int overdue,
            @Value("${app.operations.missed-grace-days:0}") int missed) {
        if (window < 1
                || window > 365
                || threshold < 2
                || threshold > 1000
                || overdue < 0
                || overdue > 10080
                || missed < 0
                || missed > 365) throw new IllegalArgumentException("运维规则参数超出允许范围");
        repeatWindowDays = window;
        repeatThreshold = threshold;
        overdueGraceMinutes = overdue;
        missedGraceDays = missed;
    }

    public Map<String, Object> values() {
        return Map.of(
                "repeatWindowDays",
                repeatWindowDays,
                "repeatThreshold",
                repeatThreshold,
                "overdueGraceMinutes",
                overdueGraceMinutes,
                "missedGraceDays",
                missedGraceDays);
    }
}
