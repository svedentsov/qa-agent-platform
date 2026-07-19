package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.admission.SessionTurnLease;
import com.svedentsov.qa.orchestration.runtime.admission.SessionTurnLeaseReader;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Ведет жизненный цикл агентской сессии и восстанавливает незавершенные запуски после рестарта приложения.
 *
 * <p>Сервис соединяет снимок текущей агентской среды в памяти с долговременной записью в БД:
 * отмечает запуск, терминальные состояния, recoverable failures и clean shutdown.
 * При старте приложения он поднимает сохраненные признаки активного процесса,
 * чтобы не потерять re-entry сценарий и не запустить бесконечный stuck-loop.</p>
 */
@Slf4j
@Service
public class AgentSessionLifecycleService {

    private static final int STUCK_LOOP_RESTART_THRESHOLD = 3;
    private static final Duration ACTIVE_PROCESS_GUARD_TTL = Duration.ofMinutes(30);

    private final ConcurrentMap<UUID, AgentSessionLifecycleState> states = new ConcurrentHashMap<>();
    private final AgentSessionLifecycleRepository lifecycleRepository;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final SessionTurnLeaseReader sessionLeaseStore;

    public AgentSessionLifecycleService(
        AgentSessionLifecycleRepository lifecycleRepository,
        OrchestrationBackgroundProcessSupervisor backgroundSupervisor
    ) {
        this(lifecycleRepository, backgroundSupervisor, null);
    }

    @Autowired
    public AgentSessionLifecycleService(
        AgentSessionLifecycleRepository lifecycleRepository,
        OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
        SessionTurnLeaseReader sessionLeaseStore
    ) {
        this.lifecycleRepository = lifecycleRepository;
        this.backgroundSupervisor = java.util.Objects.requireNonNull(backgroundSupervisor, "backgroundSupervisor");
        this.sessionLeaseStore = sessionLeaseStore;
    }

    @EventListener(ApplicationReadyEvent.class)
    void recoverDurableSessionsOnStartup() {
        if (lifecycleRepository == null) {
            return;
        }
        reactor.core.publisher.Mono<Void> recovery = lifecycleRepository.findRestartCandidates()
            .concatMap(record -> {
                AgentSessionLifecycleState state = record.toState();
                states.put(record.getSessionId(), state);
                if (sessionLeaseStore == null) {
                    recoverWithoutLiveLease(state);
                    return Mono.empty();
                }
                return sessionLeaseStore.findActive(state.sessionId())
                    .doOnNext(lease -> projectLiveAdmissionOwner(state, lease))
                    .switchIfEmpty(Mono.defer(() -> {
                        recoverWithoutLiveLease(state);
                        return Mono.<SessionTurnLease>empty();
                    }))
                    .then();
            })
            .then();
        backgroundSupervisor.launch("session-lifecycle-startup-recovery", recovery);
    }

    private void recoverWithoutLiveLease(AgentSessionLifecycleState state) {
        List<UUID> activeProcesses = restartActiveProcesses(state);
        recoverAfterRestart(
            state.sessionId(),
            activeProcesses,
            state.cleanShutdownMarker(),
            activeProcesses.isEmpty() && state.activeProcessGuard()
        );
    }

    private void projectLiveAdmissionOwner(
        AgentSessionLifecycleState persisted,
        SessionTurnLease lease
    ) {
        AgentSessionLifecycleState live = persisted.withStatus(
            AgentSessionStatus.RUNNING,
            lease.workId(),
            "live-runtime-admission-owner",
            false,
            false
        );
        states.put(persisted.sessionId(), live);
        persist(live);
    }

    public AgentSessionLifecycleState markRunning(UUID sessionId, UUID taskId) {
        if (sessionId == null) {
            return null;
        }
        AgentSessionLifecycleState updated = states.compute(sessionId, (ignored, current) -> {
            AgentSessionLifecycleState base = current == null ? AgentSessionLifecycleState.initial(sessionId) : current;
            return base.withStatus(
                AgentSessionStatus.RUNNING,
                taskId,
                "runtime-started",
                false,
                false
            );
        });
        persist(updated);
        return updated;
    }

    public AgentSessionLifecycleState markCompleted(UUID sessionId, UUID taskId) {
        return terminal(sessionId, taskId, AgentSessionStatus.COMPLETED, "runtime-completed");
    }

    public AgentSessionLifecycleState markFailed(UUID sessionId, UUID taskId, boolean recoverable, String reason) {
        if (sessionId == null) {
            return null;
        }
        AgentSessionStatus status = recoverable ? AgentSessionStatus.RESUME_PENDING : AgentSessionStatus.SUSPENDED;
        AgentSessionLifecycleState updated = states.compute(sessionId, (ignored, current) -> {
            AgentSessionLifecycleState base = current == null ? AgentSessionLifecycleState.initial(sessionId) : current;
            return base.withStatus(status, taskId, safeReason(reason, recoverable ? "recoverable-failure" : "runtime-failed"), false, recoverable);
        });
        persist(updated);
        return updated;
    }

    public AgentSessionLifecycleState markPendingApproval(UUID sessionId, UUID taskId) {
        if (sessionId == null) {
            return null;
        }
        AgentSessionLifecycleState updated = states.compute(sessionId, (ignored, current) -> {
            AgentSessionLifecycleState base = current == null ? AgentSessionLifecycleState.initial(sessionId) : current;
            return base.withStatus(
                AgentSessionStatus.RESUME_PENDING,
                taskId,
                "pending-approval",
                true,
                true
            );
        });
        persist(updated);
        return updated;
    }

    public AgentSessionLifecycleState markCancelled(UUID sessionId, UUID taskId) {
        return terminal(sessionId, taskId, AgentSessionStatus.CANCELLED, "runtime-cancelled");
    }

    public AgentSessionLifecycleState markCleanShutdown(UUID sessionId) {
        if (sessionId == null) {
            return null;
        }
        AgentSessionLifecycleState updated = states.compute(sessionId, (ignored, current) -> {
            AgentSessionLifecycleState base = current == null ? AgentSessionLifecycleState.initial(sessionId) : current;
            return base.withCleanShutdown(true);
        });
        persist(updated);
        return updated;
    }

    public AgentSessionLifecycleState recoverAfterRestart(UUID sessionId, Collection<UUID> activeProcessIds, boolean cleanShutdownMarker) {
        return recoverAfterRestart(sessionId, activeProcessIds, cleanShutdownMarker, false);
    }

    AgentSessionLifecycleState recoverAfterRestart(
        UUID sessionId,
        Collection<UUID> activeProcessIds,
        boolean cleanShutdownMarker,
        boolean activeProcessExpired
    ) {
        if (sessionId == null) {
            return null;
        }
        List<UUID> active = activeProcessIds == null ? List.of() : List.copyOf(activeProcessIds);
        AgentSessionLifecycleState updated = states.compute(sessionId, (ignored, current) -> {
            AgentSessionLifecycleState base = current == null ? AgentSessionLifecycleState.initial(sessionId) : current;
            int restartCount = base.restartCount() + 1;
            AgentSessionStatus status;
            String reason;
            boolean resumePending;
            if (restartCount >= STUCK_LOOP_RESTART_THRESHOLD) {
                status = AgentSessionStatus.SUSPENDED;
                reason = "stuck-loop-detected";
                resumePending = false;
            } else if (activeProcessExpired) {
                status = AgentSessionStatus.SUSPENDED;
                reason = "active-process-expired";
                resumePending = false;
            } else if (!cleanShutdownMarker && !active.isEmpty()) {
                status = AgentSessionStatus.RESUME_PENDING;
                reason = "restart-with-active-process";
                resumePending = true;
            } else if (!cleanShutdownMarker) {
                status = AgentSessionStatus.SUSPENDED;
                reason = "unclean-restart";
                resumePending = false;
            } else {
                status = base.status();
                reason = "clean-restart";
                resumePending = base.resumePending();
            }
            return new AgentSessionLifecycleState(
                sessionId,
                base.activeTaskId(),
                status,
                reason,
                restartCount,
                cleanShutdownMarker,
                !active.isEmpty(),
                resumePending,
                Instant.now()
            );
        });
        persist(updated);
        return updated;
    }

    public AgentSessionLifecycleState snapshot(UUID sessionId) {
        if (sessionId == null) {
            return null;
        }
        return states.getOrDefault(sessionId, AgentSessionLifecycleState.initial(sessionId));
    }

    public Map<String, Object> traceSummary(UUID sessionId) {
        AgentSessionLifecycleState state = snapshot(sessionId);
        return state == null ? Map.of() : state.toTraceSummary();
    }

    private AgentSessionLifecycleState terminal(
        UUID sessionId,
        UUID taskId,
        AgentSessionStatus status,
        String reason
    ) {
        if (sessionId == null) {
            return null;
        }
        AgentSessionLifecycleState updated = states.compute(sessionId, (ignored, current) -> {
            AgentSessionLifecycleState base = current == null ? AgentSessionLifecycleState.initial(sessionId) : current;
            return base.withStatus(status, taskId, reason, true, false);
        });
        persist(updated);
        return updated;
    }

    private String safeReason(String reason, String fallback) {
        return reason == null || reason.isBlank() ? fallback : AgentRuntimeRedactor.redactText(reason);
    }

    private List<UUID> restartActiveProcesses(AgentSessionLifecycleState state) {
        if (state == null || state.activeTaskId() == null || !state.activeProcessGuard()) {
            return List.of();
        }
        Instant updatedAt = state.updatedAt() == null ? Instant.EPOCH : state.updatedAt();
        if (updatedAt.plus(ACTIVE_PROCESS_GUARD_TTL).isBefore(Instant.now())) {
            return List.of();
        }
        return List.of(state.activeTaskId());
    }

    private void persist(AgentSessionLifecycleState state) {
        if (lifecycleRepository == null || state == null) {
            return;
        }
        AgentSessionLifecycleRecord record = AgentSessionLifecycleRecord.from(state);
        if (record == null) {
            return;
        }
        Mono<Void> persistence = lifecycleRepository.upsert(
                record.getSessionId(),
                record.getActiveTaskId(),
                record.getStatus(),
                record.getResumeReason(),
                record.getRestartCount(),
                record.isCleanShutdownMarker(),
                record.isActiveProcessGuard(),
                record.isResumePending(),
                record.getUpdatedAt()
            ).then();
        backgroundSupervisor.launch(
                "session-lifecycle:" + state.sessionId(),
                persistence
        );
    }

    /**
     * Устойчивые статусы сессии, которые участвуют в восстановлении и сводке трассы.
     */
    public enum AgentSessionStatus {
        NEW,
        RUNNING,
        RESUME_PENDING,
        SUSPENDED,
        COMPLETED,
        FAILED,
        CANCELLED
    }

    /**
     * Доменный снимок жизненного цикла сессии без R2DBC-аннотаций и деталей хранения.
     */
    public record AgentSessionLifecycleState(
        UUID sessionId,
        UUID activeTaskId,
        AgentSessionStatus status,
        String resumeReason,
        int restartCount,
        boolean cleanShutdownMarker,
        boolean activeProcessGuard,
        boolean resumePending,
        Instant updatedAt
    ) {
        public static AgentSessionLifecycleState initial(UUID sessionId) {
            return new AgentSessionLifecycleState(
                sessionId,
                null,
                AgentSessionStatus.NEW,
                "new-session",
                0,
                true,
                false,
                false,
                Instant.now()
            );
        }

        public AgentSessionLifecycleState withStatus(
            AgentSessionStatus status,
            UUID taskId,
            String reason,
            boolean cleanShutdown,
            boolean resumePending
        ) {
            return new AgentSessionLifecycleState(
                sessionId,
                taskId,
                status,
                reason,
                restartCount,
                cleanShutdown,
                AgentSessionStatus.RUNNING.equals(status),
                resumePending,
                Instant.now()
            );
        }

        public AgentSessionLifecycleState withCleanShutdown(boolean cleanShutdown) {
            return new AgentSessionLifecycleState(
                sessionId,
                activeTaskId,
                status,
                resumeReason,
                restartCount,
                cleanShutdown,
                activeProcessGuard,
                resumePending,
                Instant.now()
            );
        }

        public Map<String, Object> toTraceSummary() {
            return AgentSessionLifecycleTraceSummary.from(this).toMap();
        }
    }
}
