package com.svedentsov.qa.shared.security;

import java.util.List;

/** Explicit non-browser identity for trusted scheduled/background work. */
public record ServiceIdentity(String subjectId, String name, List<String> authorities) {

    public ServiceIdentity {
        if (subjectId == null || subjectId.isBlank() || !subjectId.startsWith("service:")) {
            throw new IllegalArgumentException("Service subjectId must start with service:");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Service name is required");
        }
        subjectId = subjectId.trim();
        name = name.trim();
        authorities = List.copyOf(authorities == null ? List.of() : authorities);
    }

    public static ServiceIdentity named(String name, List<String> authorities) {
        String normalized = name == null ? "" : name.trim().toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9._-]", "-");
        return new ServiceIdentity("service:" + normalized, name, authorities);
    }
}
