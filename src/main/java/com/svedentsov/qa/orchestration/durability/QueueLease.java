package com.svedentsov.qa.orchestration.durability;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Immutable lease snapshot with a random claim token and monotonic fencing generation. */
public record QueueLease(
        UUID workItemId,
        String workerId,
        Fence fence,
        Instant claimedAt,
        Instant heartbeatAt,
        Instant expiresAt
) {

    public QueueLease {
        workItemId = Objects.requireNonNull(workItemId, "workItemId");
        workerId = requireText(workerId, "workerId");
        fence = Objects.requireNonNull(fence, "fence");
        claimedAt = Objects.requireNonNull(claimedAt, "claimedAt");
        heartbeatAt = Objects.requireNonNull(heartbeatAt, "heartbeatAt");
        expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        if (heartbeatAt.isBefore(claimedAt)) {
            throw new IllegalArgumentException("heartbeatAt must not precede claimedAt");
        }
        if (!expiresAt.isAfter(heartbeatAt)) {
            throw new IllegalArgumentException("expiresAt must be strictly after heartbeatAt");
        }
    }

    /** Expiry is exclusive: a lease is inactive when {@code now == expiresAt}. */
    public boolean activeAt(Instant now) {
        return expiresAt.isAfter(Objects.requireNonNull(now, "now"));
    }

    public boolean expiredAt(Instant now) {
        return !activeAt(now);
    }

    /** Exact worker, token, generation and non-expired lease are all mandatory. */
    public boolean authorizes(
            UUID requestedWorkItemId,
            String requestedWorkerId,
            Fence presentedFence,
            Instant now
    ) {
        return Objects.equals(workItemId, requestedWorkItemId)
                && Objects.equals(workerId, requestedWorkerId)
                && Objects.equals(fence, presentedFence)
                && activeAt(now);
    }

    /** Returns a renewed snapshot without changing the claim token or fencing generation. */
    public QueueLease heartbeat(
            String requestedWorkerId,
            Fence presentedFence,
            Instant now,
            Instant renewedExpiresAt
    ) {
        Instant observedAt = Objects.requireNonNull(now, "now");
        Instant renewedUntil = Objects.requireNonNull(renewedExpiresAt, "renewedExpiresAt");
        if (!authorizes(workItemId, requestedWorkerId, presentedFence, observedAt)) {
            throw new IllegalStateException("heartbeat rejected by the current lease fence");
        }
        if (observedAt.isBefore(heartbeatAt)) {
            throw new IllegalArgumentException("heartbeat time must be monotonic");
        }
        if (!renewedUntil.isAfter(observedAt)) {
            throw new IllegalArgumentException("renewedExpiresAt must be strictly after heartbeat time");
        }
        return new QueueLease(
                workItemId,
                workerId,
                fence,
                claimedAt,
                observedAt,
                renewedUntil);
    }

    public record Fence(UUID claimToken, long generation) {

        public Fence {
            claimToken = Objects.requireNonNull(claimToken, "claimToken");
            if (generation < 1) {
                throw new IllegalArgumentException("generation must be at least one");
            }
        }

        public static Fence next(UUID claimToken, long previousGeneration) {
            if (previousGeneration < 0) {
                throw new IllegalArgumentException("previousGeneration must not be negative");
            }
            if (previousGeneration == Long.MAX_VALUE) {
                throw new IllegalArgumentException("fencing generation is exhausted");
            }
            return new Fence(claimToken, previousGeneration + 1);
        }

        public boolean newerThan(Fence other) {
            return other == null || generation > other.generation;
        }
    }

    private static String requireText(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
