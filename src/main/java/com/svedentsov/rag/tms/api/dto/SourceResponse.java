package com.svedentsov.rag.tms.api.dto;

import com.svedentsov.rag.tms.domain.testcase.entity.TestCaseSource;

import java.time.OffsetDateTime;
import java.util.UUID;

public record SourceResponse(
        UUID id,
        UUID projectId,
        TestCaseSource.SourceType sourceType,
        String title,
        String contentPreview,
        String contentHash,
        OffsetDateTime extractedAt,
        String createdBy,
        OffsetDateTime createdAt
) {
}