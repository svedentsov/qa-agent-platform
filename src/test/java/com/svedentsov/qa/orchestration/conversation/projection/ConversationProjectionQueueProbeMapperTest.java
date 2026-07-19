package com.svedentsov.qa.orchestration.conversation.projection;

import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueReconciliationResult;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueSnapshot;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueState;
import com.svedentsov.qa.orchestration.durability.monitoring.DurableQueueInspection;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ConversationProjectionQueueProbeMapperTest {

    private static final Instant OBSERVED_AT = Instant.parse("2026-07-11T12:00:00Z");

    @Test
    void mapsAggregateStatesAndAllConversationFindings() {
        ConversationProjectionQueueProbeMapper.Aggregate aggregate = aggregate(
                2, OBSERVED_AT.minus(Duration.ofMinutes(4)),
                3, OBSERVED_AT.minus(Duration.ofMinutes(2)),
                4, OBSERVED_AT.minus(Duration.ofMinutes(1)),
                5, OBSERVED_AT.minus(Duration.ofHours(1)),
                6, OBSERVED_AT.minus(Duration.ofHours(2)),
                7, 8
        );

        DurableQueueInspection inspection = ConversationProjectionQueueProbeMapper.map(
                aggregate, OBSERVED_AT);

        assertThat(inspection.snapshot().queue()).isEqualTo(DurableQueueName.CONVERSATION_PROJECTION);
        assertThat(inspection.snapshot().state(DurableQueueState.READY).depth()).isEqualTo(2);
        assertThat(inspection.snapshot().state(DurableQueueState.READY).oldestAge())
                .isEqualTo(Duration.ofMinutes(4));
        assertThat(inspection.snapshot().state(DurableQueueState.RETRY_WAIT).depth()).isEqualTo(3);
        assertThat(inspection.snapshot().state(DurableQueueState.CLAIMED).depth()).isEqualTo(4);
        assertThat(inspection.snapshot().state(DurableQueueState.COMPLETED).depth()).isEqualTo(5);
        assertThat(inspection.snapshot().state(DurableQueueState.ISOLATED).depth()).isEqualTo(6);
        assertThat(inspection.snapshot().state(DurableQueueState.OPERATOR_ACTION))
                .isEqualTo(DurableQueueSnapshot.StateSnapshot.empty());
        assertThat(inspection.snapshot().expiredLeases()).isEqualTo(7);
        assertThat(inspection.reconciliationResults()).containsExactlyInAnyOrder(
                DurableQueueReconciliationResult.EXPIRED_LEASE,
                DurableQueueReconciliationResult.STALE_READY,
                DurableQueueReconciliationResult.MISSING_RECEIPT
        );
    }

    @Test
    void normalizesEmptyAggregateToZeroAgesAndConsistentFinding() {
        DurableQueueInspection inspection = ConversationProjectionQueueProbeMapper.map(
                aggregate(0, OBSERVED_AT.minusSeconds(10), 0, null, 0, null,
                        0, null, 0, null, 0, 0),
                OBSERVED_AT
        );

        assertThat(inspection.snapshot().states().values())
                .allMatch(state -> state.depth() == 0 && state.oldestAge().isZero());
        assertThat(inspection.reconciliationResults())
                .containsExactly(DurableQueueReconciliationResult.CONSISTENT);
    }

    @Test
    void clampsFutureTimestampAndDoesNotMarkExactlyThreeMinutesAsStale() {
        DurableQueueInspection future = ConversationProjectionQueueProbeMapper.map(
                aggregate(1, OBSERVED_AT.plusSeconds(1), 0, null, 0, null,
                        0, null, 0, null, 0, 0),
                OBSERVED_AT
        );
        DurableQueueInspection threshold = ConversationProjectionQueueProbeMapper.map(
                aggregate(1, OBSERVED_AT.minus(Duration.ofMinutes(3)), 0, null, 0, null,
                        0, null, 0, null, 0, 0),
                OBSERVED_AT
        );

        assertThat(future.snapshot().state(DurableQueueState.READY).oldestAge()).isZero();
        assertThat(future.reconciliationResults())
                .containsExactly(DurableQueueReconciliationResult.CONSISTENT);
        assertThat(threshold.reconciliationResults())
                .containsExactly(DurableQueueReconciliationResult.CONSISTENT);
    }

    private static ConversationProjectionQueueProbeMapper.Aggregate aggregate(
            long readyDepth,
            Instant readyOldestAt,
            long retryWaitDepth,
            Instant retryWaitOldestAt,
            long claimedDepth,
            Instant claimedOldestAt,
            long completedDepth,
            Instant completedOldestAt,
            long isolatedDepth,
            Instant isolatedOldestAt,
            long expiredLeases,
            long missingReceipts
    ) {
        return new ConversationProjectionQueueProbeMapper.Aggregate(
                readyDepth, readyOldestAt,
                retryWaitDepth, retryWaitOldestAt,
                claimedDepth, claimedOldestAt,
                completedDepth, completedOldestAt,
                isolatedDepth, isolatedOldestAt,
                expiredLeases, missingReceipts
        );
    }
}
