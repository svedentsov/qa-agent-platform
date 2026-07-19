package com.svedentsov.qa.orchestration.runtime.source;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

record SourceBindingInsert(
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
        Instant createdAt
) {

    SourceBindingInsert {
        bindingId = Objects.requireNonNull(bindingId, "bindingId");
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        branchId = Objects.requireNonNull(branchId, "branchId");
        turnId = Objects.requireNonNull(turnId, "turnId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        ownerId = requireNonBlank(ownerId, "ownerId");
        accessScope = Objects.requireNonNull(accessScope, "accessScope");
        bindingType = Objects.requireNonNull(bindingType, "bindingType");
        aliasAtBindTime = requireNonBlank(aliasAtBindTime, "aliasAtBindTime");
        boundBy = Objects.requireNonNull(boundBy, "boundBy");
        boundByActorId = boundByActorId == null || boundByActorId.isBlank() ? null : boundByActorId.trim();
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    static SourceBindingInsert from(
            TrustedSourceBindingRequest request,
            AgentSourceRecord source,
            AgentSourceVersionRecord version,
            UUID bindingId,
            Instant now
    ) {
        return new SourceBindingInsert(
                Objects.requireNonNull(bindingId, "bindingId"),
                request.sessionId(),
                request.branchId(),
                request.turnId(),
                source.sourceId(),
                version.versionId(),
                source.ownerId(),
                source.tenantId(),
                source.projectId(),
                source.spaceId(),
                source.accessScope(),
                request.bindingType(),
                request.alias() == null ? source.displayName() : request.alias(),
                request.boundBy(),
                request.boundByActorId(),
                now
        );
    }

    private static String requireNonBlank(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
