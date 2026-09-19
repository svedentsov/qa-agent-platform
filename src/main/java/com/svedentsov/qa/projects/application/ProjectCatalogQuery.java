package com.svedentsov.qa.projects.application;

import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;

import java.util.Set;
import java.util.UUID;

/** Validated read query for the bounded project catalog page. */
public record ProjectCatalogQuery(
        TestCaseProject.ProjectStatus status,
        String search,
        Sort sort,
        Direction direction,
        int page,
        int limit,
        Scope scope
) {

    public ProjectCatalogQuery {
        search = search == null ? "" : search;
        if (sort == null || direction == null || scope == null) {
            throw new IllegalArgumentException("Catalog query sort, direction and scope are required");
        }
        if (page < 0 || limit <= 0) {
            throw new IllegalArgumentException("Catalog query page and limit are invalid");
        }
    }

    public enum Sort {
        NAME,
        CREATED_AT,
        UPDATED_AT
    }

    public enum Direction {
        ASC,
        DESC
    }

    /** Scope values are derived from the trusted request identity. */
    public record Scope(
            boolean administrator,
            String userId,
            String username,
            Set<UUID> projectIds
    ) {
        public Scope {
            projectIds = Set.copyOf(projectIds == null ? Set.of() : projectIds);
        }
    }
}
