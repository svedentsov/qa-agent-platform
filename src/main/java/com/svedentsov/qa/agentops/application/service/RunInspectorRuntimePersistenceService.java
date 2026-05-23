package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunTraceEvent;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunTraceEventRepository;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RunInspectorRuntimePersistenceService {

    private static final String DEFAULT_SIGNAL_TYPE = "raw";

    private final AgentOpsRunSignalValueRepository signalValueRepository;
    private final AgentOpsRunTraceEventRepository traceEventRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<AgentOpsRunSignalValue> recordSignalValue(SignalValueCommand command) {
        return Mono.defer(() -> {
            validateSignalValue(command);
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            AgentOpsRunSignalValue signalValue = AgentOpsRunSignalValue.builder()
                    .id(UUID.randomUUID())
                    .newEntity(true)
                    .runId(command.runId())
                    .scorecardId(command.scorecardId())
                    .signalCode(command.signalCode().trim())
                    .signalType(firstNonBlank(command.signalType(), DEFAULT_SIGNAL_TYPE))
                    .value(jsonService.toJson(valuePayload(command.value())))
                    .numericValue(command.numericValue())
                    .unit(command.unit())
                    .source(command.source())
                    .qualityStatus(firstNonBlank(command.qualityStatus()))
                    .usedMetricCodes(jsonService.toJson(normalizedCodes(command.usedMetricCodes())))
                    .formula(command.formula())
                    .provenance(jsonService.toJson(safeMap(command.provenance())))
                    .observedAt(command.observedAt() == null ? now : command.observedAt())
                    .createdAt(now)
                    .build();
            return signalValueRepository.save(signalValue);
        });
    }

    public Mono<AgentOpsRunTraceEvent> recordTraceEvent(TraceEventCommand command) {
        return Mono.defer(() -> {
            validateTraceEvent(command);
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            UUID eventId = UUID.randomUUID();
            Map<String, Object> payload = safeMap(command.payload());
            AgentOpsRunTraceEvent traceEvent = AgentOpsRunTraceEvent.builder()
                    .id(eventId)
                    .newEntity(true)
                    .runId(command.runId())
                    .parentEventId(command.parentEventId())
                    .traceId(firstNonBlank(command.traceId(), text(payload, "traceId", "trace_id"), command.runId().toString()))
                    .spanId(firstNonBlank(command.spanId(), text(payload, "spanId", "span_id"), eventId.toString()))
                    .parentSpanId(firstNonBlank(command.parentSpanId(), text(payload, "parentSpanId", "parent_span_id"),
                            command.parentEventId() == null ? null : command.parentEventId().toString()))
                    .spanKind(canonicalSpanKind(firstNonBlank(command.spanKind(), text(payload, "spanKind", "span_kind")),
                            command.eventType()))
                    .scorecardId(command.scorecardId())
                    .scenarioId(command.scenarioId())
                    .modelVersionId(command.modelVersionId())
                    .eventType(command.eventType().trim())
                    .name(firstNonBlank(command.name(), command.eventType()))
                    .status(command.status().trim())
                    .startedAt(command.startedAt())
                    .completedAt(command.completedAt())
                    .offsetMs(command.offsetMs())
                    .durationMs(command.durationMs())
                    .agentName(firstNonBlank(command.agentName(), text(payload, "agentName", "agent_name")))
                    .provider(firstNonBlank(command.provider(), text(payload, "provider")))
                    .modelName(firstNonBlank(command.modelName(), text(payload, "modelName", "model_name", "model")))
                    .promptVersionId(firstNonBlank(command.promptVersionId(), text(payload, "promptVersionId", "prompt_version_id")))
                    .toolName(firstNonBlank(command.toolName(), text(payload, "toolName", "tool_name", "tool")))
                    .inputTokens(firstNonNull(command.inputTokens(), numberAsInteger(firstObject(payload, "inputTokens", "input_tokens", "promptTokens", "prompt_tokens"))))
                    .outputTokens(firstNonNull(command.outputTokens(), numberAsInteger(firstObject(payload, "outputTokens", "output_tokens", "completionTokens", "completion_tokens"))))
                    .costUsd(firstNonNull(command.costUsd(), numberAsBigDecimal(firstObject(payload, "costUsd", "cost_usd", "totalCostUsd", "total_cost_usd"))))
                    .errorType(firstNonBlank(command.errorType(), text(payload, "errorType", "error_type")))
                    .decisionReason(firstNonBlank(command.decisionReason(), text(payload, "decisionReason", "decision_reason")))
                    .stateDelta(jsonService.toJson(safeMap(command.stateDelta())))
                    .payload(jsonService.toJson(payload))
                    .createdAt(now)
                    .build();
            return traceEventRepository.save(traceEvent);
        });
    }

    public Mono<Void> recordRuntime(List<SignalValueCommand> signalValues, List<TraceEventCommand> traceEvents) {
        return Flux.fromIterable(safeList(signalValues))
                .concatMap(this::recordSignalValue)
                .thenMany(Flux.fromIterable(safeList(traceEvents)).concatMap(this::recordTraceEvent))
                .then();
    }

    @Builder
    public record SignalValueCommand(
            UUID runId,
            UUID scorecardId,
            String signalCode,
            String signalType,
            Object value,
            BigDecimal numericValue,
            String unit,
            String source,
            String qualityStatus,
            List<String> usedMetricCodes,
            String formula,
            Map<String, Object> provenance,
            OffsetDateTime observedAt
    ) {
    }

    @Builder
    public record TraceEventCommand(
            UUID runId,
            UUID parentEventId,
            String traceId,
            String spanId,
            String parentSpanId,
            String spanKind,
            UUID scorecardId,
            UUID scenarioId,
            UUID modelVersionId,
            String eventType,
            String name,
            String status,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            Long offsetMs,
            Long durationMs,
            String agentName,
            String provider,
            String modelName,
            String promptVersionId,
            String toolName,
            Integer inputTokens,
            Integer outputTokens,
            BigDecimal costUsd,
            String errorType,
            String decisionReason,
            Map<String, Object> stateDelta,
            Map<String, Object> payload
    ) {
    }

    private void validateSignalValue(SignalValueCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("Команда сохранения значения сигнала обязательна");
        }
        if (command.runId() == null) {
            throw new IllegalArgumentException("Для значения сигнала обязателен runId");
        }
        if (!hasText(command.signalCode())) {
            throw new IllegalArgumentException("Для значения сигнала обязателен signalCode");
        }
    }

    private void validateTraceEvent(TraceEventCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("Команда сохранения события трассы обязательна");
        }
        if (command.runId() == null) {
            throw new IllegalArgumentException("Для события трассы обязателен runId");
        }
        if (!hasText(command.eventType())) {
            throw new IllegalArgumentException("Для события трассы обязателен eventType");
        }
        if (!hasText(command.status())) {
            throw new IllegalArgumentException("Для события трассы обязателен status");
        }
    }

    private Map<String, Object> valuePayload(Object value) {
        if (value instanceof Map<?, ?> map && map.containsKey("value")) {
            return safeMap(map);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("value", value);
        return payload;
    }

    private Map<String, Object> safeMap(Map<?, ?> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> target = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key != null) {
                target.put(key.toString(), value);
            }
        });
        return target;
    }

    private List<String> normalizedCodes(List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return List.of();
        }
        return codes.stream()
                .filter(this::hasText)
                .map(String::trim)
                .distinct()
                .toList();
    }

    private Object firstObject(Map<String, Object> payload, String... keys) {
        if (payload == null || payload.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            Object value = payload.get(key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String text(Map<String, Object> payload, String... keys) {
        Object value = firstObject(payload, keys);
        return value == null || value.toString().isBlank() ? null : value.toString();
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

    private BigDecimal numberAsBigDecimal(Object value) {
        if (value instanceof BigDecimal bigDecimal) {
            return bigDecimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value != null) {
            try {
                return new BigDecimal(value.toString());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private <T> T firstNonNull(T first, T second) {
        return first == null ? second : first;
    }

    private String canonicalSpanKind(String explicitKind, String eventType) {
        String value = firstNonBlank(explicitKind);
        if (value != null) {
            return value.trim().toUpperCase(java.util.Locale.ROOT);
        }
        String normalizedType = eventType == null ? "" : eventType.trim().toLowerCase(java.util.Locale.ROOT);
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

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
