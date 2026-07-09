package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTO HTTP API для просмотра, replay и evaluation траекторий агентского runtime.
 *
 * <p>Wrapper отделяет persisted trajectory entity от UI-контракта и явно возвращает trace,
 * replay fixture и eval summary уже после runtime redaction.</p>
 */
public final class AgentRuntimeTrajectoryApiDtos {

    private AgentRuntimeTrajectoryApiDtos() {
    }

    /**
     * Хранит компактный набор данных Trajectory, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Trajectory(
            UUID id,
            UUID sessionId,
            UUID userMessageId,
            UUID assistantMessageId,
            UUID taskId,
            String interactionMode,
            String status,
            int eventCount,
            String finalEvent,
            boolean containsError,
            String userContentHash,
            String assistantContentHash,
            List<Map<String, Object>> trace,
            Map<String, Object> replayFixture,
            Map<String, Object> evalSummary,
            Instant createdAt
    ) {
        public Trajectory {
            trace = trace == null
                    ? List.of()
                    : trace.stream()
                    .map(AgentRuntimeImmutableMaps::copyNestedNullableValues)
                    .toList();
            replayFixture = AgentRuntimeImmutableMaps.copyNestedNullableValues(replayFixture);
            evalSummary = AgentRuntimeImmutableMaps.copyNestedNullableValues(evalSummary);
        }

        static Trajectory from(
                AgentRuntimeTrajectory trajectory,
                List<Map<String, Object>> trace,
                Map<String, Object> replayFixture,
                Map<String, Object> evalSummary
        ) {
            return new Trajectory(
                    trajectory.getId(),
                    trajectory.getSessionId(),
                    trajectory.getUserMessageId(),
                    trajectory.getAssistantMessageId(),
                    trajectory.getTaskId(),
                    trajectory.getInteractionMode(),
                    trajectory.getStatus(),
                    trajectory.getEventCount(),
                    trajectory.getFinalEvent(),
                    trajectory.isContainsError(),
                    trajectory.getUserContentHash(),
                    trajectory.getAssistantContentHash(),
                    trace,
                    replayFixture,
                    evalSummary,
                    trajectory.getCreatedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Replay Evaluation, передаваемый внутри контура HTTP API agent runtime.
     */
    public record ReplayEvaluation(
            UUID trajectoryId,
            UUID sessionId,
            UUID assistantMessageId,
            String trajectoryStatus,
            boolean replayReady,
            boolean evalPassed,
            List<String> checks,
            List<String> failures,
            Map<String, Object> summary,
            Instant checkedAt
    ) {
        public ReplayEvaluation {
            checks = List.copyOf(checks == null ? List.of() : checks);
            failures = List.copyOf(failures == null ? List.of() : failures);
            summary = AgentRuntimeImmutableMaps.copyNestedNullableValues(summary);
        }

        static ReplayEvaluation from(AgentRuntimeTrajectoryService.ReplayEvalResult result) {
            return new ReplayEvaluation(
                    result.trajectoryId(),
                    result.sessionId(),
                    result.assistantMessageId(),
                    result.trajectoryStatus(),
                    result.replayReady(),
                    result.evalPassed(),
                    result.checks(),
                    result.failures(),
                    result.summary(),
                    result.checkedAt()
            );
        }
    }
}
