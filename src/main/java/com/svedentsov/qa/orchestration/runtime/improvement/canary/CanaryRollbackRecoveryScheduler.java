package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Запускает ограниченное восстановление; одновременные тики одного процесса объединяются. */
@Component
@ConditionalOnProperty(name = "app.agent-learning.canary-enabled", havingValue = "true")
final class CanaryRollbackRecoveryScheduler {

    private final CanaryRollbackRecoveryWorker worker;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final String workerId;
    private final int batchSize;
    private final Duration leaseDuration;
    private final AtomicBoolean running = new AtomicBoolean();

    CanaryRollbackRecoveryScheduler(
            CanaryRollbackRecoveryWorker worker,
            OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
            @Value("${app.agent-learning.canary-rollback-recovery-worker-id:${HOSTNAME:local-canary-recovery}}")
            String workerId,
            @Value("${app.agent-learning.canary-rollback-recovery-batch-size:25}") int batchSize,
            @Value("${app.agent-learning.canary-rollback-recovery-lease:PT2M}") Duration leaseDuration
    ) {
        this.worker = Objects.requireNonNull(worker, "worker");
        this.backgroundSupervisor = Objects.requireNonNull(backgroundSupervisor, "backgroundSupervisor");
        this.workerId = workerId == null ? "" : workerId.trim();
        if (this.workerId.isBlank() || this.workerId.length() > 160) {
            throw new IllegalArgumentException("Идентификатор восстановителя отката недопустим");
        }
        if (batchSize < 1 || batchSize > 200) {
            throw new IllegalArgumentException("Размер порции восстановления должен быть от 1 до 200");
        }
        if (leaseDuration == null || leaseDuration.compareTo(Duration.ofSeconds(5)) < 0
                || leaseDuration.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("Срок права восстановления должен быть от 5 секунд до часа");
        }
        this.batchSize = batchSize;
        this.leaseDuration = leaseDuration;
    }

    @Scheduled(fixedDelayString = "${app.agent-learning.canary-rollback-recovery-interval:PT30S}")
    void recoverPending() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            backgroundSupervisor.launch(
                    "canary-rollback-recovery",
                    worker.recoverOnce(workerId, batchSize, leaseDuration)
                            .doFinally(ignored -> running.set(false))
                            .then());
        } catch (RuntimeException error) {
            running.set(false);
            throw error;
        }
    }
}
