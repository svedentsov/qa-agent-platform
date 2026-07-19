package com.svedentsov.qa.orchestration.runtime.admission;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RuntimeAdmissionReconciliationSchedulerTest {

    @Test
    void boundsConfiguredBatchSize() {
        RuntimeAdmissionService admission = mock(RuntimeAdmissionService.class);
        OrchestrationBackgroundProcessSupervisor supervisor = mock(
                OrchestrationBackgroundProcessSupervisor.class);

        assertThatThrownBy(() -> new RuntimeAdmissionReconciliationScheduler(admission, supervisor, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RuntimeAdmissionReconciliationScheduler(
                admission,
                supervisor,
                RuntimeAdmissionReconciliationScheduler.MAX_RECONCILIATION_BATCH_SIZE + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void synchronousSupervisorFailureDoesNotLeaveSchedulerStuckRunning() {
        RuntimeAdmissionService admission = mock(RuntimeAdmissionService.class);
        OrchestrationBackgroundProcessSupervisor supervisor = mock(
                OrchestrationBackgroundProcessSupervisor.class);
        when(admission.reconcileExpired(10)).thenReturn(Mono.just(
                new RuntimeAdmissionService.ReconciliationReport(0, 0)));
        doThrow(new IllegalStateException("launch failed"))
                .when(supervisor).launch(anyString(), any(Mono.class));
        RuntimeAdmissionReconciliationScheduler scheduler = new RuntimeAdmissionReconciliationScheduler(
                admission,
                supervisor,
                10);

        assertThatThrownBy(scheduler::reconcileExpired).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(scheduler::reconcileExpired).isInstanceOf(IllegalStateException.class);

        verify(supervisor, times(2)).launch(anyString(), any(Mono.class));
    }
}
