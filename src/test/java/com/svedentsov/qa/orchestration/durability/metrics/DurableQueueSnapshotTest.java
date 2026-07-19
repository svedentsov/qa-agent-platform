package com.svedentsov.qa.orchestration.durability.metrics;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DurableQueueSnapshotTest {

    @Test
    void missingStatesAreNormalizedToImmutableZeros() {
        DurableQueueSnapshot snapshot = new DurableQueueSnapshot(
                DurableQueueName.TASKBOARD,
                Map.of(DurableQueueState.READY,
                        new DurableQueueSnapshot.StateSnapshot(2, Duration.ofSeconds(3))),
                1);

        assertThat(snapshot.states()).hasSize(DurableQueueState.values().length);
        assertThat(snapshot.state(DurableQueueState.READY).depth()).isEqualTo(2);
        assertThat(snapshot.state(DurableQueueState.ISOLATED))
                .isEqualTo(DurableQueueSnapshot.StateSnapshot.empty());
        assertThatThrownBy(() -> snapshot.states().put(
                DurableQueueState.CLAIMED,
                DurableQueueSnapshot.StateSnapshot.empty()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void negativeOrInconsistentAggregatesAreRejected() {
        assertThatThrownBy(() -> new DurableQueueSnapshot(
                DurableQueueName.TASKBOARD, Map.of(), -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DurableQueueSnapshot.StateSnapshot(
                -1, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DurableQueueSnapshot.StateSnapshot(
                0, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DurableQueueSnapshot.StateSnapshot(
                1, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
