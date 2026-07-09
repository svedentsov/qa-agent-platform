package com.svedentsov.qa.orchestration.runtime.learning;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Хранит компактный набор данных Agent Learning Diagnostics Snapshot, передаваемый внутри контура обучения agent runtime.
 */
public record AgentLearningDiagnosticsSnapshot(
        boolean enabled,
        boolean candidatesEnabled,
        boolean evaluationRequiredForPromotion,
        boolean canaryEnabled,
        boolean autoPromotionEnabled,
        String rolloutStage,
        int maxEvaluationTrajectories,
        int minimumEvidenceTrajectories,
        double minimumScoreDelta,
        Map<String, Long> candidatesByStatus,
        Map<String, Long> candidatesByType,
        Map<String, Long> gateVerdicts,
        Map<String, Long> eventsByType,
        List<String> killSwitches,
        List<Alert> alerts,
        Instant generatedAt
) {
    /**
     * Хранит компактный набор данных Alert, передаваемый внутри контура обучения agent runtime.
     */
    public record Alert(
            String code,
            String severity,
            String message
    ) {
    }
}
