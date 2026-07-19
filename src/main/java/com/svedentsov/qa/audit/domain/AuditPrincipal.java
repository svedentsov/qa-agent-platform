package com.svedentsov.qa.audit.domain;

public record AuditPrincipal(
        AuditActorType type,
        String id,
        String displaySnapshot
) {
}
