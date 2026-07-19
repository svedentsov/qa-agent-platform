package com.svedentsov.qa.orchestration.runtime.admission;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded expiry reconciliation; overlapping scheduler ticks collapse into the active run. */
@Component
class RuntimeAdmissionReconciliationScheduler {

    static final int MAX_RECONCILIATION_BATCH_SIZE = 1_000;

    private final RuntimeAdmissionService admissionService;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final int batchSize;
    private final AtomicBoolean running = new AtomicBoolean();

    RuntimeAdmissionReconciliationScheduler(
            RuntimeAdmissionService admissionService,
            OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
            @Value("${app.agent-runtime.admission.reconciliation-batch-size:100}") int batchSize
    ) {
        this.admissionService = Objects.requireNonNull(admissionService, "admissionService");
        this.backgroundSupervisor = Objects.requireNonNull(backgroundSupervisor, "backgroundSupervisor");
        if (batchSize < 1 || batchSize > MAX_RECONCILIATION_BATCH_SIZE) {
            throw new IllegalArgumentException(
                    "reconciliation batch size must be between 1 and " + MAX_RECONCILIATION_BATCH_SIZE);
        }
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${app.agent-runtime.admission.reconciliation-interval:PT30S}")
    public void reconcileExpired() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            backgroundSupervisor.launch(
                    "runtime-admission-expiry-reconciliation",
                    reconcileOnce().doFinally(ignored -> running.set(false)).then());
        } catch (RuntimeException error) {
            running.set(false);
            throw error;
        }
    }

    public Mono<RuntimeAdmissionService.ReconciliationReport> reconcileOnce() {
        return admissionService.reconcileExpired(batchSize);
    }
}
