package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.TestCaseSource;

import java.time.Instant;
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
        Instant extractedAt,
        String createdBy,
        Instant createdAt
) {
}