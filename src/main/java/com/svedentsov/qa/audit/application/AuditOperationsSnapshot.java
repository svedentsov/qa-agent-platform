package com.svedentsov.qa.audit.application;

public record AuditOperationsSnapshot(
        long retentionBacklog,
        long integrityMismatches,
        long missingRetentionCompletionEvents,
        long quarantinedOutbox,
        long claimableOutbox,
        long oldestClaimableAgeSeconds
) {
    public boolean hardFailure() {
        return integrityMismatches > 0
                || missingRetentionCompletionEvents > 0
                || quarantinedOutbox > 0;
    }
}
