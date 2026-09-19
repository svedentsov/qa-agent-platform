package com.svedentsov.qa.projects.application;

import com.svedentsov.qa.projects.api.ProjectDeletionBlocker;
import com.svedentsov.qa.projects.api.ProjectUsageItem;

import java.util.List;

/** Aggregated usage result. A failed provider is deliberately non-deletable. */
public record ProjectUsageSnapshot(
        List<ProjectUsageItem> usage,
        List<ProjectDeletionBlocker> deletionBlockers,
        boolean deletable
) {
    public ProjectUsageSnapshot {
        usage = List.copyOf(usage == null ? List.of() : usage);
        deletionBlockers = List.copyOf(
                deletionBlockers == null ? List.of() : deletionBlockers);
    }

    public static ProjectUsageSnapshot empty() {
        return new ProjectUsageSnapshot(List.of(), List.of(), true);
    }
}
