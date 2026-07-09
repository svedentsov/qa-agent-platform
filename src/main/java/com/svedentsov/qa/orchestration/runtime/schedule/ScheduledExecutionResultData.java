package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Хранит компактный набор данных Scheduled Execution Result Data, передаваемый внутри контура планировщика agent runtime.
 */
record ScheduledExecutionResultData(
        ScheduledExecutionMode executionMode,
        ScheduledJob job,
        UUID runId,
        boolean agentSkipped,
        Boolean wakeAgent,
        String handlerClass,
        String gateHandlerClass,
        String gateReason,
        boolean retryable,
        String failureType,
        Map<String, Object> sourceResult,
        Map<String, Object> reliabilityMetadata,
        String traceEvent
) {

    ScheduledExecutionResultData {
        gateReason = AgentRuntimeRedactor.redactText(gateReason);
        sourceResult = AgentRuntimeRedactor.redactNullableMap(AgentRuntimeImmutableMaps.copyNestedNullableValues(sourceResult));
        reliabilityMetadata = AgentRuntimeRedactor.redactNullableMap(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(reliabilityMetadata)
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> data = new LinkedHashMap<>(reliabilityMetadata);
        data.put("scheduledJobId", job == null ? null : job.getId());
        data.put("runId", runId == null ? null : runId.toString());
        data.put("executionMode", executionMode == null ? null : executionMode.name());
        data.put("agentSkipped", agentSkipped);
        data.put("llmCalls", agentSkipped ? 0 : null);
        data.put("wakeAgent", wakeAgent);
        data.put("handlerClass", handlerClass);
        data.put("gateHandlerClass", gateHandlerClass);
        data.put("gateReason", gateReason);
        data.put("retryable", retryable);
        data.put("failureType", failureType);
        if (!sourceResult.isEmpty()) {
            data.put("sourceResult", sourceResult);
        }
        data.put("trace", List.of(trace().toMap()));
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(data);
    }

    private ScheduledAgentRuntimeTraceEventPayload trace() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("scheduledJobId", job == null ? null : job.getId());
        details.put("runId", runId == null ? null : runId.toString());
        details.put("executionMode", executionMode == null ? null : executionMode.name());
        details.put("agentSkipped", agentSkipped);
        details.put("wakeAgent", wakeAgent);
        details.put("handlerClass", handlerClass);
        details.put("gateHandlerClass", gateHandlerClass);
        details.put("retryable", retryable);
        details.put("failureType", failureType);
        return new ScheduledAgentRuntimeTraceEventPayload(
                traceEvent,
                traceMessage(),
                details
        );
    }

    private String traceMessage() {
        if (executionMode == ScheduledExecutionMode.NO_AGENT) {
            return agentSkipped ? "Scheduled no-agent execution completed." : "Scheduled no-agent execution failed.";
        }
        if (executionMode == ScheduledExecutionMode.GATED_AGENT && Boolean.FALSE.equals(wakeAgent)) {
            return "Scheduled gated-agent execution skipped the agent.";
        }
        if (executionMode == ScheduledExecutionMode.GATED_AGENT) {
            return "Scheduled gated-agent execution processed the gate.";
        }
        return "Scheduled execution completed.";
    }
}
