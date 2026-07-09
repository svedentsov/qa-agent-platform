package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.ScheduleDefaults;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * In-memory защита плановых запусков агентского runtime от дубликатов.
 */
final class ScheduledAgentRuntimeLeaseRegistry {

    private static final Duration CLAIM_TTL_GRACE = Duration.ofSeconds(30);
    private static final long DEFAULT_CATCHUP_GRACE_MS = 0L;
    private static final int DEFAULT_OUTPUT_RETENTION_DAYS = 7;
    private static final ConcurrentMap<Long, ScheduledRunLease> RUNNING_LOCKS = new ConcurrentHashMap<>();

    boolean claim(Long jobId, UUID runId, Instant now, Duration claimTtl) {
        if (jobId == null) {
            return true;
        }
        Instant effectiveNow = now == null ? Instant.now() : now;
        RUNNING_LOCKS.computeIfPresent(jobId, (ignored, lease) -> lease.expiresAt().isAfter(effectiveNow) ? lease : null);
        Duration ttl = claimTtl == null || claimTtl.isNegative() || claimTtl.isZero()
                ? Duration.ofMinutes(5)
                : claimTtl;
        ScheduledRunLease lease = new ScheduledRunLease(runId, effectiveNow, effectiveNow, effectiveNow.plus(ttl));
        return RUNNING_LOCKS.putIfAbsent(jobId, lease) == null;
    }

    void release(Long jobId, UUID runId) {
        if (jobId != null && runId != null) {
            RUNNING_LOCKS.computeIfPresent(jobId, (ignored, lease) -> runId.equals(lease.runId()) ? null : lease);
        }
    }

    Map<String, Object> reliabilityMetadata(ScheduledJob job, UUID runId) {
        ScheduledRunLease lease = job == null || job.getId() == null ? null : RUNNING_LOCKS.get(job.getId());
        Duration ttl = claimTtl(job);
        return new ScheduledAgentRuntimeReliabilityMetadata(
                ttl.toMillis(),
                true,
                lease == null ? null : lease.heartbeatAt(),
                lease == null ? null : lease.expiresAt(),
                lease == null ? null : lease.runId(),
                DEFAULT_CATCHUP_GRACE_MS,
                "skip_late_duplicate_tick",
                ScheduledAgentRuntimeOutputRetention.redacted(DEFAULT_OUTPUT_RETENTION_DAYS),
                runId
        ).toMap();
    }

    Duration claimTtl(ScheduledJob job) {
        return timeout(job).plus(CLAIM_TTL_GRACE);
    }

    Duration timeout(ScheduledJob job) {
        long timeoutMs = job == null || job.getTimeoutMs() == null
                ? ScheduleDefaults.DEFAULT_TIMEOUT_MS
                : job.getTimeoutMs();
        return Duration.ofMillis(timeoutMs);
    }

    /**
     * Хранит компактный набор данных Scheduled Run Lease, передаваемый внутри контура планировщика agent runtime.
     */
    private record ScheduledRunLease(UUID runId, Instant claimedAt, Instant heartbeatAt, Instant expiresAt) {
    }
}
