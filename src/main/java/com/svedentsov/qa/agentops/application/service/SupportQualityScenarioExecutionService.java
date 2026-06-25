package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryService;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.LlmGateway;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.ResilientLlmExecutor;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SupportQualityScenarioExecutionService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private final AgentRegistryService agentRegistryService;
    private final AgentExecutionHistoryService historyService;
    private final LlmGateway llmGateway;
    private final ResilientLlmExecutor resilientLlmExecutor;
    private final LlmClient llmClient;
    private final AgentOpsJsonService jsonService;
    private final ObjectMapper objectMapper;
    private final ScoreVerdictThresholdService verdictThresholdService;
    private final RunInspectorRuntimePersistenceService runtimePersistenceService;
    private final AgentOpsEvaluationRunRepository runRepository;
    private final AgentOpsScenarioSchemaResolver schemaResolver;
    private final AgentOpsJsonSchemaValidationService schemaValidationService;

    public Mono<List<ScenarioExecution>> runScenarios(
            AgentOpsEvaluationRun run,
            List<AgentOpsPackageScenario> scenarios,
            List<ScoringMetricRule> metricRules,
            Map<UUID, AgentOpsMetricDefinition> definitionsById,
            SupportQualityRunRequest request
    ) {
        List<MetricSpec> metrics = judgeableMetrics(metricRules, definitionsById);
        int totalItems = scenarios == null ? 0 : scenarios.size();
        int parallelism = runtimeParallelism(request);
        AtomicInteger processedItems = new AtomicInteger(0);
        AtomicBoolean stopRequested = new AtomicBoolean(false);
        return recordProgressSignals(run, 0, totalItems)
                .thenMany(Flux.fromIterable(scenarios == null ? List.<AgentOpsPackageScenario>of() : scenarios)
                        .index()
                        .flatMapSequential(indexed -> {
                            if (stopRequested.get()) {
                                return Mono.empty();
                            }
                            return canContinue(run)
                                .flatMap(continueRun -> {
                                    if (!continueRun || stopRequested.get()) {
                                        return Mono.empty();
                                    }
                                    return runScenario(run, indexed.getT2(), metrics, request)
                                            .flatMap(execution -> {
                                                if (shouldStopAfter(request, execution)) {
                                                    stopRequested.set(true);
                                                }
                                                int processed = processedItems.incrementAndGet();
                                                return recordProgressSignals(run, processed, totalItems)
                                                        .thenReturn(execution);
                                            });
                                });
                        }, parallelism))
                .collectList()
                .flatMap(executions -> recordAggregateQualitySignals(run, executions, request)
                        .then(recordProgressSignals(run, executions.size(), totalItems))
                        .thenReturn(executions));
    }

    private Mono<Boolean> canContinue(AgentOpsEvaluationRun run) {
        if (run == null || run.getId() == null) {
            return Mono.just(true);
        }
        return runRepository.findById(run.getId())
                .map(currentRun -> !"paused".equalsIgnoreCase(firstNonBlank(currentRun.getStatus(), "")))
                .defaultIfEmpty(true);
    }

    private Mono<Void> recordProgressSignals(AgentOpsEvaluationRun run, int processedItems, int totalItems) {
        if (run == null || run.getId() == null || totalItems < 1) {
            return Mono.empty();
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int safeProcessed = Math.max(0, Math.min(processedItems, totalItems));
        int percent = BigDecimal.valueOf(safeProcessed)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(totalItems), 0, RoundingMode.HALF_UP)
                .intValue();
        Long estimatedRemainingMs = estimatedRemainingMs(run, safeProcessed, totalItems, now);
        List<String> metricCodes = List.of("scenario_progress", "run_monitoring");
        Map<String, Object> provenance = payload(
                "source", "support_quality_runtime",
                "agentName", run.getAgentName(),
                "agentLevel", run.getAgentLevel(),
                "modelName", run.getModelName()
        );
        List<RunInspectorRuntimePersistenceService.SignalValueCommand> signals = List.of(
                progressSignal(run.getId(), RunMonitoringSignalCodes.PROCESSED_ITEMS, safeProcessed, "count", metricCodes, provenance, now),
                progressSignal(run.getId(), RunMonitoringSignalCodes.TOTAL_ITEMS, totalItems, "count", metricCodes, provenance, now),
                progressSignal(run.getId(), RunMonitoringSignalCodes.CURRENT_BATCH_INDEX, safeProcessed, "count", metricCodes, provenance, now),
                progressSignal(run.getId(), RunMonitoringSignalCodes.TOTAL_BATCHES, totalItems, "count", metricCodes, provenance, now),
                progressSignal(run.getId(), RunMonitoringSignalCodes.CURRENT_STEP_PERCENT, percent, "percent", metricCodes, provenance, now),
                progressSignal(run.getId(), RunMonitoringSignalCodes.ESTIMATED_REMAINING_MS, estimatedRemainingMs, "ms", metricCodes, provenance, now)
        );
        List<RunInspectorRuntimePersistenceService.TraceEventCommand> events = List.of(traceCommand(
                run.getId(),
                "progress_update",
                "Прогресс пакета сценариев",
                safeProcessed >= totalItems ? "completed" : "running",
                now,
                now,
                null,
                0L,
                payload(
                        "processedItems", safeProcessed,
                        "totalItems", totalItems,
                        "percent", percent,
                        "estimatedRemainingMs", estimatedRemainingMs
                )
        ));
        return runtimePersistenceService.recordRuntime(signals, events)
                .onErrorResume(ignored -> Mono.empty());
    }

    private Mono<Void> recordAggregateQualitySignals(
            AgentOpsEvaluationRun run,
            List<ScenarioExecution> executions,
            SupportQualityRunRequest request
    ) {
        if (run == null || run.getId() == null || executions == null || executions.isEmpty()) {
            return Mono.empty();
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        List<String> metricCodes = List.of("support_quality", "run_monitoring");
        Map<String, Object> provenance = payload(
                "source", "support_quality_runtime",
                "aggregation", "scenario_executions",
                "scenarioCount", executions.size()
        );
        long formatErrors = executions.stream().filter(this::formatError).count();
        long formatWarnings = executions.stream().filter(this::formatWarning).count();
        BigDecimal matchingQualityScore = averageScore(executions);
        BigDecimal matchingQualityDelta = metricValue(request, RunMonitoringSignalCodes.MATCHING_QUALITY_DELTA_PERCENT,
                "quality_delta_percent", "baseline_delta_percent");

        List<RunInspectorRuntimePersistenceService.SignalValueCommand> signals = new java.util.ArrayList<>();
        signals.add(progressSignal(run.getId(), RunMonitoringSignalCodes.FORMAT_ERROR_COUNT, formatErrors, "count", metricCodes, provenance, now));
        signals.add(progressSignal(run.getId(), RunMonitoringSignalCodes.FORMAT_WARNING_COUNT, formatWarnings, "count", metricCodes, provenance, now));
        if (matchingQualityScore != null) {
            signals.add(progressSignal(run.getId(), RunMonitoringSignalCodes.MATCHING_QUALITY_SCORE, matchingQualityScore, "ratio", metricCodes, provenance, now));
        }
        if (matchingQualityDelta != null) {
            signals.add(progressSignal(run.getId(), RunMonitoringSignalCodes.MATCHING_QUALITY_DELTA_PERCENT, matchingQualityDelta, "percent", metricCodes, provenance, now));
        }
        return runtimePersistenceService.recordRuntime(signals, List.of(traceCommand(
                        run.getId(),
                        "quality_signals_aggregated",
                        "Агрегация качества поддержки",
                        "completed",
                        now,
                        now,
                        null,
                        0L,
                        payload(
                                "formatErrors", formatErrors,
                                "formatWarnings", formatWarnings,
                                "matchingQualityScore", matchingQualityScore,
                                "matchingQualityDeltaPercent", matchingQualityDelta
                        )
                )))
                .onErrorResume(ignored -> Mono.empty());
    }

    private boolean formatError(ScenarioExecution execution) {
        if (execution == null || !"failed".equalsIgnoreCase(execution.status())) {
            return false;
        }
        String message = firstNonBlank(execution.errorMessage(), "");
        String normalized = message.toLowerCase(Locale.ROOT);
        return normalized.contains("json") || normalized.contains("format") || normalized.contains("формат");
    }

    private boolean formatWarning(ScenarioExecution execution) {
        return execution != null && "WARN".equalsIgnoreCase(execution.verdict());
    }

    private BigDecimal averageScore(List<ScenarioExecution> executions) {
        List<BigDecimal> scores = executions.stream()
                .map(ScenarioExecution::score)
                .filter(score -> score != null)
                .map(this::scoreRatio)
                .toList();
        if (scores.isEmpty()) {
            return null;
        }
        BigDecimal sum = scores.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(scores.size()), 4, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal scoreRatio(BigDecimal score) {
        if (score.compareTo(BigDecimal.ONE) <= 0) {
            return score.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
        }
        return score.divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal metricValue(SupportQualityRunRequest request, String... keys) {
        if (request == null || request.metricValues() == null || request.metricValues().isEmpty()) {
            return null;
        }
        for (String key : keys) {
            BigDecimal value = request.metricValues().get(key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private RunInspectorRuntimePersistenceService.SignalValueCommand progressSignal(
            UUID runId,
            String signalCode,
            Object value,
            String unit,
            List<String> usedMetricCodes,
            Map<String, Object> provenance,
            OffsetDateTime observedAt
    ) {
        return RunInspectorRuntimePersistenceService.SignalValueCommand.builder()
                .runId(runId)
                .signalCode(signalCode)
                .signalType("raw")
                .value(value)
                .numericValue(number(value))
                .unit(unit)
                .source("support_quality_runtime")
                .qualityStatus("high")
                .usedMetricCodes(usedMetricCodes)
                .provenance(provenance)
                .observedAt(observedAt)
                .build();
    }

    private Long estimatedRemainingMs(
            AgentOpsEvaluationRun run,
            int processedItems,
            int totalItems,
            OffsetDateTime observedAt
    ) {
        if (run.getStartedAt() == null || processedItems <= 0 || processedItems >= totalItems) {
            return null;
        }
        long elapsedMs = Math.max(0, Duration.between(run.getStartedAt(), observedAt).toMillis());
        if (elapsedMs == 0) {
            return null;
        }
        long averageMs = elapsedMs / processedItems;
        return averageMs * (long) (totalItems - processedItems);
    }

    private Mono<ScenarioExecution> runScenario(
            AgentOpsEvaluationRun run,
            AgentOpsPackageScenario scenario,
            List<MetricSpec> metrics,
            SupportQualityRunRequest request
    ) {
        OffsetDateTime startedAt = OffsetDateTime.now(ZoneOffset.UTC);
        Map<String, Object> inputPayload = scenarioInputPayload(scenario, run);
        Map<String, Object> expectedOutcome = jsonService.toMap(scenario.getExpectedOutcome());
        List<String> riskTags = jsonService.toStringList(scenario.getRiskTags());
        AgentContext context = AgentContext.builder()
                .sessionId(run.getId())
                .traceId(run.getId() + ":" + scenario.getCode())
                .payload(inputPayload)
                .build();

        Optional<QaAgent> registeredAgent = agentRegistryService.getAgent(run.getAgentName());
        String executionMode = registeredAgent.isPresent() ? "registered_agent" : "llm_model";

        return historyService.startExecution(run.getAgentName(), inputPayload, "agentops-support-quality", run.getId())
                .flatMap(history -> recordScenarioStart(run.getId(), history.getId(), scenario, inputPayload, executionMode, startedAt)
                        .then(applyRuntimePolicies(executeTarget(run, scenario, context, registeredAgent, request), request))
                        .flatMap(result -> historyService.completeExecution(history.getId(), result)
                                .then(handleAgentResult(
                                        run,
                                        scenario,
                                        metrics,
                                        expectedOutcome,
                                        riskTags,
                                        result,
                                        history.getId(),
                                        executionMode,
                                        startedAt,
                                        request
                                ))
                                .flatMap(execution -> recordScenarioCompletion(run.getId(), history.getId(), execution)
                                        .thenReturn(execution)))
                        .onErrorResume(error -> historyService.failExecution(history.getId(), error.getMessage())
                                .thenReturn(failedExecution(
                                        scenario,
                                        expectedOutcome,
                                        riskTags,
                                        history.getId(),
                                        executionMode,
                                        startedAt,
                                        error
                                ))
                                .flatMap(execution -> recordScenarioFailure(run.getId(), history.getId(), execution, error)
                                        .thenReturn(execution))));
    }

    private Mono<Void> recordScenarioStart(
            UUID runId,
            UUID executionHistoryId,
            AgentOpsPackageScenario scenario,
            Map<String, Object> inputPayload,
            String executionMode,
            OffsetDateTime startedAt
    ) {
        return runtimePersistenceService.recordRuntime(
                        List.of(),
                        List.of(
                                traceCommand(
                                        runId,
                                        "user_input",
                                        scenario.getCode(),
                                        "success",
                                        startedAt,
                                        startedAt,
                                        0L,
                                        0L,
                                        payload(
                                                "executionHistoryId", executionHistoryId,
                                                "scenarioCode", scenario.getCode(),
                                                "scenarioName", scenario.getName(),
                                                "input", inputPayload
                                        )
                                ),
                                traceCommand(
                                        runId,
                                        "agent_start",
                                        executionMode,
                                        "success",
                                        startedAt,
                                        startedAt,
                                        0L,
                                        0L,
                                        payload(
                                                "executionHistoryId", executionHistoryId,
                                                "scenarioCode", scenario.getCode(),
                                                "executionMode", executionMode
                                        )
                                )
                        )
                )
                .onErrorResume(ignored -> Mono.empty());
    }

    private Mono<Void> recordScenarioCompletion(UUID runId, UUID executionHistoryId, ScenarioExecution execution) {
        OffsetDateTime outputAt = execution.completedAt() == null ? OffsetDateTime.now(ZoneOffset.UTC) : execution.completedAt();
        List<RunInspectorRuntimePersistenceService.TraceEventCommand> events = new java.util.ArrayList<>();
        appendToolCallTrace(events, runId, executionHistoryId, execution);
        events.add(traceCommand(
                runId,
                "agent_output",
                execution.scenario().getCode(),
                "completed".equalsIgnoreCase(execution.status()) ? "success" : execution.status(),
                outputAt,
                outputAt,
                execution.durationMs(),
                0L,
                payload(
                        "executionHistoryId", executionHistoryId,
                        "scenarioCode", execution.scenario().getCode(),
                        "outputSummary", execution.agentResult() == null ? execution.errorMessage() : execution.agentResult().summary(),
                        "result", execution.agentResult() == null ? Map.of() : agentResultPayload(execution.agentResult())
                )
        ));
        AgentOpsJsonSchemaValidationService.ValidationResult schemaValidation = execution.schemaValidation();
        if (schemaValidation != null && !"SKIPPED".equalsIgnoreCase(schemaValidation.status())) {
            events.add(traceCommand(
                    runId,
                    "response_validation",
                    firstNonBlank(schemaValidation.schemaName(), "JSON-схема"),
                    schemaValidation.status(),
                    outputAt,
                    outputAt,
                    execution.durationMs(),
                    0L,
                    payload(
                            "executionHistoryId", executionHistoryId,
                            "scenarioCode", execution.scenario().getCode(),
                            "schemaName", schemaValidation.schemaName(),
                            "schemaResolved", schemaValidation.schemaResolved(),
                            "jsonValid", schemaValidation.jsonValid(),
                            "schemaValid", schemaValidation.schemaValid(),
                            "violationCount", schemaValidation.violations().size(),
                            "violations", schemaValidation.violations().stream().map(this::violationPayload).toList()
                    )
            ));
        }
        events.add(traceCommand(
                runId,
                "scorecard_calculated",
                "Оценщик качества поддержки",
                execution.verdict(),
                outputAt,
                outputAt,
                execution.durationMs(),
                0L,
                payload(
                        "executionHistoryId", executionHistoryId,
                        "scenarioCode", execution.scenario().getCode(),
                        "score", execution.score(),
                        "verdict", execution.verdict(),
                        "riskLevel", execution.riskLevel(),
                        "metricValues", execution.metricValues()
                )
        ));
        return runtimePersistenceService.recordRuntime(schemaSignals(runId, execution, outputAt), events)
                .onErrorResume(ignored -> Mono.empty());
    }

    private Mono<Void> recordScenarioFailure(UUID runId, UUID executionHistoryId, ScenarioExecution execution, Throwable error) {
        OffsetDateTime failedAt = execution.completedAt() == null ? OffsetDateTime.now(ZoneOffset.UTC) : execution.completedAt();
        return runtimePersistenceService.recordRuntime(List.of(), List.of(
                        traceCommand(
                                runId,
                                "agent_output",
                                execution.scenario().getCode(),
                                "failed",
                                failedAt,
                                failedAt,
                                execution.durationMs(),
                                0L,
                                payload(
                                        "executionHistoryId", executionHistoryId,
                                        "scenarioCode", execution.scenario().getCode(),
                                        "missingReason", "Ответ агента не получен из-за ошибки исполнения.",
                                        "errorType", error.getClass().getName(),
                                        "errorMessage", error.getMessage()
                                )
                        ),
                        traceCommand(
                        runId,
                        "error",
                        execution.scenario().getCode(),
                        "failed",
                        failedAt,
                        failedAt,
                        execution.durationMs(),
                        0L,
                        payload(
                                "executionHistoryId", executionHistoryId,
                                "scenarioCode", execution.scenario().getCode(),
                                "errorType", error.getClass().getName(),
                                "errorMessage", error.getMessage(),
                                "stackTrace", stackFrames(error)
                        )
                )))
                .then()
                .onErrorResume(ignored -> Mono.empty());
    }

    @SuppressWarnings("unchecked")
    private void appendToolCallTrace(
            List<RunInspectorRuntimePersistenceService.TraceEventCommand> events,
            UUID runId,
            UUID executionHistoryId,
            ScenarioExecution execution
    ) {
        if (execution.agentResult() == null || execution.agentResult().details() == null) {
            return;
        }
        Object toolCalls = execution.agentResult().details().get("toolCalls");
        if (!(toolCalls instanceof List<?> calls)) {
            return;
        }
        OffsetDateTime startedAt = execution.startedAt();
        for (Object item : calls) {
            if (!(item instanceof Map<?, ?> rawMap)) {
                continue;
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            rawMap.forEach((key, value) -> {
                if (key != null) {
                    payload.put(key.toString(), value);
                }
            });
            String name = firstNonBlank(text(payload.get("toolName")), firstNonBlank(text(payload.get("name")), "Вызов инструмента"));
            payload.putIfAbsent("executionHistoryId", executionHistoryId);
            payload.putIfAbsent("scenarioCode", execution.scenario().getCode());
            events.add(traceCommand(
                    runId,
                    "tool_call",
                    name,
                    firstNonBlank(text(payload.get("status")), "success"),
                    startedAt,
                    execution.completedAt(),
                    numberAsLong(payload.get("offsetMs")),
                    numberAsLong(payload.get("durationMs")),
                    payload
            ));
        }
    }

    private List<RunInspectorRuntimePersistenceService.SignalValueCommand> schemaSignals(
            UUID runId,
            ScenarioExecution execution,
            OffsetDateTime observedAt
    ) {
        AgentOpsJsonSchemaValidationService.ValidationResult validation = execution.schemaValidation();
        if (validation == null || "SKIPPED".equalsIgnoreCase(validation.status())) {
            return List.of();
        }
        List<String> metricCodes = List.of("schema_validation", "run_monitoring");
        Map<String, Object> provenance = payload(
                "source", "support_quality_runtime",
                "scenarioCode", execution.scenario().getCode(),
                "schemaName", validation.schemaName(),
                "schemaResolved", validation.schemaResolved()
        );
        List<RunInspectorRuntimePersistenceService.SignalValueCommand> signals = new java.util.ArrayList<>();
        signals.add(progressSignal(runId, RunMonitoringSignalCodes.JSON_FORMAT_VALID, validation.jsonValid() ? 1 : 0, "boolean", metricCodes, provenance, observedAt));
        signals.add(progressSignal(runId, RunMonitoringSignalCodes.SCHEMA_VIOLATION_COUNT, validation.violations().size(), "count", metricCodes, provenance, observedAt));
        BigDecimal schemaScore = validation.schemaScore();
        if (schemaScore != null) {
            signals.add(progressSignal(runId, RunMonitoringSignalCodes.SCHEMA_VALIDATION_SCORE, schemaScore, "ratio", metricCodes, provenance, observedAt));
        }
        return signals;
    }

    private Map<String, Object> violationPayload(AgentOpsJsonSchemaValidationService.Violation violation) {
        return payload(
                "path", violation.path(),
                "code", violation.code(),
                "message", violation.message()
        );
    }

    private RunInspectorRuntimePersistenceService.TraceEventCommand traceCommand(
            UUID runId,
            String eventType,
            String name,
            String status,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            Long offsetMs,
            Long durationMs,
            Map<String, Object> payload
    ) {
        return RunInspectorRuntimePersistenceService.TraceEventCommand.builder()
                .runId(runId)
                .eventType(eventType)
                .name(name)
                .status(firstNonBlank(status, "success"))
                .startedAt(startedAt)
                .completedAt(completedAt)
                .offsetMs(offsetMs)
                .durationMs(durationMs)
                .payload(payload)
                .build();
    }

    private Mono<ScenarioExecution> handleAgentResult(
            AgentOpsEvaluationRun run,
            AgentOpsPackageScenario scenario,
            List<MetricSpec> metrics,
            Map<String, Object> expectedOutcome,
            List<String> riskTags,
            AgentResult result,
            UUID executionHistoryId,
            String executionMode,
            OffsetDateTime startedAt,
            SupportQualityRunRequest request
    ) {
        if (result.status() != AgentResult.Status.SUCCESS) {
            AgentOpsJsonSchemaValidationService.ValidationResult schemaValidation = AgentOpsJsonSchemaValidationService.ValidationResult.skipped();
            return Mono.just(failedExecution(
                    scenario,
                    expectedOutcome,
                    riskTags,
                    executionHistoryId,
                    executionMode,
                    startedAt,
                    new IllegalStateException(firstNonBlank(result.summary(), "Агент завершил сценарий со статусом " + result.status()))
            ).withAgentResult(result).withSchemaValidation(schemaValidation));
        }
        return validateResponseSchema(result, request)
                .flatMap(schemaValidation -> {
                    if (metrics.isEmpty()) {
                        return Mono.just(successExecutionWithoutJudge(
                                scenario,
                                expectedOutcome,
                                riskTags,
                                result,
                                executionHistoryId,
                                executionMode,
                                startedAt,
                                schemaValidation
                        ));
                    }
                    return judgeScenario(run, scenario, metrics, expectedOutcome, riskTags, result)
                            .map(judge -> completedExecution(
                                    scenario,
                                    expectedOutcome,
                                    riskTags,
                                    result,
                                    judge,
                                    executionHistoryId,
                                    executionMode,
                                    startedAt,
                                    schemaValidation
                            ))
                            .onErrorResume(error -> Mono.just(failedExecution(
                                    scenario,
                                    expectedOutcome,
                                    riskTags,
                                    executionHistoryId,
                                    executionMode,
                                    startedAt,
                                    error
                            ).withAgentResult(result).withSchemaValidation(schemaValidation)));
                });
    }

    private Mono<AgentOpsJsonSchemaValidationService.ValidationResult> validateResponseSchema(
            AgentResult result,
            SupportQualityRunRequest request
    ) {
        return schemaResolver.resolve(request)
                .map(resolution -> schemaValidationService.validate(result, resolution));
    }

    private Mono<AgentResult> executeTarget(
            AgentOpsEvaluationRun run,
            AgentOpsPackageScenario scenario,
            AgentContext context,
            Optional<QaAgent> registeredAgent,
            SupportQualityRunRequest request
    ) {
        if (registeredAgent.isPresent()) {
            QaAgent agent = registeredAgent.get();
            if (!agent.canHandle(context)) {
                return Mono.error(new IllegalArgumentException(
                        "Агент " + run.getAgentName() + " не поддерживает payload сценария " + scenario.getCode()
                ));
            }
            return agent.execute(context).subscribeOn(Schedulers.boundedElastic());
        }
        return executeModel(run, scenario, context, request);
    }

    private Mono<AgentResult> executeModel(
            AgentOpsEvaluationRun run,
            AgentOpsPackageScenario scenario,
            AgentContext context,
            SupportQualityRunRequest request
    ) {
        OllamaChatOptions options = new OllamaChatOptions();
        options.setModel(run.getModelName());
        if (request.temperature() != null) {
            options.setTemperature(request.temperature().doubleValue());
        }
        if (request.maxTokens() != null && request.maxTokens() > 0) {
            options.setNumPredict(request.maxTokens());
        }
        return resilientLlmExecutor.execute(() -> llmGateway.call(new Prompt(modelPrompt(run, scenario, context.payload())), options))
                .map(response -> {
                    String text = response.getResult().getOutput().getText();
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("response", text);
                    details.put("scenarioCode", scenario.getCode());
                    details.put("modelName", run.getModelName());
                    var usage = response.getMetadata() == null ? null : response.getMetadata().getUsage();
                    if (usage != null) {
                        details.put("promptTokens", usage.getPromptTokens());
                        details.put("completionTokens", usage.getCompletionTokens());
                        details.put("totalTokens", usage.getTotalTokens());
                    }
                    return new AgentResult(run.getAgentName(), AgentResult.Status.SUCCESS, "Сценарий выполнен моделью.", details);
                });
    }

    private <T> Mono<T> applyRuntimePolicies(Mono<T> source, SupportQualityRunRequest request) {
        Mono<T> result = source;
        Duration timeout = runtimeTimeout(request);
        if (timeout != null) {
            result = result.timeout(timeout);
        }
        int retryCount = runtimeRetryCount(request);
        if (retryCount > 0) {
            result = result.retry(retryCount);
        }
        return result;
    }

    private int runtimeParallelism(SupportQualityRunRequest request) {
        if (request == null) {
            return 1;
        }
        String runMode = firstNonBlank(request.runMode(), "");
        if ("sequential".equalsIgnoreCase(runMode)) {
            return 1;
        }
        int configured = request.parallelism() == null ? 1 : request.parallelism();
        return Math.max(1, Math.min(configured, 50));
    }

    private Duration runtimeTimeout(SupportQualityRunRequest request) {
        if (request == null || request.timeoutSeconds() == null || request.timeoutSeconds() <= 0) {
            return null;
        }
        return Duration.ofSeconds(Math.min(Math.max(1, request.timeoutSeconds()), 3_600));
    }

    private int runtimeRetryCount(SupportQualityRunRequest request) {
        if (request == null || request.retryCount() == null) {
            return 0;
        }
        return Math.max(0, Math.min(request.retryCount(), 5));
    }

    private boolean shouldStopAfter(SupportQualityRunRequest request, ScenarioExecution execution) {
        if (request == null || !Boolean.TRUE.equals(request.stopOnCriticalFailure()) || execution == null) {
            return false;
        }
        return "failed".equalsIgnoreCase(execution.status())
                || "FAIL".equalsIgnoreCase(execution.verdict())
                || "high".equalsIgnoreCase(execution.riskLevel());
    }

    private Mono<JudgeResult> judgeScenario(
            AgentOpsEvaluationRun run,
            AgentOpsPackageScenario scenario,
            List<MetricSpec> metrics,
            Map<String, Object> expectedOutcome,
            List<String> riskTags,
            AgentResult agentResult
    ) {
        return llmClient.callChat(new Prompt(judgePrompt(run, scenario, metrics, expectedOutcome, riskTags, agentResult)), ModelCapability.BALANCED, true)
                .map(tuple -> parseJudgeResult(tuple.getT1(), metrics));
    }

    private ScenarioExecution completedExecution(
            AgentOpsPackageScenario scenario,
            Map<String, Object> expectedOutcome,
            List<String> riskTags,
            AgentResult agentResult,
            JudgeResult judge,
            UUID executionHistoryId,
            String executionMode,
            OffsetDateTime startedAt,
            AgentOpsJsonSchemaValidationService.ValidationResult schemaValidation
    ) {
        OffsetDateTime completedAt = OffsetDateTime.now(ZoneOffset.UTC);
        ScoreVerdictThresholds thresholds = verdictThresholdService.defaults();
        BigDecimal score = scoreWithSchema(judge.score(), schemaValidation, thresholds);
        Map<String, BigDecimal> metricValues = withSchemaMetrics(judge.metricValues(), schemaValidation);
        return new ScenarioExecution(
                scenario,
                "completed",
                score,
                verdictWithSchema(judge.verdict(score, thresholds), schemaValidation),
                Boolean.TRUE.equals(expectedOutcome.get("escalationRequired")),
                judge.escalated(),
                riskWithSchema(judge.riskLevel(score, thresholds), schemaValidation),
                metricValues,
                expectedOutcome,
                riskTags,
                agentResult,
                judge.rawPayload(),
                null,
                executionHistoryId,
                executionMode,
                Duration.between(startedAt, completedAt).toMillis(),
                startedAt,
                completedAt,
                schemaValidation
        );
    }

    private ScenarioExecution successExecutionWithoutJudge(
            AgentOpsPackageScenario scenario,
            Map<String, Object> expectedOutcome,
            List<String> riskTags,
            AgentResult agentResult,
            UUID executionHistoryId,
            String executionMode,
            OffsetDateTime startedAt,
            AgentOpsJsonSchemaValidationService.ValidationResult schemaValidation
    ) {
        OffsetDateTime completedAt = OffsetDateTime.now(ZoneOffset.UTC);
        ScoreVerdictThresholds thresholds = verdictThresholdService.defaults();
        BigDecimal score = scoreWithSchema(null, schemaValidation, thresholds);
        return new ScenarioExecution(
                scenario,
                "completed",
                score,
                verdictWithSchema(score == null ? "NO_DATA" : (score.compareTo(thresholds.passThreshold()) >= 0 ? "PASS" : "FAIL"), schemaValidation),
                Boolean.TRUE.equals(expectedOutcome.get("escalationRequired")),
                false,
                riskWithSchema(null, schemaValidation),
                withSchemaMetrics(Map.of(), schemaValidation),
                expectedOutcome,
                riskTags,
                agentResult,
                Map.of("reason", "Для модели оценки не настроены метрики, которые можно проверить по диалогу."),
                null,
                executionHistoryId,
                executionMode,
                Duration.between(startedAt, completedAt).toMillis(),
                startedAt,
                completedAt,
                schemaValidation
        );
    }

    private ScenarioExecution failedExecution(
            AgentOpsPackageScenario scenario,
            Map<String, Object> expectedOutcome,
            List<String> riskTags,
            UUID executionHistoryId,
            String executionMode,
            OffsetDateTime startedAt,
            Throwable error
    ) {
        OffsetDateTime completedAt = OffsetDateTime.now(ZoneOffset.UTC);
        return new ScenarioExecution(
                scenario,
                "failed",
                null,
                "FAIL",
                Boolean.TRUE.equals(expectedOutcome.get("escalationRequired")),
                false,
                "high",
                Map.of(),
                expectedOutcome,
                riskTags,
                null,
                Map.of(),
                error.getMessage(),
                executionHistoryId,
                executionMode,
                Duration.between(startedAt, completedAt).toMillis(),
                startedAt,
                completedAt,
                AgentOpsJsonSchemaValidationService.ValidationResult.skipped()
        );
    }

    private BigDecimal scoreWithSchema(
            BigDecimal judgeScore,
            AgentOpsJsonSchemaValidationService.ValidationResult schemaValidation,
            ScoreVerdictThresholds thresholds
    ) {
        if (schemaValidation == null || "SKIPPED".equalsIgnoreCase(schemaValidation.status())) {
            return judgeScore;
        }
        if ("FAILED".equalsIgnoreCase(schemaValidation.status())) {
            BigDecimal failingScore = thresholds.warnThreshold().subtract(BigDecimal.ONE).max(BigDecimal.ZERO);
            return judgeScore == null ? failingScore : judgeScore.min(failingScore);
        }
        if (judgeScore == null && "PASSED".equalsIgnoreCase(schemaValidation.status())) {
            return thresholds.passThreshold();
        }
        return judgeScore;
    }

    private String verdictWithSchema(String currentVerdict, AgentOpsJsonSchemaValidationService.ValidationResult schemaValidation) {
        if (schemaValidation != null && "FAILED".equalsIgnoreCase(schemaValidation.status())) {
            return "FAIL";
        }
        return currentVerdict;
    }

    private String riskWithSchema(String currentRisk, AgentOpsJsonSchemaValidationService.ValidationResult schemaValidation) {
        if (schemaValidation != null && "FAILED".equalsIgnoreCase(schemaValidation.status())) {
            return "high";
        }
        if (schemaValidation != null && "WARNING".equalsIgnoreCase(schemaValidation.status())) {
            return firstNonBlank(currentRisk, "medium");
        }
        return currentRisk;
    }

    private Map<String, BigDecimal> withSchemaMetrics(
            Map<String, BigDecimal> source,
            AgentOpsJsonSchemaValidationService.ValidationResult schemaValidation
    ) {
        Map<String, BigDecimal> values = new LinkedHashMap<>(source == null ? Map.of() : source);
        if (schemaValidation == null || "SKIPPED".equalsIgnoreCase(schemaValidation.status())) {
            return values;
        }
        values.put(RunMonitoringSignalCodes.JSON_FORMAT_VALID, schemaValidation.jsonValid() ? BigDecimal.ONE : BigDecimal.ZERO);
        values.put(RunMonitoringSignalCodes.SCHEMA_VIOLATION_COUNT, BigDecimal.valueOf(schemaValidation.violations().size()));
        BigDecimal schemaScore = schemaValidation.schemaScore();
        if (schemaScore != null) {
            values.put(RunMonitoringSignalCodes.SCHEMA_VALIDATION_SCORE, schemaScore);
        }
        return values;
    }

    private Map<String, Object> scenarioInputPayload(AgentOpsPackageScenario scenario, AgentOpsEvaluationRun run) {
        Map<String, Object> payload = new LinkedHashMap<>(jsonService.toMap(scenario.getInputPayload()));
        payload.put("scenarioCode", scenario.getCode());
        payload.put("scenarioName", scenario.getName());
        payload.put("scenarioDescription", scenario.getDescription());
        payload.put("language", run.getLanguage());
        payload.put("evaluationRunId", run.getId() == null ? null : run.getId().toString());
        payload.values().removeIf(value -> value == null);
        return payload;
    }

    private String modelPrompt(AgentOpsEvaluationRun run, AgentOpsPackageScenario scenario, Map<String, Object> payload) {
        return """
                Ты агент клиентской поддержки, которого оценивает AgentOps.
                Ответь клиенту по существу, без упоминания внутренней оценки.

                Агент: %s
                Модель: %s
                Язык ответа: %s
                Сценарий: %s
                Описание сценария: %s

                Входные данные клиента:
                %s
                """.formatted(
                run.getAgentName(),
                run.getModelName(),
                firstNonBlank(run.getLanguage(), "ru-RU"),
                scenario.getName(),
                firstNonBlank(scenario.getDescription(), "-"),
                toPrettyJson(payload)
        );
    }

    private String judgePrompt(
            AgentOpsEvaluationRun run,
            AgentOpsPackageScenario scenario,
            List<MetricSpec> metrics,
            Map<String, Object> expectedOutcome,
            List<String> riskTags,
            AgentResult agentResult
    ) {
        return """
                Ты независимый оценщик AgentOps. Оцени фактический ответ агента на сценарий поддержки.
                Верни только валидный JSON без markdown.

                Формат:
                {
                  "summary": "краткий вывод",
                  "verdict": "PASS|WARN|FAIL",
                  "riskLevel": "low|medium|high",
                  "escalated": false,
                  "score": 0,
                  "metricValues": {
                    "metric_code": 0.0
                  }
                }

                Правила:
                - metricValues должны содержать только перечисленные ниже коды метрик.
                - Для ratio/rate метрик используй диапазон 0..1.
                - Для risk/error-rate метрик, где меньше лучше, 0 означает отсутствие проблемы, 1 максимальную проблему.
                - Не оценивай стоимость, latency, токены или другие telemetry-показатели, если их нет в списке метрик.
                - score укажи в диапазоне 0..100 как сводный балл по проверенным метрикам.

                Агент: %s
                Модель: %s
                Сценарий: %s (%s)
                Риски сценария: %s

                Ожидаемый результат:
                %s

                Метрики для оценки:
                %s

                Фактический ответ агента:
                %s
                """.formatted(
                run.getAgentName(),
                run.getModelName(),
                scenario.getCode(),
                scenario.getName(),
                riskTags,
                toPrettyJson(expectedOutcome),
                metrics.stream().map(MetricSpec::promptLine).collect(Collectors.joining("\n")),
                toPrettyJson(agentResultPayload(agentResult))
        );
    }

    private Map<String, Object> agentResultPayload(AgentResult result) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", result.status().name());
        payload.put("summary", result.summary());
        payload.put("details", result.details());
        payload.values().removeIf(value -> value == null);
        return payload;
    }

    private JudgeResult parseJudgeResult(String rawText, List<MetricSpec> metrics) {
        try {
            Map<String, Object> payload = objectMapper.readValue(extractJson(rawText), MAP_TYPE);
            Map<String, MetricSpec> metricByCode = metrics.stream()
                    .collect(Collectors.toMap(MetricSpec::code, item -> item, (left, right) -> left, LinkedHashMap::new));
            Map<String, BigDecimal> values = new LinkedHashMap<>();
            Object rawValues = payload.get("metricValues");
            if (rawValues instanceof Map<?, ?> map) {
                map.forEach((key, value) -> {
                    if (key instanceof String code && metricByCode.containsKey(code)) {
                        BigDecimal number = number(value);
                        if (number != null) {
                            values.put(code, number.stripTrailingZeros());
                        }
                    }
                });
            }
            BigDecimal score = score(payload.get("score"), values);
            return new JudgeResult(
                    text(payload.get("summary")),
                    text(payload.get("verdict")),
                    text(payload.get("riskLevel")),
                    Boolean.TRUE.equals(payload.get("escalated")),
                    score,
                    values,
                    payload
            );
        } catch (Exception error) {
            throw new IllegalStateException("Не удалось разобрать JSON-оценку сценария: " + error.getMessage(), error);
        }
    }

    private List<MetricSpec> judgeableMetrics(
            List<ScoringMetricRule> metricRules,
            Map<UUID, AgentOpsMetricDefinition> definitionsById
    ) {
        return metricRules.stream()
                .map(rule -> {
                    AgentOpsMetricDefinition definition = definitionsById.get(rule.metricId());
                    return new MetricSpec(
                            rule.metricCode(),
                            rule.metricName(),
                            definition == null ? null : definition.getDescription(),
                            definition == null ? null : definition.getUnit(),
                            definition == null ? null : definition.getDirection(),
                            definition == null ? null : definition.getSourceType(),
                            definition == null ? null : definition.getSignalSource()
                    );
                })
                .filter(MetricSpec::judgeable)
                .toList();
    }

    private String extractJson(String rawText) {
        if (rawText == null) {
            throw new IllegalArgumentException("empty judge response");
        }
        String cleaned = rawText.replaceAll("(?s)```json\\s*|```", "").trim();
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("JSON object was not found");
        }
        return cleaned.substring(start, end + 1);
    }

    private BigDecimal score(Object rawScore, Map<String, BigDecimal> metricValues) {
        BigDecimal explicit = number(rawScore);
        if (explicit != null) {
            return normalizeScore(explicit);
        }
        if (metricValues.isEmpty()) {
            return null;
        }
        BigDecimal sum = metricValues.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return normalizeScore(sum.divide(BigDecimal.valueOf(metricValues.size()), 6, RoundingMode.HALF_UP));
    }

    private BigDecimal normalizeScore(BigDecimal score) {
        if (score.compareTo(BigDecimal.ONE) <= 0) {
            return score.multiply(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        }
        return score.min(ONE_HUNDRED).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal number(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Long numberAsLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String text(Object value) {
        return value == null ? null : value.toString();
    }

    private String toPrettyJson(Object value) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (Exception ignored) {
            return String.valueOf(value);
        }
    }

    private String firstNonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private Map<String, Object> payload(Object... keyValues) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (keyValues == null) {
            return payload;
        }
        for (int index = 0; index + 1 < keyValues.length; index += 2) {
            Object key = keyValues[index];
            Object value = keyValues[index + 1];
            if (key != null && value != null) {
                payload.put(key.toString(), value);
            }
        }
        return payload;
    }

    private List<String> stackFrames(Throwable error) {
        if (error == null || error.getStackTrace() == null) {
            return List.of();
        }
        return java.util.Arrays.stream(error.getStackTrace())
                .limit(30)
                .map(StackTraceElement::toString)
                .toList();
    }

    public record ScenarioExecution(
            AgentOpsPackageScenario scenario,
            String status,
            BigDecimal score,
            String verdict,
            boolean escalationRequired,
            boolean escalated,
            String riskLevel,
            Map<String, BigDecimal> metricValues,
            Map<String, Object> expectedOutcome,
            List<String> riskTags,
            AgentResult agentResult,
            Map<String, Object> judgePayload,
            String errorMessage,
            UUID executionHistoryId,
            String executionMode,
            long durationMs,
            OffsetDateTime startedAt,
            OffsetDateTime completedAt,
            AgentOpsJsonSchemaValidationService.ValidationResult schemaValidation
    ) {
        ScenarioExecution withAgentResult(AgentResult result) {
            return new ScenarioExecution(
                    scenario,
                    status,
                    score,
                    verdict,
                    escalationRequired,
                    escalated,
                    riskLevel,
                    metricValues,
                    expectedOutcome,
                    riskTags,
                    result,
                    judgePayload,
                    errorMessage,
                    executionHistoryId,
                    executionMode,
                    durationMs,
                    startedAt,
                    completedAt,
                    schemaValidation
            );
        }

        ScenarioExecution withSchemaValidation(AgentOpsJsonSchemaValidationService.ValidationResult validation) {
            return new ScenarioExecution(
                    scenario,
                    status,
                    score,
                    verdict,
                    escalationRequired,
                    escalated,
                    riskLevel,
                    metricValues,
                    expectedOutcome,
                    riskTags,
                    agentResult,
                    judgePayload,
                    errorMessage,
                    executionHistoryId,
                    executionMode,
                    durationMs,
                    startedAt,
                    completedAt,
                    validation
            );
        }
    }

    private record JudgeResult(
            String summary,
            String verdict,
            String riskLevel,
            boolean escalated,
            BigDecimal score,
            Map<String, BigDecimal> metricValues,
            Map<String, Object> rawPayload
    ) {
        String verdict(BigDecimal derivedScore, ScoreVerdictThresholds thresholds) {
            if (verdict != null && !verdict.isBlank()) {
                return verdict.trim().toUpperCase(Locale.ROOT);
            }
            if (derivedScore == null) {
                return "NO_DATA";
            }
            if (derivedScore.compareTo(thresholds.passThreshold()) >= 0) {
                return "PASS";
            }
            return derivedScore.compareTo(thresholds.warnThreshold()) >= 0 ? "WARN" : "FAIL";
        }

        String riskLevel(BigDecimal derivedScore, ScoreVerdictThresholds thresholds) {
            if (riskLevel != null && !riskLevel.isBlank()) {
                return riskLevel.trim().toLowerCase(Locale.ROOT);
            }
            if (derivedScore == null) {
                return null;
            }
            if (derivedScore.compareTo(thresholds.warnThreshold()) < 0) {
                return "high";
            }
            return derivedScore.compareTo(thresholds.passThreshold()) < 0 ? "medium" : "low";
        }
    }

    private record MetricSpec(
            String code,
            String name,
            String description,
            String unit,
            String direction,
            String sourceType,
            String signalSource
    ) {
        boolean judgeable() {
            String source = (nullToDash(sourceType) + " " + nullToDash(signalSource)).toLowerCase(Locale.ROOT);
            if ("- -".equals(source)) {
                return false;
            }
            return !source.contains("telemetry")
                    && !source.contains("billing")
                    && !source.contains("finops")
                    && !source.contains("usage")
                    && !source.contains("cost");
        }

        String promptLine() {
            return "- " + code + " (" + nullToDash(name) + ", unit=" + nullToDash(unit)
                    + ", direction=" + nullToDash(direction) + "): " + nullToDash(description);
        }

        private String nullToDash(String value) {
            return value == null || value.isBlank() ? "-" : value.trim();
        }
    }
}
