package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.springframework.lang.Nullable;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Записывает синтетическую траекторию дочерней агентской среды для делегированной задачи.
 */
final class AgentChildTrajectoryRecorder {

    @Nullable
    private final AgentRuntimeTrajectoryService trajectoryService;
    private final AgentDelegationTextSanitizer textSanitizer;
    private final AgentChildRuntimeResultMapper childResultMapper;

    AgentChildTrajectoryRecorder(
            @Nullable AgentRuntimeTrajectoryService trajectoryService,
            AgentDelegationTextSanitizer textSanitizer,
            AgentChildRuntimeResultMapper childResultMapper
    ) {
        this.trajectoryService = trajectoryService;
        this.textSanitizer = textSanitizer;
        this.childResultMapper = childResultMapper;
    }

    Mono<Void> record(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            UUID childExecutionId,
            String target,
            AgentRuntimeObservation observation
    ) {
        if (trajectoryService == null || childExecutionId == null || observation == null) {
            return Mono.empty();
        }
        UUID sessionId = sessionId(state);
        if (sessionId == null) {
            return Mono.empty();
        }
        String subtask = textSanitizer.sanitizedSubtask(decision, state);
        AgentChildTrajectoryTrace childTrace = AgentChildTrajectoryTrace.from(
                state,
                parentExecutionId,
                childExecutionId,
                target,
                observation,
                subtask,
                textSanitizer.inputRefs(decision).size(),
                childResultMapper.hasVerifiableHandle(observation.details()),
                childResultMapper.verifiableHandleKeys(observation.details())
        );
        return trajectoryService.recordTurnBestEffort(
                sessionId,
                null,
                childExecutionId,
                childExecutionId,
                InteractionMode.AGENT,
                subtask,
                observation.summary(),
                childTrace.toTrace()
        );
    }

    private UUID sessionId(AgentRuntimeState state) {
        if (state == null) {
            return null;
        }
        if (state.request() != null && state.request().sessionId() != null) {
            return state.request().sessionId();
        }
        return state.context() == null ? null : state.context().sessionId();
    }
}
