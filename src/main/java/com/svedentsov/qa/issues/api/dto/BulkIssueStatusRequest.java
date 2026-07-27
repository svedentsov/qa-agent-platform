package com.svedentsov.qa.issues.api.dto;

import com.svedentsov.qa.issues.domain.model.IssueStatus;

import java.util.List;
import java.util.UUID;

public record BulkIssueStatusRequest(
        List<UUID> ids,
        IssueStatus status
) {
}
