package com.svedentsov.qa.orchestration.runtime.source;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Internal durable binding to an exact version. Scope fields are an audit snapshot only and must
 * never be used as the authorization authority during resolution.
 */
record AgentSourceBindingRecord(
        UUID bindingId,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID sourceId,
        UUID versionId,
        String ownerId,
        String tenantId,
        UUID projectId,
        UUID spaceId,
        SourceAccessScope accessScope,
        SourceBindingType bindingType,
        String aliasAtBindTime,
        SourceBindingActor boundBy,
        String boundByActorId,
        boolean active,
        Instant createdAt,
        Instant lastUsedAt,
        Instant deactivatedAt
) {

    AgentSourceBindingRecord {
        bindingId = Objects.requireNonNull(bindingId, "bindingId");
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        branchId = Objects.requireNonNull(branchId, "branchId");
        turnId = Objects.requireNonNull(turnId, "turnId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        ownerId = requireNonBlank(ownerId, "ownerId");
        tenantId = trimToNull(tenantId);
        accessScope = Objects.requireNonNull(accessScope, "accessScope");
        bindingType = Objects.requireNonNull(bindingType, "bindingType");
        aliasAtBindTime = requireNonBlank(aliasAtBindTime, "aliasAtBindTime");
        boundBy = Objects.requireNonNull(boundBy, "boundBy");
        boundByActorId = trimToNull(boundByActorId);
        createdAt = Objects.requireNonNull(createdAt, "createdAt");

        if (lastUsedAt != null && lastUsedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException("lastUsedAt must not be before createdAt");
        }
        if (deactivatedAt != null && deactivatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException("deactivatedAt must not be before createdAt");
        }
        if (active == (deactivatedAt != null)) {
            throw new IllegalArgumentException("active bindings cannot have deactivatedAt and inactive bindings require it");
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

    Instant effectiveLastUsedAt() {
        return lastUsedAt == null ? createdAt : lastUsedAt;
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
