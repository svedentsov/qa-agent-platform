package com.svedentsov.qa.orchestration.runtime.source;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Internal logical-source state. ACL fields here, rather than binding snapshots, are authoritative. */
record AgentSourceRecord(
        UUID sourceId,
        String ownerId,
        String tenantId,
        UUID projectId,
        UUID spaceId,
        SourceAccessScope accessScope,
        String displayName,
        String normalizedName,
        List<String> aliases,
        List<String> readerIds,
        UUID currentVersionId,
        Instant createdAt,
        Instant updatedAt,
        Instant deletedAt
) {

    AgentSourceRecord {
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        ownerId = requireNonBlank(ownerId, "ownerId");
        tenantId = trimToNull(tenantId);
        accessScope = Objects.requireNonNull(accessScope, "accessScope");
        displayName = requireNonBlank(displayName, "displayName");
        normalizedName = requireNonBlank(normalizedName, "normalizedName");
        aliases = List.copyOf(aliases == null ? List.of() : aliases.stream()
                .map(alias -> requireNonBlank(alias, "alias"))
                .distinct()
                .toList());
        readerIds = List.copyOf(readerIds == null ? List.of() : readerIds.stream()
                .map(readerId -> requireNonBlank(readerId, "readerId"))
                .distinct()
                .toList());
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
        updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");

        if (updatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException("updatedAt must not be before createdAt");
        }
        if (deletedAt != null && deletedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException("deletedAt must not be before createdAt");
        }
        switch (accessScope) {
            case TENANT -> requireNonBlank(tenantId, "tenantId");
            case PROJECT -> Objects.requireNonNull(projectId, "projectId");
            case SPACE -> Objects.requireNonNull(spaceId, "spaceId");
            case OWNER -> {
                // Owner scope has no additional reference.
            }
        }
    }

    private static String requireNonBlank(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
