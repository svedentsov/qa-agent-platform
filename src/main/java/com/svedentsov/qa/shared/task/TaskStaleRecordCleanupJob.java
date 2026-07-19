package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Reconciles old RUNNING projections without ever overriding a live admission owner. */
@Slf4j
@Component
public class TaskStaleRecordCleanupJob {

    private static final Duration STALE_THRESHOLD = Duration.ofMinutes(10);

    private final AsyncTaskRepository taskRepository;
    private final TaskLifecycleService taskLifecycleService;
    private final OrphanedTurnRecoveryService turnRecoveryService;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final AtomicBoolean reconciliationRunning = new AtomicBoolean();

    public TaskStaleRecordCleanupJob(
            AsyncTaskRepository taskRepository,
            TaskLifecycleService taskLifecycleService,
            OrphanedTurnRecoveryService turnRecoveryService,
            OrchestrationBackgroundProcessSupervisor backgroundSupervisor
    ) {
        this.taskRepository = Objects.requireNonNull(taskRepository, "taskRepository");
        this.taskLifecycleService = Objects.requireNonNull(taskLifecycleService, "taskLifecycleService");
        this.turnRecoveryService = Objects.requireNonNull(turnRecoveryService, "turnRecoveryService");
        this.backgroundSupervisor = Objects.requireNonNull(backgroundSupervisor, "backgroundSupervisor");
    }

    @EventListener(ApplicationReadyEvent.class)
    public void cleanupOnStartup(ApplicationReadyEvent event) {
        backgroundSupervisor.launch(
                "stale-task-startup-cleanup",
                reconcileOnStartup()
                        .doOnNext(count -> log.info(
                                "Startup task reconciliation closed {} orphaned tasks",
                                count))
                        .then()
        );
    }

    @Scheduled(fixedDelayString = "${app.agent-runtime.task-reconciliation-interval:PT30S}")
    public void cleanupPeriodically() {
        if (!reconciliationRunning.compareAndSet(false, true)) {
            return;
        }
        try {
            backgroundSupervisor.launch(
                    "outstanding-task-periodic-reconciliation",
                    reconcileOutstandingTasks()
                            .doOnNext(count -> log.info(
                                    "Outstanding task reconciliation closed {} orphaned tasks",
                                    count))
                            .doFinally(ignored -> reconciliationRunning.set(false))
                            .then());
        } catch (RuntimeException error) {
            reconciliationRunning.set(false);
            throw error;
        }
    }

    public Mono<Long> cleanupStaleTasks() {
        OffsetDateTime threshold = OffsetDateTime.now().minus(STALE_THRESHOLD);
        return closeOrphans(taskRepository.findStuckTasks()
                .filter(task -> task.getUpdatedAt() != null && task.getUpdatedAt().isBefore(threshold))
        ).flatMap(count -> turnRecoveryService.recoverOutstanding().thenReturn(count));
    }

    /** Admission ownership, rather than record age, is the startup safety boundary. */
    Mono<Long> reconcileOnStartup() {
        return reconcileOutstandingTasks();
    }

    /**
     * Re-checks every open projection so a lease that was still live during startup is
     * recovered promptly after it expires. {@link TaskLifecycleService#cancelIfOrphaned(UUID)}
     * remains the atomic safety boundary and refuses to terminalize work owned by a live instance.
     */
    Mono<Long> reconcileOutstandingTasks() {
        return closeOrphans(taskRepository.findStuckTasks())
                .flatMap(count -> turnRecoveryService.recoverOutstanding().thenReturn(count));
    }

    private Mono<Long> closeOrphans(reactor.core.publisher.Flux<com.svedentsov.qa.shared.task.model.AsyncTask> tasks) {
        return tasks
                .concatMap(task -> taskLifecycleService.cancelIfOrphaned(task.getId())
                        .flatMap(closed -> closed
                                ? turnRecoveryService.recover(task.getId()).thenReturn(true)
                                : Mono.just(false))
                        .onErrorResume(error -> {
                            log.warn(
                                    "Failed to reconcile task {}: {}",
                                    task.getId(),
                                    error.getClass().getSimpleName()
                            );
                            return Mono.just(false);
                        }))
                .filter(Boolean::booleanValue)
                .count();
    }
}
