package com.svedentsov.qa.projects.api;

import java.util.List;

public record ProjectPageResponse(
        List<ProjectSummaryResponse> items,
        int page,
        int limit,
        long totalItems,
        int totalPages,
        boolean hasNext,
        boolean hasPrevious,
        boolean canCreate
) {
    public ProjectPageResponse {
        items = List.copyOf(items == null ? List.of() : items);
    }
}
