package com.svedentsov.qa.orchestration.runtime.delegation;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record ParallelDelegationAdmission(
        DelegationAdmission group,
        List<DelegationAdmission> children
) {
    public ParallelDelegationAdmission {
        group = Objects.requireNonNull(group, "group");
        children = List.copyOf(Objects.requireNonNull(children, "children"));
        if (group.command().kind() != DelegationKind.PARALLEL_GROUP) {
            throw new IllegalArgumentException("group admission must be PARALLEL_GROUP");
        }
        int expected = group.command().topology().expectedChildCount();
        if (children.size() != expected) {
            throw new IllegalArgumentException("parallel child count must match group expectation");
        }
        Set<Integer> indexes = new HashSet<>();
        Set<String> keys = new HashSet<>();
        for (DelegationAdmission child : children) {
            DelegationCommand command = child.command();
            if (command.kind() != DelegationKind.PARALLEL_CHILD) {
                throw new IllegalArgumentException("every child admission must be PARALLEL_CHILD");
            }
            if (!command.parent().equals(group.command().parent())) {
                throw new IllegalArgumentException("parallel group and children must share parent coordinates");
            }
            if (!group.requestedHandleId().equals(command.topology().groupHandleId())) {
                throw new IllegalArgumentException("child group coordinate must reference requested group handle");
            }
            if (!indexes.add(command.topology().parallelIndex())) {
                throw new IllegalArgumentException("parallel child index must be unique");
            }
            if (!keys.add(command.delegationKey())) {
                throw new IllegalArgumentException("parallel child delegation key must be unique");
            }
        }
        for (int index = 0; index < expected; index++) {
            if (!indexes.contains(index)) {
                throw new IllegalArgumentException("parallel child indexes must be contiguous from zero");
            }
        }
    }
}
