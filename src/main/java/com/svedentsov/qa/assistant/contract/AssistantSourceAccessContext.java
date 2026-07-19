package com.svedentsov.qa.assistant.contract;

import java.util.List;

/** Explicit caller scope for source reads across the reactive/Flow boundary. */
public record AssistantSourceAccessContext(
        String username,
        String userId,
        List<String> projectIds,
        List<String> tenantIds
) {
    public AssistantSourceAccessContext {
        username = required(username, "username");
        userId = required(userId, "userId");
        projectIds = List.copyOf(projectIds == null ? List.of() : projectIds);
        tenantIds = List.copyOf(tenantIds == null ? List.of() : tenantIds);
    }

    private static String required(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value.trim();
    }
}
