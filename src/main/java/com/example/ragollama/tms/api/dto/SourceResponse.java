package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseSource;

import java.time.OffsetDateTime;
import java.util.UUID;

public record SourceResponse(
        UUID id,
        UUID projectId,
        TestCaseSource.SourceType sourceType,
        String confluenceUrl,
        String confluencePageId,
        String title,
        String contentPreview,
        String contentHash,
        OffsetDateTime extractedAt,
        String createdBy,
        OffsetDateTime createdAt
) {
}