package com.svedentsov.rag.tms.api.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * DTO для представления требования.
 */
public record RequirementDto(
        UUID id,
        UUID projectId,
        String title,
        String description,
        String type,
        String priority,
        String sourceType,
        UUID sourceId,
        String sourceReference,
        Float confidence,
        String status,
        String metadata,
        String createdBy,
        OffsetDateTime createdAt,
        String updatedBy,
        OffsetDateTime updatedAt,
        String approvedBy,
        OffsetDateTime approvedAt
) {
}