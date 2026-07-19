package com.svedentsov.qa.orchestration.durability;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QueueLeaseTest {

    @Test
    void leaseIsActiveOnlyStrictlyBeforeExpiry() {
        Instant claimedAt = Instant.parse("2026-07-11T12:00:00Z");
        Instant expiresAt = claimedAt.plusSeconds(30);
        QueueLease lease = lease(new QueueLease.Fence(UUID.randomUUID(), 1), claimedAt, expiresAt);

        assertThat(lease.activeAt(expiresAt.minusNanos(1))).isTrue();
        assertThat(lease.activeAt(expiresAt)).isFalse();
        assertThat(lease.expiredAt(expiresAt)).isTrue();
        assertThat(lease.activeAt(expiresAt.plusNanos(1))).isFalse();
    }

    @Test
    void staleTokenGenerationWorkerOrItemNeverAuthorizesAcrossManyClaims() {
        Instant now = Instant.parse("2026-07-11T12:00:00Z");
        UUID workItemId = new UUID(7, 11);
        UUID otherWorkItemId = new UUID(7, 12);
        for (long previousGeneration = 1; previousGeneration <= 1_000; previousGeneration++) {
            UUID token = new UUID(1, previousGeneration);
            QueueLease.Fence current = QueueLease.Fence.next(token, previousGeneration);
            QueueLease lease = new QueueLease(
                    workItemId,
                    "worker-a",
                    current,
                    now,
                    now,
                    now.plusSeconds(30));

            assertThat(lease.authorizes(workItemId, "worker-a", current, now)).isTrue();
            assertThat(lease.authorizes(
                    workItemId,
                    "worker-a",
                    new QueueLease.Fence(token, previousGeneration),
                    now)).isFalse();
            assertThat(lease.authorizes(
                    workItemId,
                    "worker-a",
                    new QueueLease.Fence(new UUID(2, previousGeneration), current.generation()),
                    now)).isFalse();
            assertThat(lease.authorizes(workItemId, "worker-b", current, now)).isFalse();
            assertThat(lease.authorizes(otherWorkItemId, "worker-a", current, now)).isFalse();
        }
    }

    @Test
    void heartbeatPreservesFenceAndMovesTimeMonotonically() {
        Instant claimedAt = Instant.parse("2026-07-11T12:00:00Z");
        QueueLease.Fence fence = new QueueLease.Fence(UUID.randomUUID(), 17);
        QueueLease lease = lease(fence, claimedAt, claimedAt.plusSeconds(30));
        Instant heartbeatAt = claimedAt.plusSeconds(10);

        QueueLease renewed = lease.heartbeat(
                "worker-a",
                fence,
                heartbeatAt,
                heartbeatAt.plusSeconds(60));

        assertThat(renewed.fence()).isEqualTo(fence);
        assertThat(renewed.claimedAt()).isEqualTo(claimedAt);
        assertThat(renewed.heartbeatAt()).isEqualTo(heartbeatAt);
        assertThat(renewed.expiresAt()).isEqualTo(heartbeatAt.plusSeconds(60));

        assertThatThrownBy(() -> renewed.heartbeat(
                "worker-a",
                fence,
                heartbeatAt.minusNanos(1),
                heartbeatAt.plusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("monotonic");
        assertThatThrownBy(() -> lease.heartbeat(
                "worker-a",
                new QueueLease.Fence(UUID.randomUUID(), 17),
                heartbeatAt,
                heartbeatAt.plusSeconds(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("fence");
    }

    @Test
    void fenceAndLeaseRejectInvalidShapesAndGenerationOverflow() {
        Instant now = Instant.parse("2026-07-11T12:00:00Z");
        assertThatThrownBy(() -> new QueueLease.Fence(UUID.randomUUID(), 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("generation");
        assertThatThrownBy(() -> QueueLease.Fence.next(UUID.randomUUID(), -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QueueLease.Fence.next(UUID.randomUUID(), Long.MAX_VALUE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exhausted");
        assertThatThrownBy(() -> new QueueLease(
                UUID.randomUUID(),
                "worker-a",
                new QueueLease.Fence(UUID.randomUUID(), 1),
                now,
                now,
                now))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("strictly after");
    }

    private QueueLease lease(
            QueueLease.Fence fence,
            Instant claimedAt,
            Instant expiresAt
    ) {
        return new QueueLease(
                UUID.randomUUID(),
                "worker-a",
                fence,
                claimedAt,
                claimedAt,
                expiresAt);
    }
}
