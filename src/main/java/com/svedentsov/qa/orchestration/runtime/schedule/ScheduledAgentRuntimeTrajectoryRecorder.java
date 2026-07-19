package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonTracePayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import org.springframework.lang.Nullable;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Записывает результат планового агентского запуска в trajectory-хранилище.
 *
 * <p>Запись намеренно остается в режиме максимального усилия: ошибка хранения не должна менять итог выполнения
 * плановой задачи, потому что scheduler уже получил `JobExecutionResult`.</p>
 */
final class ScheduledAgentRuntimeTrajectoryRecorder {

    private static final Duration RECORD_TIMEOUT = Duration.ofSeconds(5);

    @Nullable
    private final AgentRuntimeTrajectoryService trajectoryService;
    private final ScheduledAgentRuntimeLeaseRegistry leaseRegistry;
    private final BackgroundTaskSupervisor backgroundTaskSupervisor;

    ScheduledAgentRuntimeTrajectoryRecorder(
            @Nullable AgentRuntimeTrajectoryService trajectoryService,
            ScheduledAgentRuntimeLeaseRegistry leaseRegistry,
            BackgroundTaskSupervisor backgroundTaskSupervisor
    ) {
        this.trajectoryService = trajectoryService;
        this.leaseRegistry = leaseRegistry;
        this.backgroundTaskSupervisor = backgroundTaskSupervisor;
    }

    void record(
            ScheduledJob job,
            UniversalRequest request,
            UUID runId,
            AgentRuntimeResult result,
            JobExecutionResult executionResult
    ) {
        if (trajectoryService == null || request == null || result == null || runId == null) {
            return;
        }
        List<Map<String, Object>> trace = ScheduledAgentRuntimeTrajectoryTraceEvent.from(
                job,
                runId,
                result,
                executionResult,
                leaseRegistry.reliabilityMetadata(job, runId)
        ).appendTo(result.trace());
        if (trace.isEmpty()) {
            return;
        }
        try {
            backgroundTaskSupervisor.await(
                    "scheduled-agent-trajectory:" + runId,
                    trajectoryService.recordTurnBestEffort(
                            request.sessionId(),
                            null,
                            runId,
                            runId,
                            InteractionMode.AGENT,
                            AgentRuntimeRedactor.redactText(request.query()),
                            AgentRuntimeRedactor.redactText(executionResult == null ? result.finalAnswer() : executionResult.message()),
                            AgentRuntimeJsonTracePayload.redactedCopy(trace)
                    ),
                    RECORD_TIMEOUT);
        } catch (RuntimeException ignored) {
            // Сохранение trajectory не должно ломать завершение плановой задачи.
        }
    }

}
