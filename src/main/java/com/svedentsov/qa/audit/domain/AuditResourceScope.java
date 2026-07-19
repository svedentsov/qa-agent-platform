package com.svedentsov.qa.audit.domain;

import java.util.UUID;

public record AuditResourceScope(
        AuditScopeType type,
        String id,
        UUID tenantId,
        UUID projectId
) {

    public static AuditResourceScope instance() {
        return new AuditResourceScope(AuditScopeType.INSTANCE, null, null, null);
    }
}
