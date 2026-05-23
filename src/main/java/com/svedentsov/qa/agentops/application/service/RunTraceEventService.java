package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunTraceEvent;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunTraceEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RunTraceEventService {

    private final AgentOpsRunTraceEventRepository traceEventRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<List<RunInspectorResponse.TraceEventDto>> getTraceEvents(
            UUID runId,
            Optional<AgentRunReadModel> run,
            List<AgentOpsRunLineageEvent> lineageEvents,
            boolean includeTracePayload
    ) {
        return traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(runId)
                .collectList()
                .map(persisted -> {
                    if (!persisted.isEmpty()) {
                        return persisted.stream()
                                .map(event -> mapPersisted(event, run, includeTracePayload))
                                .toList();
                    }
                    return deriveFromLineage(lineageEvents, run, includeTracePayload);
                });
    }

    public List<RunInspectorResponse.ToolCallDto> getToolCalls(List<RunInspectorResponse.TraceEventDto> traceEvents) {
        return (traceEvents == null ? List.<RunInspectorResponse.TraceEventDto>of() : traceEvents).stream()
                .filter(event -> normalize(event.eventType()).contains("tool"))
                .map(this::mapToolCall)
                .toList();
    }

    private RunInspectorResponse.TraceEventDto mapPersisted(
            AgentOpsRunTraceEvent event,
            Optional<AgentRunReadModel> run,
            boolean includeTracePayload
    ) {
        Map<String, Object> payload = includeTracePayload ? safeMap(event.getPayload()) : Map.of();
        return RunInspectorResponse.TraceEventDto.builder()
                .id(event.getId())
                .parentEventId(event.getParentEventId())
                .traceId(event.getTraceId())
                .spanId(event.getSpanId())
                .parentSpanId(event.getParentSpanId())
                .spanKind(event.getSpanKind())
                .scorecardId(event.getScorecardId())
                .scenarioId(event.getScenarioId())
                .modelVersionId(event.getModelVersionId())
                .eventType(event.getEventType())
                .name(event.getName())
                .status(event.getStatus())
                .startedAt(event.getStartedAt())
                .completedAt(event.getCompletedAt())
                .offsetMs(resolveOffset(event.getOffsetMs(), run, event.getStartedAt()))
                .durationMs(resolveDuration(event.getDurationMs(), event.getStartedAt(), event.getCompletedAt()))
                .agentName(event.getAgentName())
                .provider(event.getProvider())
                .modelName(event.getModelName())
                .promptVersionId(event.getPromptVersionId())
                .toolName(event.getToolName())
                .inputTokens(event.getInputTokens())
                .outputTokens(event.getOutputTokens())
                .costUsd(event.getCostUsd())
                .errorType(event.getErrorType())
                .decisionReason(event.getDecisionReason())
                .stateDelta(includeTracePayload ? safeMap(event.getStateDelta()) : Map.of())
                .payload(payload)
                .build();
    }

    private List<RunInspectorResponse.TraceEventDto> deriveFromLineage(
            List<AgentOpsRunLineageEvent> lineageEvents,
            Optional<AgentRunReadModel> run,
            boolean includeTracePayload
    ) {
        if (lineageEvents != null && !lineageEvents.isEmpty()) {
            return lineageEvents.stream()
                    .map(event -> mapLineageEvent(event, run, includeTracePayload))
                    .toList();
        }
        return List.of();
    }

    private RunInspectorResponse.TraceEventDto mapLineageEvent(
            AgentOpsRunLineageEvent event,
            Optional<AgentRunReadModel> run,
            boolean includeTracePayload
    ) {
        Map<String, Object> payload = safeMap(event.getPayload());
        String eventType = firstNonBlank(event.getEventType(), firstText(payload, "eventType", "collectorType", "sourceObjectType", "metric_result"));
        String name = firstNonBlank(
                firstText(payload, "name", "operationName", "toolName", null),
                event.getMetricCode(),
                event.getDerivedSignalCode(),
                event.getRawSignalCode(),
                eventType
        );
        Long durationMs = numberAsLong(firstObject(payload, "durationMs", "duration_ms", "latencyMs", "latency_ms"));
        OffsetDateTime startedAt = event.getEventTime();
        return RunInspectorResponse.TraceEventDto.builder()
                .id(event.getId())
                .traceId(firstText(payload, "traceId", "trace_id", null, null))
                .spanId(firstText(payload, "spanId", "span_id", null, null))
                .parentSpanId(firstText(payload, "parentSpanId", "parent_span_id", null, null))
                .spanKind(canonicalSpanKind(firstText(payload, "spanKind", "span_kind", null, null), eventType))
                .eventType(eventType)
                .name(name)
                .status(firstNonBlank(event.getEventStatus(), "success"))
                .startedAt(startedAt)
                .completedAt(durationMs == null || startedAt == null ? null : startedAt.plus(Duration.ofMillis(durationMs)))
                .offsetMs(resolveOffset(null, run, startedAt))
                .durationMs(durationMs)
                .agentName(firstText(payload, "agentName", "agent_name", null, null))
                .provider(firstText(payload, "provider", null, null, null))
                .modelName(firstText(payload, "modelName", "model_name", "model", null))
                .promptVersionId(firstText(payload, "promptVersionId", "prompt_version_id", null, null))
                .toolName(firstText(payload, "toolName", "tool_name", "tool", null))
                .inputTokens(numberAsInteger(firstObject(payload, "inputTokens", "input_tokens", "promptTokens", "prompt_tokens")))
                .outputTokens(numberAsInteger(firstObject(payload, "outputTokens", "output_tokens", "completionTokens", "completion_tokens")))
                .costUsd(numberAsBigDecimal(firstObject(payload, "costUsd", "cost_usd", "totalCostUsd", "total_cost_usd")))
                .errorType(firstText(payload, "errorType", "error_type", null, null))
                .decisionReason(firstText(payload, "decisionReason", "decision_reason", null, null))
                .stateDelta(includeTracePayload ? nestedMap(payload, "stateDelta", "state_delta") : Map.of())
                .payload(includeTracePayload ? payload : compactPayload(payload))
                .build();
    }

    private RunInspectorResponse.ToolCallDto mapToolCall(RunInspectorResponse.TraceEventDto event) {
        Map<String, Object> payload = event.payload() == null ? Map.of() : event.payload();
        return RunInspectorResponse.ToolCallDto.builder()
                .id(event.id())
                .name(firstNonBlank(
                        event.toolName(),
                        firstText(payload, "toolName", "tool", "name", null),
                        event.name()
                ))
                .status(event.status())
                .startedAt(event.startedAt())
                .offsetMs(event.offsetMs())
                .durationMs(event.durationMs())
                .inputSummary(firstText(payload, "inputSummary", "arguments", "request", null))
                .outputSummary(firstText(payload, "outputSummary", "result", "response", null))
                .errorMessage(firstText(payload, "errorMessage", "error", "exception", null))
                .payload(payload)
                .build();
    }

    private Map<String, Object> compactPayload(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> compact = new LinkedHashMap<>();
        for (String key : List.of("collectorType", "sourceConfidence", "missingDataReason", "sourceObjectId", "sourceObjectType")) {
            if (payload.containsKey(key)) {
                compact.put(key, payload.get(key));
            }
        }
        return compact;
    }

    private Long resolveOffset(Long offsetMs, Optional<AgentRunReadModel> run, OffsetDateTime startedAt) {
        if (offsetMs != null) {
            return offsetMs;
        }
        if (run.isEmpty() || run.get().startedAt() == null || startedAt == null) {
            return null;
        }
        return Duration.between(run.get().startedAt(), startedAt).toMillis();
    }

    private Long resolveDuration(Long durationMs, OffsetDateTime startedAt, OffsetDateTime completedAt) {
        if (durationMs != null) {
            return durationMs;
        }
        if (startedAt == null || completedAt == null) {
            return null;
        }
        return Duration.between(startedAt, completedAt).toMillis();
    }

    private Map<String, Object> safeMap(io.r2dbc.postgresql.codec.Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private Object firstObject(Map<String, Object> payload, String... keys) {
        if (payload == null) {
            return null;
        }
        for (String key : keys) {
            if (key != null && payload.containsKey(key) && payload.get(key) != null) {
                return payload.get(key);
            }
        }
        return null;
    }

    private String firstText(Map<String, Object> payload, String key1, String key2, String key3, String fallback) {
        Object value = firstObject(payload, key1, key2, key3);
        return value == null || value.toString().isBlank() ? fallback : value.toString();
    }

    private Long numberAsLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value != null) {
            try {
                return Long.parseLong(value.toString());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Integer numberAsInteger(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value != null) {
            try {
                return Integer.parseInt(value.toString());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private java.math.BigDecimal numberAsBigDecimal(Object value) {
        if (value instanceof java.math.BigDecimal bigDecimal) {
            return bigDecimal;
        }
        if (value instanceof Number number) {
            return java.math.BigDecimal.valueOf(number.doubleValue());
        }
        if (value != null) {
            try {
                return new java.math.BigDecimal(value.toString());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> nestedMap(Map<String, Object> payload, String... keys) {
        Object value = firstObject(payload, keys);
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> normalized = new LinkedHashMap<>();
            map.forEach((key, item) -> {
                if (key != null) {
                    normalized.put(key.toString(), item);
                }
            });
            return normalized;
        }
        return Map.of();
    }

    private String canonicalSpanKind(String explicitKind, String eventType) {
        String value = firstNonBlank(explicitKind);
        if (value != null) {
            return value.trim().toUpperCase(Locale.ROOT);
        }
        String normalizedType = normalize(eventType);
        if (normalizedType.contains("tool")) {
            return "TOOL";
        }
        if (normalizedType.contains("score") || normalizedType.contains("eval")) {
            return "EVALUATOR";
        }
        if (normalizedType.contains("agent")) {
            return "AGENT";
        }
        if (normalizedType.contains("retrieval") || normalizedType.contains("knowledge")) {
            return "RETRIEVAL";
        }
        if (normalizedType.contains("guard") || normalizedType.contains("policy")) {
            return "GUARDRAIL";
        }
        return "TASK";
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
