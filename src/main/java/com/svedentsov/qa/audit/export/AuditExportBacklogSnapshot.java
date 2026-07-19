package com.svedentsov.qa.audit.export;

public record AuditExportBacklogSnapshot(
        long pendingOrProcessing,
        long overdue,
        long oldestAgeSeconds
) {
}
