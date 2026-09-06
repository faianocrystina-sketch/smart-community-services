package com.community.repair;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DispatchPolicyTest {
    @Test
    void defaultRanksOpenOrdersThenIdRegardlessOfInputOrder() {
        var policy = new DispatchPolicy("course-test-1", "LEAST_OPEN");
        var chosen = policy.choose(List.of(
                new DispatchPolicy.Candidate(9, 1, 0),
                new DispatchPolicy.Candidate(2, 3, 0),
                new DispatchPolicy.Candidate(4, 1, 1)));
        assertThat(chosen.id()).isEqualTo(4);
        assertThat(policy.header()).contains("course-test-1", "LEAST_OPEN");
    }

    @Test
    void alternateStrategyUsesProcessingThenOpenThenId() {
        var policy = new DispatchPolicy("course-test-2", "LEAST_PROCESSING_THEN_OPEN");
        var chosen = policy.choose(List.of(
                new DispatchPolicy.Candidate(1, 1, 1),
                new DispatchPolicy.Candidate(3, 4, 0),
                new DispatchPolicy.Candidate(8, 3, 0),
                new DispatchPolicy.Candidate(5, 3, 0)));
        assertThat(chosen.id()).isEqualTo(5);
        assertThat(policy.ordering()).contains("处理中数优先", "人员ID");
    }

    @Test
    void invalidConfigurationFailsInsteadOfSilentlyChangingPolicy() {
        assertThatThrownBy(() -> new DispatchPolicy("", "LEAST_OPEN")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DispatchPolicy("course-test", "UNVERIFIED_SCORE")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DispatchPolicy("course-test", "LEAST_OPEN").choose(List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
