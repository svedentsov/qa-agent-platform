package com.svedentsov.qa.orchestration.durability.monitoring;

import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueReconciliationResult;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueSnapshot;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DurableQueueInspectionTest {

    @Test
    void emptyFindingsMeanConsistentAndResultSetIsImmutable() {
        DurableQueueInspection inspection = new DurableQueueInspection(
                new DurableQueueSnapshot(DurableQueueName.TASKBOARD, Map.of(), 0),
                Set.of());

        assertThat(inspection.reconciliationResults())
                .containsExactly(DurableQueueReconciliationResult.CONSISTENT);
        assertThatThrownBy(() -> inspection.reconciliationResults().add(
                DurableQueueReconciliationResult.EXPIRED_LEASE))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void consistentCannotHideAConcreteFinding() {
        assertThatThrownBy(() -> new DurableQueueInspection(
                new DurableQueueSnapshot(DurableQueueName.TASKBOARD, Map.of(), 0),
                Set.of(
                        DurableQueueReconciliationResult.CONSISTENT,
                        DurableQueueReconciliationResult.EXPIRED_LEASE)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
