package com.svedentsov.qa.audit.infrastructure;

public record AuditOutboxHealthSnapshot(
        long claimable,
        long processing,
        long quarantined,
        long oldestClaimableAgeSeconds
) {
}
