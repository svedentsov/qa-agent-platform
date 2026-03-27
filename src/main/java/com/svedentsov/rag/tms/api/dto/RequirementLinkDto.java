package com.svedentsov.rag.tms.api.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * DTO для представления связи требования с тест-кейсом.
 */
public record RequirementLinkDto(
        UUID id,
        UUID requirementId,
        String requirementTitle,
        UUID testCaseId,
        String testCaseTitle,
        String linkType,
        Float confidence,
        String linkedBy,
        String reason,
        String evidence,
        Boolean isActive,
        String createdBy,
        OffsetDateTime createdAt
) {
}