package com.svedentsov.qa.audit.export;

import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryFilter;

import java.time.Instant;
import java.util.UUID;

public record AuditExportJob(
        UUID jobId,
        String requesterId,
        AuditAuthorizedScope authorizedScope,
        String scopeHash,
        AuditQueryFilter filter,
        String filterHash,
        Instant snapshotAt,
        AuditExportFormat format,
        String timezone,
        AuditExportStatus status,
        int rowCount,
        long byteCount,
        String artifactRef,
        String artifactDigest,
        String downloadTokenHash,
        int downloadCount,
        String failureCode,
        Instant createdAt,
        Instant startedAt,
        Instant completedAt,
        Instant expiresAt
) {
}
