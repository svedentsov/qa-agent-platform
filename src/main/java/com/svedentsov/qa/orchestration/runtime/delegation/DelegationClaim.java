package com.svedentsov.qa.orchestration.runtime.delegation;

import com.svedentsov.qa.orchestration.durability.QueueLease;

import java.util.Objects;
import java.util.UUID;

public record DelegationClaim(
        UUID handleId,
        String delegationKey,
        DelegationKind kind,
        DelegationParentCoordinates parent,
        DelegationTopology topology,
        String target,
        String commandJson,
        int commandSchemaVersion,
        String commandFingerprint,
        DelegationContextEnvelope context,
        QueueLease lease,
        DelegationCancellation cancellation,
        int attemptCount,
        int maxAttempts
) {
    public DelegationClaim {
        handleId = Objects.requireNonNull(handleId, "handleId");
        delegationKey = DelegationValidation.text(delegationKey, "delegationKey", 240);
        kind = Objects.requireNonNull(kind, "kind");
        parent = Objects.requireNonNull(parent, "parent");
        topology = Objects.requireNonNull(topology, "topology");
        target = DelegationValidation.text(target, "target", 160);
        commandJson = DelegationValidation.jsonObject(commandJson, "commandJson");
        if (commandSchemaVersion < 1) {
            throw new IllegalArgumentException("commandSchemaVersion must be positive");
        }
        commandFingerprint = DelegationValidation.fingerprint(commandFingerprint, "commandFingerprint");
        context = Objects.requireNonNull(context, "context");
        lease = Objects.requireNonNull(lease, "lease");
        if (!handleId.equals(lease.workItemId())) {
            throw new IllegalArgumentException("lease workItemId must match handleId");
        }
        if (attemptCount < 1 || maxAttempts < 1 || attemptCount > maxAttempts) {
            throw new IllegalArgumentException("attemptCount must be between one and maxAttempts");
        }
    }
}
