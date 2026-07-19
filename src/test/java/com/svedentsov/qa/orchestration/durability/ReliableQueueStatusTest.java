package com.svedentsov.qa.orchestration.durability;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ReliableQueueStatusTest {

    @Test
    void statusSemanticsAreExhaustive() {
        assertThat(ReliableQueueStatus.values()).containsExactly(
                ReliableQueueStatus.PENDING,
                ReliableQueueStatus.CLAIMED,
                ReliableQueueStatus.RETRY_WAIT,
                ReliableQueueStatus.COMPLETED,
                ReliableQueueStatus.DEAD_LETTER);

        for (ReliableQueueStatus status : ReliableQueueStatus.values()) {
            assertThat(status.terminal())
                    .as("terminal %s", status)
                    .isEqualTo(status == ReliableQueueStatus.COMPLETED
                            || status == ReliableQueueStatus.DEAD_LETTER);
            assertThat(status.leaseOwned())
                    .as("lease %s", status)
                    .isEqualTo(status == ReliableQueueStatus.CLAIMED);
        }
    }

    @Test
    void transitionMatrixIsExhaustive() {
        Map<ReliableQueueStatus, Set<ReliableQueueStatus>> allowed = Map.of(
                ReliableQueueStatus.PENDING,
                Set.of(ReliableQueueStatus.CLAIMED, ReliableQueueStatus.DEAD_LETTER),
                ReliableQueueStatus.CLAIMED,
                Set.of(
                        ReliableQueueStatus.RETRY_WAIT,
                        ReliableQueueStatus.COMPLETED,
                        ReliableQueueStatus.DEAD_LETTER),
                ReliableQueueStatus.RETRY_WAIT,
                Set.of(ReliableQueueStatus.CLAIMED, ReliableQueueStatus.DEAD_LETTER),
                ReliableQueueStatus.COMPLETED,
                Set.of(),
                ReliableQueueStatus.DEAD_LETTER,
                Set.of());

        for (ReliableQueueStatus current : ReliableQueueStatus.values()) {
            for (ReliableQueueStatus target : ReliableQueueStatus.values()) {
                assertThat(current.allowsTransitionTo(target))
                        .as("%s -> %s", current, target)
                        .isEqualTo(allowed.get(current).contains(target));
            }
        }
    }

    @Test
    void onlyPendingAndRetryWaitBecomeClaimableAtTheInclusiveAvailabilityBoundary() {
        Instant availableAt = Instant.parse("2026-07-11T12:00:00Z");
        for (ReliableQueueStatus status : ReliableQueueStatus.values()) {
            assertThat(status.claimableAt(availableAt, availableAt.minusNanos(1))).isFalse();
            assertThat(status.claimableAt(availableAt, availableAt))
                    .isEqualTo(status == ReliableQueueStatus.PENDING
                            || status == ReliableQueueStatus.RETRY_WAIT);
            assertThat(status.claimableAt(availableAt, availableAt.plusSeconds(1)))
                    .isEqualTo(status == ReliableQueueStatus.PENDING
                            || status == ReliableQueueStatus.RETRY_WAIT);
        }
    }
}
