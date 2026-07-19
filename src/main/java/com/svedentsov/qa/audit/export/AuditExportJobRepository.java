package com.svedentsov.qa.audit.export;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface AuditExportJobRepository {

    Mono<Void> create(AuditExportJob job);

    Mono<AuditExportJob> findOwned(UUID jobId, String requesterId);

    Mono<AuditExportJob> claimNext(String leaseOwner, Instant now, Duration lease);

    Mono<Boolean> complete(UUID jobId, String leaseOwner, int rowCount, long byteCount, String artifactRef,
                           String artifactDigest, Instant completedAt);

    Mono<Boolean> fail(UUID jobId, String leaseOwner, String failureCode, Instant failedAt);

    Mono<AuditExportJob> cancel(UUID jobId, String requesterId, Instant cancelledAt);

    Mono<AuditExportJob> claimDownload(UUID jobId, String requesterId, String tokenHash, Instant downloadedAt);

    Mono<List<AuditExportJob>> expireDue(Instant now, int limit);

    Mono<List<AuditExportJob>> artifactsAwaitingCleanup(int limit);

    Mono<Boolean> markArtifactCleaned(UUID jobId, Instant cleanedAt);

    Mono<AuditExportBacklogSnapshot> backlog(Instant now);

    Mono<Long> purgeTerminalBefore(Instant cutoff, int limit);
}
