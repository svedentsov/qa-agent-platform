package com.svedentsov.qa.orchestration.runtime.learning;

import java.time.Instant;
import java.util.UUID;

/**
 * Хранит компактный набор данных Agent Learning Promotion Result, передаваемый внутри контура обучения agent runtime.
 */
public record AgentLearningPromotionResult(
        UUID candidateId,
        AgentLearningCandidateStatus status,
        String promotedRef,
        String rollbackRef,
        UUID auditEventId,
        Instant createdAt
) {
}

