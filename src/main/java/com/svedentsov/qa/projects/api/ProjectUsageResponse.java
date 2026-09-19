package com.svedentsov.qa.projects.api;

import java.util.List;
import java.util.UUID;

public record ProjectUsageResponse(
        UUID projectId,
        List<ProjectUsageItem> usage,
        List<ProjectDeletionBlocker> deletionBlockers,
        boolean deletable
) {
    public ProjectUsageResponse {
        usage = List.copyOf(usage == null ? List.of() : usage);
        deletionBlockers = List.copyOf(
                deletionBlockers == null ? List.of() : deletionBlockers);
    }
}
