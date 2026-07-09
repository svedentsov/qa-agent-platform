package com.svedentsov.qa.orchestration.skillcurator;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Метрики health/noise для Agent Skill Curator.
 */
@Component
class AgentSkillCuratorMetrics {

    private final Counter candidates;
    private final Counter proposals;
    private final Counter safetyBlocked;
    private final Counter duplicates;
    private final Counter applied;

    AgentSkillCuratorMetrics(MeterRegistry meterRegistry) {
        this.candidates = Counter.builder("agent_skill_curator_candidates_total").register(meterRegistry);
        this.proposals = Counter.builder("agent_skill_curator_proposals_total").register(meterRegistry);
        this.safetyBlocked = Counter.builder("agent_skill_curator_safety_blocked_total").register(meterRegistry);
        this.duplicates = Counter.builder("agent_skill_curator_duplicates_total").register(meterRegistry);
        this.applied = Counter.builder("agent_skill_curator_applied_total").register(meterRegistry);
    }

    void candidateCreated() {
        candidates.increment();
    }

    void proposalCreated() {
        proposals.increment();
    }

    void safetyBlocked() {
        safetyBlocked.increment();
    }

    void duplicateFound() {
        duplicates.increment();
    }

    void applied() {
        applied.increment();
    }
}
