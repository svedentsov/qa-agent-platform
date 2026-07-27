package com.svedentsov.qa.issues.api.dto;

import java.util.List;
import java.util.UUID;

public record BulkIssueAssigneeRequest(
        List<UUID> ids,
        String assigneeId
) {
}
