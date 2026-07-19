package com.svedentsov.qa.orchestration.runtime.delegation;

import java.time.Instant;
import java.util.Objects;

public record DelegationCommand(
        String delegationKey,
        String requestFingerprint,
        DelegationKind kind,
        DelegationParentCoordinates parent,
        DelegationTopology topology,
        String target,
        String commandJson,
        int commandSchemaVersion,
        String commandFingerprint,
        DelegationContextEnvelope context,
        Instant availableAt,
        int maxAttempts
) {
    public DelegationCommand {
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
        commandJson = DelegationValidation.jsonObject(commandJson, "commandJson");
        if (commandSchemaVersion < 1) {
            throw new IllegalArgumentException("commandSchemaVersion must be positive");
        }
        commandFingerprint = DelegationValidation.fingerprint(commandFingerprint, "commandFingerprint");
        if ((kind == DelegationKind.PARALLEL_GROUP) != (context == null)) {
            throw new IllegalArgumentException("signed child context is required except for PARALLEL_GROUP");
        }
        availableAt = Objects.requireNonNull(availableAt, "availableAt");
        if (maxAttempts < 1 || maxAttempts > 100) {
            throw new IllegalArgumentException("maxAttempts must be between 1 and 100");
        }
        boolean group = kind == DelegationKind.PARALLEL_GROUP;
        boolean child = kind == DelegationKind.PARALLEL_CHILD;
        boolean hasChildExecution = topology.childExecutionId() != null;
        boolean hasGroupCoordinates = topology.groupHandleId() != null && topology.parallelIndex() != null;
        if (group && (hasChildExecution
                || topology.parentHandleId() != null
                || hasGroupCoordinates
                || topology.expectedChildCount() == null)) {
            throw new IllegalArgumentException(
                    "PARALLEL_GROUP is root-only and must contain only a positive expectedChildCount");
        }
        if (child && (!hasChildExecution || !hasGroupCoordinates || topology.expectedChildCount() != null)) {
            throw new IllegalArgumentException("PARALLEL_CHILD requires child, group, and index coordinates");
        }
        if (!group && !child
                && (!hasChildExecution || hasGroupCoordinates || topology.expectedChildCount() != null)) {
            throw new IllegalArgumentException("direct/background child requires only childExecutionId");
        }
    }
}
