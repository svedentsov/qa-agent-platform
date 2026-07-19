package com.svedentsov.qa.orchestration.runtime.delegation;

import java.util.UUID;

public record DelegationTopology(
        UUID childExecutionId,
        UUID parentHandleId,
        UUID groupHandleId,
        Integer parallelIndex,
        Integer expectedChildCount
) {
    public DelegationTopology {
        if (parallelIndex != null && parallelIndex < 0) {
            throw new IllegalArgumentException("parallelIndex must not be negative");
        }
        if (expectedChildCount != null && expectedChildCount < 1) {
            throw new IllegalArgumentException("expectedChildCount must be positive");
        }
    }

    public static DelegationTopology child(UUID childExecutionId, UUID parentHandleId) {
        return new DelegationTopology(childExecutionId, parentHandleId, null, null, null);
    }

    public static DelegationTopology parallel(
            UUID childExecutionId,
            UUID parentHandleId,
            UUID groupHandleId,
            int parallelIndex
    ) {
        return new DelegationTopology(childExecutionId, parentHandleId, groupHandleId, parallelIndex, null);
    }

    public static DelegationTopology parallelGroup(int expectedChildCount) {
        return new DelegationTopology(null, null, null, null, expectedChildCount);
    }
}
