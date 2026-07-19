package com.svedentsov.qa.audit.domain;

public record AuditTarget(
        String type,
        String id,
        String displaySnapshot
) {

    public static AuditTarget none() {
        return new AuditTarget(null, null, null);
    }
}
