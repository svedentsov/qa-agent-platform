package com.svedentsov.qa.orchestration.runtime.delegation;

import java.util.Objects;
import java.util.UUID;

/**
 * A caller-selected handle is an admission coordinate, never part of command identity.
 * The durable store may return an older handle when the stable delegation key is replayed.
 */
public record DelegationAdmission(UUID requestedHandleId, DelegationCommand command) {

    public DelegationAdmission {
        requestedHandleId = Objects.requireNonNull(requestedHandleId, "requestedHandleId");
        command = Objects.requireNonNull(command, "command");
    }
}
