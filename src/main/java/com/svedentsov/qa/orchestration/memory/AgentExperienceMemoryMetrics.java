package com.svedentsov.qa.orchestration.memory;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Описывает вложенный компонент Agent Experience Memory Metrics, используемый в контуре памяти опыта агентов.
 */
@Component
public class AgentExperienceMemoryMetrics {

    private final MeterRegistry meterRegistry;

    AgentExperienceMemoryMetrics() {
        this(null);
    }

    @Autowired
    public AgentExperienceMemoryMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    void recordCreated(ExperienceType type, ExperienceStatus status) {
        counter("agent_experience_records_total", "type", name(type), "status", name(status)).increment();
    }

    void retrieval(int count) {
        counter("agent_experience_retrieval_total", "result", count > 0 ? "hit" : "miss").increment();
    }

    void safetyBlocked(String reason) {
        counter("agent_experience_safety_blocked_total", "reason", reason == null || reason.isBlank() ? "unknown" : "safety_policy").increment();
    }

    void feedback(ExperienceFeedbackRating rating) {
        counter("agent_experience_feedback_total", "rating", name(rating)).increment();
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
}
