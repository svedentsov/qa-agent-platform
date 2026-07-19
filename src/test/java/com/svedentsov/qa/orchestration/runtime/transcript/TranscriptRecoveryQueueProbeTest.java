package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueReconciliationResult;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueState;
import com.svedentsov.qa.orchestration.durability.monitoring.DurableQueueInspection;
import io.r2dbc.spi.Row;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TranscriptRecoveryQueueProbeTest {

    private final TranscriptRecoveryQueueProbeRowMapper mapper =
            new TranscriptRecoveryQueueProbeRowMapper();

    @Test
    void mapsRecoveryStatesAndOnlyRequestedFindings() {
        Instant observedAt = Instant.parse("2026-07-11T12:00:00Z");
        Row row = mock(Row.class);
        state(row, "ready", 2, observedAt.minusSeconds(600));
        state(row, "claimed", 1, observedAt.minusSeconds(120));
        state(row, "completed", 8, observedAt.minusSeconds(1_000));
        state(row, "operator_action", 2, observedAt.minusSeconds(50));
        count(row, "expired_leases", 3);
        count(row, "sequence_mismatches", 1);

        DurableQueueInspection inspection = mapper.map(row, observedAt);

        assertThat(inspection.snapshot().queue())
                .isEqualTo(DurableQueueName.TRANSCRIPT_RECOVERY);
        assertThat(inspection.snapshot().state(DurableQueueState.READY).depth()).isEqualTo(2);
        assertThat(inspection.snapshot().state(DurableQueueState.READY).oldestAge())
                .isEqualTo(Duration.ofSeconds(600));
        assertThat(inspection.snapshot().state(DurableQueueState.CLAIMED).depth()).isEqualTo(1);
        assertThat(inspection.snapshot().state(DurableQueueState.COMPLETED).depth()).isEqualTo(8);
        assertThat(inspection.snapshot().state(DurableQueueState.OPERATOR_ACTION).depth()).isEqualTo(2);
        assertThat(inspection.snapshot().state(DurableQueueState.RETRY_WAIT).depth()).isZero();
        assertThat(inspection.snapshot().state(DurableQueueState.ISOLATED).depth()).isZero();
        assertThat(inspection.snapshot().expiredLeases()).isEqualTo(3);
        assertThat(inspection.reconciliationResults()).containsExactlyInAnyOrder(
                DurableQueueReconciliationResult.EXPIRED_LEASE,
                DurableQueueReconciliationResult.SEQUENCE_MISMATCH,
                DurableQueueReconciliationResult.MANUAL_REQUIRED);
    }

    @Test
    void emptyRecoveryQueueHasZeroAgesAndConsistentFinding() {
        Instant observedAt = Instant.parse("2026-07-11T12:00:00Z");
        DurableQueueInspection inspection = mapper.map(emptyRow(), observedAt);

        for (DurableQueueState state : DurableQueueState.values()) {
            assertThat(inspection.snapshot().state(state).depth()).as(state.name()).isZero();
            assertThat(inspection.snapshot().state(state).oldestAge()).as(state.name()).isZero();
        }
        assertThat(inspection.reconciliationResults())
                .containsExactly(DurableQueueReconciliationResult.CONSISTENT);
    }

    @Test
    void oldestAgeNeverBecomesNegativeAndNonEmptyStateRequiresTimestamp() {
        Instant observedAt = Instant.parse("2026-07-11T12:00:00Z");
        Row future = emptyRow();
        state(future, "operator_action", 1, observedAt.plusNanos(1));
        assertThat(mapper.map(future, observedAt)
                .snapshot().state(DurableQueueState.OPERATOR_ACTION).oldestAge()).isZero();

        Row missing = emptyRow();
        count(missing, "claimed_depth", 1);
        assertThatThrownBy(() -> mapper.map(missing, observedAt))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("timestamp");
    }

    @Test
    void queryEncodesTheExactRecoveryClassificationInOneStatement() {
        TranscriptRecoveryQueueProbe probe =
                new TranscriptRecoveryQueueProbe(mock(DatabaseClient.class));

        assertThat(probe.queue()).isEqualTo(DurableQueueName.TRANSCRIPT_RECOVERY);
        assertThat(TranscriptRecoveryQueueProbe.STALE_AFTER).isEqualTo(Duration.ofSeconds(300));
        assertThat(TranscriptRecoveryQueueProbe.QUERY)
                .contains("run.status IN ('RUNNING', 'RESUME_PENDING')")
                .contains("run.updated_at <= :staleBefore")
                .contains("run.status = 'RESUME_PENDING'")
                .contains("run.lease_expires_at > :observedAt")
                .contains("run.status = 'RECOVERY_ACTION_REQUIRED'")
                .contains("max(event.sequence)")
                .contains("run.next_sequence <> coalesce(event_checkpoint.max_sequence, 0)")
                .doesNotContain("seed_payload")
                .doesNotContain("final_answer")
                .doesNotContain(";");
    }

    private Row emptyRow() {
        Row row = mock(Row.class);
        for (String prefix : new String[]{"ready", "claimed", "completed", "operator_action"}) {
            count(row, prefix + "_depth", 0);
        }
        count(row, "expired_leases", 0);
        count(row, "sequence_mismatches", 0);
        return row;
    }

    private void state(Row row, String prefix, long depth, Instant oldestAt) {
        count(row, prefix + "_depth", depth);
        when(row.get(prefix + "_oldest_at", OffsetDateTime.class))
                .thenReturn(oldestAt.atOffset(ZoneOffset.UTC));
    }

    private void count(Row row, String column, long value) {
        when(row.get(column, Long.class)).thenReturn(value);
    }
}
