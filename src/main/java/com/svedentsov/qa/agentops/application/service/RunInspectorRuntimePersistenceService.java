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
    private static final String DEFAULT_SIGNAL_QUALITY = "unknown";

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
                    .qualityStatus(firstNonBlank(command.qualityStatus(), DEFAULT_SIGNAL_QUALITY))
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
            AgentOpsRunTraceEvent traceEvent = AgentOpsRunTraceEvent.builder()
                    .id(UUID.randomUUID())
                    .newEntity(true)
                    .runId(command.runId())
                    .parentEventId(command.parentEventId())
                    .eventType(command.eventType().trim())
                    .name(firstNonBlank(command.name(), command.eventType()))
                    .status(command.status().trim())
                    .startedAt(command.startedAt())
                    .completedAt(command.completedAt())
                    .offsetMs(command.offsetMs())
                    .durationMs(command.durationMs())
                    .payload(jsonService.toJson(safeMap(command.payload())))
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
            String eventType,
            String name,
            String status,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            Long offsetMs,
            Long durationMs,
            Map<String, Object> payload
    ) {
    }

    private void validateSignalValue(SignalValueCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("Signal value command is required");
        }
        if (command.runId() == null) {
            throw new IllegalArgumentException("Signal value runId is required");
        }
        if (!hasText(command.signalCode())) {
            throw new IllegalArgumentException("Signal value signalCode is required");
        }
    }

    private void validateTraceEvent(TraceEventCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("Trace event command is required");
        }
        if (command.runId() == null) {
            throw new IllegalArgumentException("Trace event runId is required");
        }
        if (!hasText(command.eventType())) {
            throw new IllegalArgumentException("Trace event eventType is required");
        }
        if (!hasText(command.status())) {
            throw new IllegalArgumentException("Trace event status is required");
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
