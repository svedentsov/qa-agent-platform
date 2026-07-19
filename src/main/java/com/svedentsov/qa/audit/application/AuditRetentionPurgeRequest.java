package com.svedentsov.qa.audit.application;

import java.util.UUID;

public record AuditRetentionPurgeRequest(
        UUID manifestId,
        String expectedDigest,
        int expectedCount,
        String operatorId,
        String confirmation
) {
    public static final String REQUIRED_CONFIRMATION = "PURGE_APPROVED_MANIFEST";
}
