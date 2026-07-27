package com.svedentsov.qa.issues.api.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record IssueActivityDto(
        UUID id,
        UUID issueId,
        Integer version,
        String fieldName,
        String oldValue,
        String newValue,
        String changeType,
        UUID changedBy,
        OffsetDateTime changedAt
) {
}
