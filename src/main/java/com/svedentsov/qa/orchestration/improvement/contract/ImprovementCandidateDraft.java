package com.svedentsov.qa.orchestration.improvement.contract;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Neutral, immutable request to create a non-active improvement candidate. */
public record ImprovementCandidateDraft(
        String candidateType,
        ImprovementScope scope,
        UUID sourceTrajectoryId,
        UUID sourceExecutionId,
        String sourceAgent,
        String targetRef,
        String runtimeModeId,
        String summary,
        String rationale,
        Map<String, Object> patch,
        Map<String, Object> risk,
        UUID evidencePackageId,
        String evidencePackageHash,
        List<UUID> evidenceItemIds
) {
    public ImprovementCandidateDraft {
        candidateType = required(candidateType, "candidateType");
        scope = scope == null ? new ImprovementScope(null, null, null, null) : scope;
        if (sourceTrajectoryId == null) {
            throw new IllegalArgumentException("sourceTrajectoryId обязателен");
        }
        targetRef = required(targetRef, "targetRef");
        summary = required(summary, "summary");
        patch = ImprovementContractValues.immutableMap(patch);
        risk = ImprovementContractValues.immutableMap(risk);
        evidenceItemIds = List.copyOf(evidenceItemIds == null ? List.of() : evidenceItemIds);
        if (evidencePackageId == null
                || evidencePackageHash == null
                || !evidencePackageHash.matches("[0-9a-f]{64}")
                || evidenceItemIds.isEmpty()
                || evidenceItemIds.stream().anyMatch(java.util.Objects::isNull)
                || evidenceItemIds.stream().distinct().count() != evidenceItemIds.size()) {
            throw new IllegalArgumentException("Кандидат должен быть связан с проверенным пакетом доказательств");
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " обязателен");
        }
        return value.trim();
    }
}
