package com.svedentsov.qa.orchestration.runtime.delegation;

import java.util.List;
import java.util.Objects;

public record ParallelDelegationHandles(
        DelegationHandle group,
        List<DelegationHandle> children
) {
    public ParallelDelegationHandles {
        group = Objects.requireNonNull(group, "group");
        children = List.copyOf(Objects.requireNonNull(children, "children"));
    }
}
