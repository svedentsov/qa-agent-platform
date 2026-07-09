package com.svedentsov.qa.orchestration.runtime.learning;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Low-cardinality metrics for the learning evaluation harness.
 */
@Component
public class AgentLearningMetrics {

    private final MeterRegistry meterRegistry;

    public static AgentLearningMetrics noop() {
        return new AgentLearningMetrics(null);
    }

    AgentLearningMetrics() {
        this(null);
    }

    @Autowired
    public AgentLearningMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    void candidateCreated(AgentLearningCandidateType type, AgentLearningCandidateStatus status) {
        counter("agent_learning_candidates_total", "type", name(type), "status", name(status)).increment();
    }

    void evaluationRun(AgentLearningEvaluationStatus status, AgentLearningGateVerdict verdict, AgentLearningCandidateType type) {
        counter(
                "agent_learning_evaluation_runs_total",
                "status", name(status),
                "verdict", name(verdict),
                "type", name(type)
        ).increment();
    }

    void gateVerdict(AgentLearningGateVerdict verdict, AgentLearningCandidateType type, String reason) {
        counter(
                "agent_learning_gate_verdict_total",
                "verdict", name(verdict),
                "type", name(type),
                "reason", safeReason(reason)
        ).increment();
    }

    void promotion(AgentLearningCandidateType type, AgentLearningPromotionMode mode) {
        counter("agent_learning_promotions_total", "type", name(type), "mode", name(mode)).increment();
    }

    void rollback(AgentLearningCandidateType type, String reason) {
        counter("agent_learning_rollbacks_total", "type", name(type), "reason", safeReason(reason)).increment();
    }

    private Counter counter(String name, String... tags) {
        if (meterRegistry == null) {
            return Counter.builder(name).tags(tags).register(new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        }
        return Counter.builder(name).tags(tags).register(meterRegistry);
    }

    private String name(Enum<?> value) {
        return value == null ? "UNKNOWN" : value.name();
    }

    private String safeReason(String value) {
        if (value == null || value.isBlank()) {
            return "none";
        }
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_:-]+", "_");
        return normalized.length() > 64 ? normalized.substring(0, 64) : normalized;
    }
}

