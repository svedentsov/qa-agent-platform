package com.svedentsov.qa.agent.orchestration.security;

import java.util.List;

/** A normalized, server-issued workflow authorization grant. */
public record WorkflowAclGrant(
        List<String> permissions,
        List<String> readScopes,
        List<String> writeScopes,
        List<String> provenance
) {

    public WorkflowAclGrant {
        permissions = List.copyOf(permissions == null ? List.of() : permissions);
        readScopes = List.copyOf(readScopes == null ? List.of() : readScopes);
        writeScopes = List.copyOf(writeScopes == null ? List.of() : writeScopes);
        provenance = List.copyOf(provenance == null ? List.of() : provenance);
    }

    public static WorkflowAclGrant empty() {
        return new WorkflowAclGrant(List.of(), List.of(), List.of(), List.of());
    }
}
