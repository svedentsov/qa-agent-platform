package com.svedentsov.qa.orchestration.runtime.admission;

import java.util.Objects;

record RuntimeCapacityScope(Type type, String key) {
    public RuntimeCapacityScope {
        type = Objects.requireNonNull(type, "type");
        String normalized = Objects.requireNonNull(key, "key").trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("capacity scope key must not be blank");
        }
        if (normalized.length() > 255) {
            throw new IllegalArgumentException("capacity scope key exceeds 255 characters");
        }
        key = normalized;
    }

    enum Type {
        TENANT,
        PRINCIPAL
    }
}
