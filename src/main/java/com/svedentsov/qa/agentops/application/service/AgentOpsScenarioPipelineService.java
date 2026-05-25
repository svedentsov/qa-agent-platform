package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderPipelineStepResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderRuntimeContractResponse;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunTraceEvent;
import com.svedentsov.qa.agentops.domain.runinspector.model.AgentOpsRunTraceEventType;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunTraceEventRepository;
import com.svedentsov.qa.agentops.domain.scenariobuilder.entity.AgentOpsEvaluationRunStep;
import com.svedentsov.qa.agentops.domain.scenariobuilder.model.ScenarioBuilderStepStatus;
import com.svedentsov.qa.agentops.domain.scenariobuilder.repository.AgentOpsEvaluationRunStepRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsScenarioPipelineService {

    private final AgentOpsEvaluationRunStepRepository stepRepository;
    private final AgentOpsRunTraceEventRepository traceEventRepository;
    private final AgentOpsScenarioPipelineMappingService mappingService;
    private final AgentOpsJsonService jsonService;

    public List<ScenarioBuilderPipelineStepResponse> defaultPipeline(
            UUID runId,
            boolean compareWithBaseline,
            ScenarioBuilderStepStatus status
    ) {
        return defaultPipeline(runId, compareWithBaseline, status, null);
    }

    public List<ScenarioBuilderPipelineStepResponse> defaultPipeline(
            UUID runId,
            boolean compareWithBaseline,
            ScenarioBuilderStepStatus status,
            PipelineStepContext context
    ) {
        ScenarioBuilderStepStatus normalizedStatus = status == null ? ScenarioBuilderStepStatus.PENDING : status;
        PipelineStepContext safeContext = context == null ? PipelineStepContext.empty() : context;
        return mappingService.definitions(compareWithBaseline).stream()
                .map(definition -> step(
                        runId,
                        definition,
                        definition.required() ? normalizedStatus.name() : definition.missingStatus().name(),
                        contextBadge(definition, compareWithBaseline, safeContext)
                ))
                .toList();
    }

    public Mono<List<ScenarioBuilderPipelineStepResponse>> saveCompletedSteps(
            UUID runId,
            boolean compareWithBaseline,
            boolean success
    ) {
        return saveCompletedSteps(runId, compareWithBaseline, success, null);
    }

    public Mono<List<ScenarioBuilderPipelineStepResponse>> saveCompletedSteps(
            UUID runId,
            boolean compareWithBaseline,
            boolean success,
            PipelineStepContext context
    ) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(runId)
                .collectList()
                .flatMap(traceEvents -> {
                    List<AgentOpsEvaluationRunStep> steps = runtimeBackedSteps(runId, compareWithBaseline, success, context, traceEvents, now);
                    return stepRepository.deleteByRunId(runId)
                            .thenMany(Flux.fromIterable(steps).concatMap(stepRepository::save))
                            .thenMany(stepRepository.findByRunIdOrderByStepOrderAsc(runId))
                            .map(this::toStepResponse)
                            .collectList();
                });
    }

    public Mono<List<ScenarioBuilderPipelineStepResponse>> getRunSteps(UUID runId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("Не указан идентификатор запуска."));
        }
        return stepRepository.findByRunIdOrderByStepOrderAsc(runId)
                .map(this::toStepResponse)
                .collectList();
    }

    public ScenarioBuilderRuntimeContractResponse runtimeContract(boolean compareWithBaseline) {
        return mappingService.contract(compareWithBaseline);
    }

    private List<AgentOpsEvaluationRunStep> runtimeBackedSteps(
            UUID runId,
            boolean compareWithBaseline,
            boolean success,
            PipelineStepContext context,
            List<AgentOpsRunTraceEvent> traceEvents,
            OffsetDateTime now
    ) {
        Map<String, RuntimeStep> runtimeByKey = runtimeSteps(
                traceEvents,
                mappingService.definitions(compareWithBaseline),
                success
        );
        return defaultPipeline(runId, compareWithBaseline, ScenarioBuilderStepStatus.DONE, context).stream()
                .map(step -> toEntity(step, now, runtimeByKey.get(step.stepKey())))
                .toList();
    }

    private AgentOpsEvaluationRunStep toEntity(
            ScenarioBuilderPipelineStepResponse step,
            OffsetDateTime now,
            RuntimeStep runtime
    ) {
        String status = runtime == null ? step.status() : runtime.status();
        Map<String, Object> metrics = new LinkedHashMap<>(step.metrics() == null ? Map.of() : step.metrics());
        if (runtime != null) {
            metrics.putAll(runtime.metrics());
        }
        return AgentOpsEvaluationRunStep.builder()
                .runId(step.runId())
                .stepKey(step.stepKey())
                .stepOrder(step.order())
                .title(step.title())
                .description(step.description())
                .status(status)
                .badge(runtime == null || runtime.badge() == null ? step.badge() : runtime.badge())
                .colorToken(step.colorToken())
                .startedAt(runtime == null ? null : runtime.startedAt())
                .finishedAt(runtime == null ? null : runtime.finishedAt())
                .durationMs(runtime == null ? null : runtime.durationMs())
                .metrics(jsonService.toJson(metrics))
                .errorMessage(runtime == null ? null : runtime.errorMessage())
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private Map<String, RuntimeStep> runtimeSteps(
            List<AgentOpsRunTraceEvent> traceEvents,
            List<AgentOpsScenarioPipelineMappingService.StepDefinition> definitions,
            boolean success
    ) {
        List<AgentOpsRunTraceEvent> events = traceEvents == null ? List.of() : traceEvents;
        Map<String, RuntimeStep> result = new LinkedHashMap<>();
        for (AgentOpsScenarioPipelineMappingService.StepDefinition definition : definitions) {
            result.put(definition.stepKey(), runtimeStep(
                    definition,
                    filterEvents(events, definition.allEventCodes()),
                    success
            ));
        }
        return result;
    }

    private RuntimeStep runtimeStep(
            AgentOpsScenarioPipelineMappingService.StepDefinition definition,
            List<AgentOpsRunTraceEvent> events,
            boolean success
    ) {
        List<AgentOpsRunTraceEvent> safeEvents = events == null ? List.of() : events;
        boolean failed = safeEvents.stream().anyMatch(this::failedEvent);
        boolean skipped = !safeEvents.isEmpty() && safeEvents.stream().allMatch(this::skippedEvent);
        String missingMessage = missingReason(definition, success);
        ScenarioBuilderStepStatus status = safeEvents.isEmpty()
                ? definition.missingStatus()
                : failed ? ScenarioBuilderStepStatus.FAILED
                : skipped ? ScenarioBuilderStepStatus.SKIPPED
                : ScenarioBuilderStepStatus.DONE;
        OffsetDateTime startedAt = earliestStartedAt(safeEvents);
        OffsetDateTime finishedAt = latestFinishedAt(safeEvents);
        Long durationMs = durationMs(safeEvents, startedAt, finishedAt);
        Map<String, Object> metrics = runtimeMetrics(definition, safeEvents, missingMessage);
        String errorMessage = status == ScenarioBuilderStepStatus.FAILED
                ? firstFailureMessage(safeEvents, missingMessage)
                : safeEvents.isEmpty() && status == ScenarioBuilderStepStatus.SKIPPED ? missingMessage : null;
        return new RuntimeStep(
                status.name(),
                badge(status, safeEvents),
                startedAt,
                finishedAt,
                durationMs,
                metrics,
                errorMessage
        );
    }

    private List<AgentOpsRunTraceEvent> filterEvents(List<AgentOpsRunTraceEvent> events, List<String> eventTypes) {
        return events.stream()
                .filter(Objects::nonNull)
                .filter(event -> eventTypes.contains(AgentOpsRunTraceEventType.canonicalCode(event.getEventType())))
                .sorted(Comparator
                        .comparing(AgentOpsRunTraceEvent::getStartedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(AgentOpsRunTraceEvent::getOffsetMs, Comparator.nullsLast(Long::compareTo)))
                .toList();
    }

    private Map<String, Object> runtimeMetrics(
            AgentOpsScenarioPipelineMappingService.StepDefinition definition,
            List<AgentOpsRunTraceEvent> events,
            String missingReason
    ) {
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("source", "runtime_trace");
        metrics.put("stepKey", definition.stepKey());
        metrics.put("expectedEventTypes", definition.expectedEventCodes());
        metrics.put("optionalEventTypes", definition.optionalEventCodes());
        metrics.put("required", definition.required());
        metrics.put("missingReason", missingReason);
        metrics.put("eventCount", events.size());
        metrics.put("failedEventCount", events.stream().filter(this::failedEvent).count());
        List<String> eventTypes = events.stream()
                .map(AgentOpsRunTraceEvent::getEventType)
                .filter(this::hasText)
                .map(AgentOpsRunTraceEventType::canonicalCode)
                .distinct()
                .toList();
        List<String> missingEventTypes = definition.expectedEventCodes().stream()
                .filter(expected -> !eventTypes.contains(expected))
                .toList();
        metrics.put("actualEventTypes", eventTypes);
        metrics.put("eventTypes", eventTypes);
        metrics.put("missingEventTypes", missingEventTypes);
        metrics.put("scenarioCount", events.stream()
                .map(this::scenarioCode)
                .filter(this::hasText)
                .distinct()
                .count());
        return metrics;
    }

    private OffsetDateTime earliestStartedAt(List<AgentOpsRunTraceEvent> events) {
        return events.stream()
                .map(event -> event.getStartedAt() == null ? event.getCreatedAt() : event.getStartedAt())
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElse(null);
    }

    private OffsetDateTime latestFinishedAt(List<AgentOpsRunTraceEvent> events) {
        return events.stream()
                .map(event -> firstNonNull(event.getCompletedAt(), event.getStartedAt(), event.getCreatedAt()))
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);
    }

    private Long durationMs(List<AgentOpsRunTraceEvent> events, OffsetDateTime startedAt, OffsetDateTime finishedAt) {
        long explicit = events.stream()
                .map(AgentOpsRunTraceEvent::getDurationMs)
                .filter(Objects::nonNull)
                .filter(value -> value >= 0)
                .mapToLong(Long::longValue)
                .sum();
        if (explicit > 0) {
            return explicit;
        }
        if (startedAt != null && finishedAt != null) {
            return Math.max(0, Duration.between(startedAt, finishedAt).toMillis());
        }
        return null;
    }

    private boolean failedEvent(AgentOpsRunTraceEvent event) {
        if (event == null) {
            return false;
        }
        String type = normalize(event.getEventType());
        String status = normalize(event.getStatus());
        return AgentOpsRunTraceEventType.ERROR.code().equals(type)
                || "failed".equals(status)
                || "fail".equals(status)
                || "error".equals(status)
                || "timeout".equals(status)
                || "cancelled".equals(status)
                || "canceled".equals(status);
    }

    private boolean skippedEvent(AgentOpsRunTraceEvent event) {
        if (event == null) {
            return false;
        }
        String status = normalize(event.getStatus());
        return "skipped".equals(status) || "skip".equals(status);
    }

    private String firstFailureMessage(List<AgentOpsRunTraceEvent> events, String fallback) {
        return events.stream()
                .filter(this::failedEvent)
                .map(this::errorMessage)
                .filter(this::hasText)
                .findFirst()
                .orElse(fallback);
    }

    private String errorMessage(AgentOpsRunTraceEvent event) {
        Map<String, Object> payload = payload(event);
        Object message = firstNonNull(payload.get("errorMessage"), payload.get("message"), payload.get("reason"));
        return message == null ? null : message.toString();
    }

    private String scenarioCode(AgentOpsRunTraceEvent event) {
        Object value = payload(event).get("scenarioCode");
        return value == null ? null : value.toString();
    }

    private Map<String, Object> payload(AgentOpsRunTraceEvent event) {
        if (event == null || event.getPayload() == null) {
            return Map.of();
        }
        return jsonService.toMap(event.getPayload());
    }

    private String badge(ScenarioBuilderStepStatus status, List<AgentOpsRunTraceEvent> events) {
        if (events.isEmpty()) {
            return status == ScenarioBuilderStepStatus.SKIPPED ? "Нет данных" : "Нет runtime-событий";
        }
        long failed = events.stream().filter(this::failedEvent).count();
        if (failed > 0) {
            return failed + " ошибок";
        }
        return events.size() + " событий";
    }

    private ScenarioBuilderPipelineStepResponse step(
            UUID runId,
            AgentOpsScenarioPipelineMappingService.StepDefinition definition,
            String status,
            String badge
    ) {
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("source", "pipeline_contract");
        metrics.put("order", definition.order());
        metrics.put("expectedEventTypes", definition.expectedEventCodes());
        metrics.put("optionalEventTypes", definition.optionalEventCodes());
        metrics.put("actualEventTypes", List.of());
        metrics.put("missingEventTypes", definition.expectedEventCodes());
        metrics.put("required", definition.required());
        metrics.put("missingReason", definition.missingReason());
        return ScenarioBuilderPipelineStepResponse.builder()
                .runId(runId)
                .stepKey(definition.stepKey())
                .order(definition.order())
                .title(definition.title())
                .description(definition.description())
                .status(status)
                .colorToken(definition.colorToken())
                .badge(badge)
                .metrics(metrics)
                .expectedEventTypes(definition.expectedEventCodes())
                .actualEventTypes(List.of())
                .missingEventTypes(definition.expectedEventCodes())
                .required(definition.required())
                .missingReason(definition.missingReason())
                .build();
    }

    private ScenarioBuilderPipelineStepResponse toStepResponse(AgentOpsEvaluationRunStep step) {
        Map<String, Object> metrics = jsonService.toMap(step.getMetrics());
        return ScenarioBuilderPipelineStepResponse.builder()
                .id(step.getId())
                .runId(step.getRunId())
                .stepKey(step.getStepKey())
                .order(step.getStepOrder())
                .title(step.getTitle())
                .description(step.getDescription())
                .status(step.getStatus())
                .colorToken(step.getColorToken())
                .badge(step.getBadge())
                .startedAt(step.getStartedAt())
                .finishedAt(step.getFinishedAt())
                .durationMs(step.getDurationMs())
                .metrics(metrics)
                .expectedEventTypes(stringList(metrics.get("expectedEventTypes")))
                .actualEventTypes(stringList(firstNonNull(metrics.get("actualEventTypes"), metrics.get("eventTypes"))))
                .missingEventTypes(stringList(metrics.get("missingEventTypes")))
                .required(booleanValue(metrics.get("required")))
                .missingReason(stringValue(metrics.get("missingReason")))
                .errorMessage(step.getErrorMessage())
                .build();
    }

    private String contextBadge(
            AgentOpsScenarioPipelineMappingService.StepDefinition definition,
            boolean compareWithBaseline,
            PipelineStepContext context
    ) {
        return switch (definition.stepKey()) {
            case "data_preparation" -> context.examplesBadge();
            case "agent_execution" -> context.parallelismBadge();
            case "response_validation" -> context.schemaBadge();
            case "confidence_scoring" -> context.scoringProfileBadge();
            case "baseline_comparison" -> compareWithBaseline ? "Эталон активен" : "Эталон не выбран";
            case "final_verdict" -> context.qualityThresholdBadge();
            default -> definition.required() ? "Обязательный шаг" : "Опциональный шаг";
        };
    }

    private String missingReason(
            AgentOpsScenarioPipelineMappingService.StepDefinition definition,
            boolean success
    ) {
        if (!success && "final_verdict".equals(definition.stepKey())) {
            return "Проверочный запуск завершился с ошибочным статусом.";
        }
        if (!success && "agent_execution".equals(definition.stepKey())) {
            return "Запуск агента завершился без успешного runtime-события.";
        }
        if (!success && "response_validation".equals(definition.stepKey())) {
            return "Ответ агента не был успешно получен.";
        }
        return definition.missingReason();
    }

    private List<String> stringList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .toList();
        }
        if (value instanceof String text && hasText(text)) {
            return List.of(text);
        }
        return List.of();
    }

    private boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        return value != null && Boolean.parseBoolean(value.toString());
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    @SafeVarargs
    private final <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private record RuntimeStep(
            String status,
            String badge,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt,
            Long durationMs,
            Map<String, Object> metrics,
            String errorMessage
    ) {
    }

    public record PipelineStepContext(
            int exampleCount,
            int parallelism,
            String schemaName,
            String scoringProfile,
            String qualityThresholdLabel
    ) {
        public static PipelineStepContext empty() {
            return new PipelineStepContext(0, 0, null, null, null);
        }

        private String examplesBadge() {
            return exampleCount > 0 ? exampleCount + " примеров" : "Датасет не выбран";
        }

        private String parallelismBadge() {
            return parallelism > 1 ? "Параллельно: " + parallelism : "Последовательно";
        }

        private String schemaBadge() {
            return hasText(schemaName) ? "Схема: " + schemaName.trim() : "JSON-схема не выбрана";
        }

        private String scoringProfileBadge() {
            return hasText(scoringProfile) ? "Профиль: " + scoringProfile.trim() : "Профиль оценки по умолчанию";
        }

        private String qualityThresholdBadge() {
            return hasText(qualityThresholdLabel) ? "Порог качества: >= " + qualityThresholdLabel.trim() : "Порог качества не задан";
        }

        private boolean hasText(String value) {
            return value != null && !value.trim().isEmpty();
        }
    }
}
