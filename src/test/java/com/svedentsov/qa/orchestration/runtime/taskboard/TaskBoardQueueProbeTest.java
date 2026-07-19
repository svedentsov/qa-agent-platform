package com.svedentsov.qa.orchestration.runtime.taskboard;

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

class TaskBoardQueueProbeTest {

    private final TaskBoardQueueProbeRowMapper mapper = new TaskBoardQueueProbeRowMapper();

    @Test
    void mapsAllTaskBoardStatesAndReconciliationFindingsWithoutIdentifiers() {
        Instant observedAt = Instant.parse("2026-07-11T12:00:00Z");
        Row row = mock(Row.class);
        state(row, "ready", 2, observedAt.minusSeconds(40));
        state(row, "claimed", 3, observedAt.minusSeconds(30));
        state(row, "completed", 4, observedAt.minusSeconds(20));
        state(row, "isolated", 1, observedAt.minusSeconds(10));
        state(row, "operator_action", 2, observedAt.minusSeconds(5));
        count(row, "expired_leases", 2);
        count(row, "orphan_leases", 2);
        count(row, "coordinate_mismatches", 1);

        DurableQueueInspection inspection = mapper.map(row, observedAt);

        assertThat(inspection.snapshot().queue()).isEqualTo(DurableQueueName.TASKBOARD);
        assertThat(inspection.snapshot().state(DurableQueueState.READY).depth()).isEqualTo(2);
        assertThat(inspection.snapshot().state(DurableQueueState.READY).oldestAge())
                .isEqualTo(Duration.ofSeconds(40));
        assertThat(inspection.snapshot().state(DurableQueueState.CLAIMED).depth()).isEqualTo(3);
        assertThat(inspection.snapshot().state(DurableQueueState.COMPLETED).depth()).isEqualTo(4);
        assertThat(inspection.snapshot().state(DurableQueueState.ISOLATED).depth()).isEqualTo(1);
        assertThat(inspection.snapshot().state(DurableQueueState.RETRY_WAIT).depth()).isZero();
        assertThat(inspection.snapshot().state(DurableQueueState.OPERATOR_ACTION).depth()).isEqualTo(2);
        assertThat(inspection.snapshot().expiredLeases()).isEqualTo(2);
        assertThat(inspection.reconciliationResults()).containsExactlyInAnyOrder(
                DurableQueueReconciliationResult.EXPIRED_LEASE,
                DurableQueueReconciliationResult.ORPHAN_LEASE,
                DurableQueueReconciliationResult.COORDINATE_MISMATCH,
                DurableQueueReconciliationResult.MANUAL_REQUIRED);
    }

    @Test
    void emptyStatesHaveExactlyZeroAgeAndNoFindings() {
        Instant observedAt = Instant.parse("2026-07-11T12:00:00Z");
        Row row = emptyRow();

        DurableQueueInspection inspection = mapper.map(row, observedAt);

        for (DurableQueueState state : DurableQueueState.values()) {
            assertThat(inspection.snapshot().state(state).depth()).as(state.name()).isZero();
            assertThat(inspection.snapshot().state(state).oldestAge()).as(state.name()).isZero();
        }
        assertThat(inspection.reconciliationResults())
                .containsExactly(DurableQueueReconciliationResult.CONSISTENT);
    }

    @Test
    void futureDatabaseTimestampIsClampedToZeroAndMissingTimestampFailsClosed() {
        Instant observedAt = Instant.parse("2026-07-11T12:00:00Z");
        Row future = emptyRow();
        state(future, "ready", 1, observedAt.plusSeconds(5));

        assertThat(mapper.map(future, observedAt)
                .snapshot().state(DurableQueueState.READY).oldestAge()).isZero();

        Row missing = emptyRow();
        count(missing, "ready_depth", 1);
        assertThatThrownBy(() -> mapper.map(missing, observedAt))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("timestamp");
    }

    @Test
    void probeUsesOneAggregateStatementAndFixedQueueName() {
        TaskBoardQueueProbe probe = new TaskBoardQueueProbe(mock(DatabaseClient.class));

        assertThat(probe.queue()).isEqualTo(DurableQueueName.TASKBOARD);
        assertThat(TaskBoardQueueProbe.QUERY)
                .contains("task.status = 'QUEUED'")
                .contains("task.status IN ('CLAIMED', 'RUNNING')")
                .contains("task.status = 'WAITING_APPROVAL'")
                .contains("task.claim_version <> lease.fencing_token")
                .contains("lease.expires_at <= :observedAt")
                .doesNotContain("input_payload")
                .doesNotContain("result_payload")
                .doesNotContain(";");
    }

    private Row emptyRow() {
        Row row = mock(Row.class);
        for (String prefix : new String[]{
                "ready", "claimed", "completed", "isolated", "operator_action"}) {
            count(row, prefix + "_depth", 0);
        }
        count(row, "expired_leases", 0);
        count(row, "orphan_leases", 0);
        count(row, "coordinate_mismatches", 0);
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
