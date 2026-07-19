package com.svedentsov.qa.orchestration.runtime.delegation;

import java.util.Objects;

public record DelegationCommandSnapshot(
        DelegationHandle handle,
        String commandJson,
        int commandSchemaVersion,
        DelegationContextEnvelope context
) {
    public DelegationCommandSnapshot {
        handle = Objects.requireNonNull(handle, "handle");
        commandJson = DelegationValidation.jsonObject(commandJson, "commandJson");
        if (commandSchemaVersion < 1) {
            throw new IllegalArgumentException("commandSchemaVersion must be positive");
        }
        if ((handle.kind() == DelegationKind.PARALLEL_GROUP) != (context == null)) {
            throw new IllegalArgumentException("context presence must match delegation kind");
        }
    }
}
