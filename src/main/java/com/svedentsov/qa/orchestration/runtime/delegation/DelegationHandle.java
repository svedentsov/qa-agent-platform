package com.svedentsov.qa.orchestration.runtime.delegation;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record DelegationHandle(
        UUID handleId,
        String delegationKey,
        String requestFingerprint,
        DelegationKind kind,
        DelegationParentCoordinates parent,
        DelegationTopology topology,
        String target,
        String commandFingerprint,
        DelegationStatus status,
        Instant availableAt,
        int attemptCount,
        int maxAttempts,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt,
        long optimisticVersion
) {
    public DelegationHandle {
        handleId = Objects.requireNonNull(handleId, "handleId");
        delegationKey = DelegationValidation.text(delegationKey, "delegationKey", 240);
        requestFingerprint = DelegationValidation.fingerprint(requestFingerprint, "requestFingerprint");
        kind = Objects.requireNonNull(kind, "kind");
        parent = Objects.requireNonNull(parent, "parent");
        topology = Objects.requireNonNull(topology, "topology");
        if (kind == DelegationKind.PARALLEL_GROUP) {
            if (target != null) {
                throw new IllegalArgumentException("PARALLEL_GROUP must not have a delegated target");
            }
        } else {
            target = DelegationValidation.text(target, "target", 160);
        }
        commandFingerprint = DelegationValidation.fingerprint(commandFingerprint, "commandFingerprint");
        status = Objects.requireNonNull(status, "status");
        availableAt = Objects.requireNonNull(availableAt, "availableAt");
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
        updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        if (attemptCount < 0 || maxAttempts < 1 || attemptCount > maxAttempts) {
            throw new IllegalArgumentException("attemptCount must be between zero and maxAttempts");
        }
        if (optimisticVersion < 0) {
            throw new IllegalArgumentException("optimisticVersion must not be negative");
        }
        if (status.terminal() != (completedAt != null)) {
            throw new IllegalArgumentException("completedAt must match terminal status");
        }
    }
}
