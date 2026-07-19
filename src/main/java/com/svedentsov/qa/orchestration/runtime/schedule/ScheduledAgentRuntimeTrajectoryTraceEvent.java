package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированное событие, которым плановый запуск дополняет трассу траектории.
 */
record ScheduledAgentRuntimeTrajectoryTraceEvent(
        Long scheduledJobId,
        UUID runtimeRunId,
        boolean success,
        boolean completed,
        String runtimeStatus,
        String targetType,
        String triggerType,
        Map<String, Object> reliabilityMetadata
) {

    private static final String MESSAGE = "Результат плановой задачи агентского режима сохранен как траектория.";

    static ScheduledAgentRuntimeTrajectoryTraceEvent from(
            ScheduledJob job,
            UUID runId,
            AgentRuntimeResult result,
            JobExecutionResult executionResult,
            Map<String, Object> reliabilityMetadata
    ) {
        return new ScheduledAgentRuntimeTrajectoryTraceEvent(
                job == null ? null : job.getId(),
                runId,
                executionResult != null && executionResult.success(),
                result != null && result.completed(),
                result == null || result.status() == null ? null : result.status().name(),
                job == null || job.getTargetType() == null ? null : job.getTargetType().name(),
                job == null || job.getTriggerType() == null ? null : job.getTriggerType().name(),
                reliabilityMetadata
        );
    }

    List<Map<String, Object>> appendTo(List<Map<String, Object>> existingTrace) {
        List<Map<String, Object>> trace = new ArrayList<>();
        if (existingTrace != null) {
            existingTrace.stream()
                    .filter(event -> event != null)
                    .map(AgentRuntimeImmutableMaps::copyNestedNullableValues)
                    .forEach(trace::add);
        }
        trace.add(toTraceEvent().toMap());
        return List.copyOf(trace);
    }

    ScheduledAgentRuntimeTraceEventPayload toTraceEvent() {
        return new ScheduledAgentRuntimeTraceEventPayload(
                completed
                        ? AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_RESULT
                        : AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_INCOMPLETE,
                MESSAGE,
                details()
        );
    }

    private Map<String, Object> details() {
        return new ScheduledAgentRuntimeTrajectoryTraceDetails(
                scheduledJobId,
                runtimeRunId,
                success,
                completed,
                runtimeStatus,
                targetType,
                triggerType,
                reliabilityMetadata
        ).toMap();
    }
}
