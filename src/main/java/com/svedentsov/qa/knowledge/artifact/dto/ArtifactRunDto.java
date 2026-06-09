package com.svedentsov.qa.knowledge.artifact.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ArtifactRunDto(
        UUID id,
        UUID templateId,
        String artifactType,
        String idempotencyKey,
        Object sourceRefs,
        Object decompositionRunIds,
        Object selectedFragmentIds,
        Object skillSnapshot,
        Object validatorSnapshot,
        Map<String, Object> contractSnapshot,
        Map<String, Object> requestOptions,
        String status,
        String qualityStatus,
        Double qualityScore,
        Long tokenInput,
        Long tokenOutput,
        BigDecimal costEstimate,
        String errorMessage,
        OffsetDateTime startedAt,
        OffsetDateTime completedAt,
        String requestedBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
