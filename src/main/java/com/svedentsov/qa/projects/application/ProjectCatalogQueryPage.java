package com.svedentsov.qa.projects.application;

import java.util.List;

/** Bounded SQL result for one catalog page and its exact filtered total. */
public record ProjectCatalogQueryPage(
        List<ProjectCatalogQueryRow> items,
        long totalItems
) {
    public ProjectCatalogQueryPage {
        items = List.copyOf(items == null ? List.of() : items);
        if (totalItems < 0) {
            throw new IllegalArgumentException("totalItems must not be negative");
        }
    }
}
