package com.svedentsov.qa.orchestration.runtime.admission;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

interface CapacityPermitStore {

    Mono<AcquireResult> acquire(AcquireCommand command);

    Mono<CapacityPermit> renew(RuntimeLeaseFence fence, Instant now, Instant expiresAt);

    Mono<CapacityPermit> requestCancel(RuntimeLeaseFence fence, Instant now, String reason);

    Mono<Boolean> release(RuntimeLeaseFence fence, Instant now);

    /** Atomically fences the exact elapsed permit so a late heartbeat cannot revive it. */
    Mono<Boolean> expireIfElapsed(RuntimeLeaseFence fence, Instant now);

    Mono<Long> reconcileExpired(Instant now, int limit);

    Mono<CapacityPermit> findActive(UUID workId);

    record AcquireCommand(
            UUID workId,
            RuntimeWorkClass workClass,
            String ownerId,
            UUID claimToken,
            RuntimeCapacityScope scope,
            int globalLimit,
            int scopedLimit,
            Instant now,
            Instant expiresAt
    ) {
        public AcquireCommand {
            workId = Objects.requireNonNull(workId, "workId");
            workClass = Objects.requireNonNull(workClass, "workClass");
            ownerId = requireText(ownerId, "ownerId");
            claimToken = Objects.requireNonNull(claimToken, "claimToken");
            if (workClass == RuntimeWorkClass.SYSTEM && scope != null) {
                throw new IllegalArgumentException("SYSTEM capacity is global-only");
            }
            if (workClass != RuntimeWorkClass.SYSTEM && scope == null) {
                throw new IllegalArgumentException("non-system capacity requires tenant or principal scope");
            }
            if (globalLimit < 1 || scopedLimit < 1) {
                throw new IllegalArgumentException("capacity limits must be positive");
            }
            now = Objects.requireNonNull(now, "now");
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(now)) {
                throw new IllegalArgumentException("expiresAt must be after now");
            }
        }

        private static String requireText(String value, String name) {
            String normalized = Objects.requireNonNull(value, name).trim();
            if (normalized.isEmpty() || normalized.length() > 255) {
                throw new IllegalArgumentException(name + " must contain 1..255 characters");
            }
            return normalized;
        }
    }

    sealed interface AcquireResult permits AcquireResult.Granted, AcquireResult.Rejected {
        record Granted(CapacityPermit permit) implements AcquireResult {
            public Granted {
                permit = Objects.requireNonNull(permit, "permit");
            }
        }

        record Rejected(RuntimeAdmissionRejectionReason reason) implements AcquireResult {
            public Rejected {
                reason = Objects.requireNonNull(reason, "reason");
            }
        }
    }
}
