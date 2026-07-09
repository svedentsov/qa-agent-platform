package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.RuntimeDiagnosticsRequest;
import com.svedentsov.qa.agentops.api.dto.response.FailureDiagnosticsResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringResponse;
import com.svedentsov.qa.agentops.api.dto.response.RuntimeDiagnosticsResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderPipelineStepResponse;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RuntimeDiagnosticsService {

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static final Pattern DECIMAL_NUMBER = Pattern.compile("[-+]?\\d+(?:[.,]\\d+)?");

    private final RunInspectorService runInspectorService;
    private final RunMonitoringService runMonitoringService;
    private final FailureDiagnosticsService failureDiagnosticsService;
    private final AgentOpsScenarioBuilderService scenarioBuilderService;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final RuntimeDiagnosticsPayloadSanitizer payloadSanitizer;

    @Value("${agentops.scoring.default-pass-threshold:80}")
    private BigDecimal qualityThreshold = BigDecimal.valueOf(80);

    public Mono<RuntimeDiagnosticsResponse> getRuntimeDiagnostics(UUID runId, RuntimeDiagnosticsRequest request) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId обязателен"));
        }
        RuntimeDiagnosticsRequest safeRequest = (request == null ? RuntimeDiagnosticsRequest.defaults() : request).normalized();
        Mono<RunInspectorResponse> inspectorMono = runInspectorService.getRunInspector(
                runId,
                safeRequest.modelVersionId(),
                safeRequest.projectId(),
                null,
                null,
                safeRequest.includeTracePayload()
        );
        Mono<Optional<RunMonitoringResponse>> monitoringMono = runMonitoringService.getSnapshot(
                        runId,
                        safeRequest.modelVersionId(),
                        safeRequest.projectId()
                )
                .map(Optional::of)
                .onErrorReturn(Optional.empty());
        Mono<List<ScenarioBuilderPipelineStepResponse>> stepsMono = scenarioBuilderService.getRunSteps(runId)
                .onErrorReturn(List.of());

        return Mono.zip(inspectorMono, monitoringMono, stepsMono)
                .flatMap(tuple -> {
                    RunInspectorResponse inspector = tuple.getT1();
                    Optional<RunMonitoringResponse> monitoring = tuple.getT2();
                    List<ScenarioBuilderPipelineStepResponse> steps = tuple.getT3();
                    return Mono.zip(
                                    failureDiagnostics(runId, safeRequest, inspector),
                                    comparableScorecards(safeRequest, inspector).collectList()
                            )
                            .map(details -> buildResponse(
                                    runId,
                                    safeRequest,
                                    inspector,
                                    monitoring.orElse(null),
                                    steps,
                                    details.getT1().orElse(null),
                                    details.getT2()
                            ));
                });
    }

    private Mono<Optional<FailureDiagnosticsResponse>> failureDiagnostics(
            UUID runId,
            RuntimeDiagnosticsRequest request,
            RunInspectorResponse inspector
    ) {
        RunInspectorResponse.RunHeaderDto header = inspector == null ? null : inspector.runHeader();
        if (!isFailedStatus(firstNonBlank(header == null ? null : header.status(), header == null ? null : header.verdict()))) {
            return Mono.just(Optional.empty());
        }
        return failureDiagnosticsService.getFailureDiagnostics(
                        runId,
                        request.modelVersionId(),
                        request.projectId(),
                        null,
                        false
                )
                .map(Optional::of)
                .onErrorReturn(Optional.empty());
    }

    private Flux<AgentOpsScorecard> comparableScorecards(RuntimeDiagnosticsRequest request, RunInspectorResponse inspector) {
        RunInspectorResponse.RunHeaderDto header = inspector == null ? null : inspector.runHeader();
        UUID projectId = firstNonNull(
                request == null ? null : request.projectId(),
                header == null ? null : header.projectId()
        );
        UUID modelVersionId = firstNonNull(
                request == null ? null : request.modelVersionId(),
                header == null ? null : header.modelVersionId()
        );
        return scorecardRepository.findRecentComparable(
                projectId,
                modelVersionId,
                header == null ? null : header.agentName(),
                header == null ? null : header.scorecardId(),
                9
        );
    }

    private RuntimeDiagnosticsResponse buildResponse(
            UUID runId,
            RuntimeDiagnosticsRequest request,
            RunInspectorResponse inspector,
            RunMonitoringResponse monitoring,
            List<ScenarioBuilderPipelineStepResponse> scenarioSteps,
            FailureDiagnosticsResponse failure,
            List<AgentOpsScorecard> comparableScorecards
    ) {
        RuntimeDiagnosticsResponse.HeaderDto header = header(runId, request, inspector, monitoring, failure);
        List<RuntimeDiagnosticsResponse.TimelineStepDto> timelineSteps = timelineSteps(header, inspector, monitoring, scenarioSteps);
        List<RuntimeDiagnosticsResponse.EventRowDto> allEvents = eventRows(inspector, request.includeTracePayload());
        RuntimeDiagnosticsResponse.EventPageDto eventPage = eventPage(allEvents, request, monitoring);
        RuntimeDiagnosticsResponse.QualityGateDto qualityGate = qualityGate(inspector);
        RuntimeDiagnosticsResponse.DiagnosticsSummaryDto summary = diagnosticsSummary(inspector, monitoring, scenarioSteps, allEvents, failure);
        RuntimeDiagnosticsResponse.VerdictExplanationDto verdictExplanation = verdictExplanation(header, inspector, failure);
        List<RuntimeDiagnosticsResponse.BaselineDeltaDto> baselineDeltas = baselineDeltas(request, inspector, comparableScorecards);
        RuntimeDiagnosticsResponse.InsightsDto insights = insights(header, inspector, monitoring, scenarioSteps, allEvents, failure, baselineDeltas);
        RuntimeDiagnosticsResponse.ActionsDto actions = actions(runId, request, header);
        RuntimeDiagnosticsResponse.RightRailDto rightRail = RuntimeDiagnosticsResponse.RightRailDto.builder()
                .finalVerdict(finalVerdict(header, verdictExplanation))
                .qualityScore(qualityScore(qualityGate.score(), qualityGate.threshold()))
                .triggeredRules(limit(qualityGate.triggeredRules(), 6))
                .diagnosticsSummary(summary)
                .rootCause(insights.rootCause())
                .anomalies(limit(insights.anomalies(), 5))
                .recommendations(limit(insights.recommendations(), 5))
                .baselineDeltas(limit(baselineDeltas, 4))
                .primaryActions(actions.primary())
                .build();

        return RuntimeDiagnosticsResponse.builder()
                .header(header)
                .breadcrumbs(breadcrumbs(runId))
                .tabs(tabs(runId, request, inspector, eventPage))
                .planFact(planFact(timelineSteps))
                .kpis(kpis(inspector, monitoring, scenarioSteps, allEvents, qualityGate))
                .events(eventPage)
                .qualityGate(qualityGate)
                .verdictExplanation(verdictExplanation)
                .diagnosticsSummary(summary)
                .charts(charts(inspector, allEvents, comparableScorecards))
                .insights(insights)
                .rightRail(rightRail)
                .actions(actions)
                .pageState(pageState(runId, request, header, monitoring, summary))
                .build();
    }

    private RuntimeDiagnosticsResponse.HeaderDto header(
            UUID runId,
            RuntimeDiagnosticsRequest request,
            RunInspectorResponse inspector,
            RunMonitoringResponse monitoring,
            FailureDiagnosticsResponse failure
    ) {
        RunInspectorResponse.RunHeaderDto inspectorHeader = inspector == null ? null : inspector.runHeader();
        RunMonitoringResponse.HeaderDto monitoringHeader = monitoring == null ? null : monitoring.header();
        FailureDiagnosticsResponse.HeaderDto failureHeader = failure == null ? null : failure.header();
        String status = firstNonBlank(
                monitoringHeader == null ? null : monitoringHeader.status(),
                inspectorHeader == null ? null : inspectorHeader.status(),
                failureHeader == null ? null : failureHeader.status()
        );
        String verdict = firstNonBlank(
                inspectorHeader == null ? null : inspectorHeader.verdict(),
                failureHeader == null ? null : failureHeader.verdict(),
                status
        );
        OffsetDateTime startedAt = firstNonNull(
                monitoringHeader == null ? null : monitoringHeader.startedAt(),
                inspectorHeader == null ? null : inspectorHeader.startedAt(),
                failureHeader == null ? null : failureHeader.startedAt()
        );
        Long durationMs = firstNonNull(
                inspectorHeader == null ? null : inspectorHeader.durationMs(),
                failureHeader == null ? null : failureHeader.durationMs(),
                monitoringDuration(monitoringHeader)
        );
        OffsetDateTime finishedAt = isLive(status)
                ? null
                : startedAt == null || durationMs == null ? null : startedAt.plus(Duration.ofMillis(durationMs));
        String scenarioName = firstNonBlank(
                inspectorHeader == null ? null : inspectorHeader.scenario(),
                failureHeader == null ? null : failureHeader.scenario(),
                monitoringHeader == null ? null : monitoringHeader.title()
        );
        return RuntimeDiagnosticsResponse.HeaderDto.builder()
                .runId(runId)
                .runDisplayName("Запуск #" + compactId(runId))
                .scenarioId(scenarioId(inspector))
                .scenarioName(scenarioName)
                .projectId(firstNonNull(request.projectId(), inspectorHeader == null ? null : inspectorHeader.projectId(), failureHeader == null ? null : failureHeader.projectId()))
                .environment(firstNonBlank(inspectorHeader == null ? null : inspectorHeader.environment(), failureHeader == null ? null : failureHeader.environment()))
                .agentVersion(firstNonBlank(
                        inspectorHeader == null || inspectorHeader.modelVersionId() == null ? null : inspectorHeader.modelVersionId().toString(),
                        failureHeader == null || failureHeader.modelVersionId() == null ? null : failureHeader.modelVersionId().toString(),
                        request.modelVersionId() == null ? null : request.modelVersionId().toString()
                ))
                .agentName(firstNonBlank(inspectorHeader == null ? null : inspectorHeader.agentName(), failureHeader == null ? null : failureHeader.agentName()))
                .status(firstNonBlank(status, "unknown"))
                .statusLabel(statusLabel(status))
                .verdict(firstNonBlank(verdict, "unknown"))
                .verdictLabel(verdictLabel(verdict))
                .startedAt(startedAt)
                .finishedAt(finishedAt)
                .durationMs(durationMs)
                .durationText(formatDuration(durationMs))
                .triggeredBy(failureHeader == null ? null : failureHeader.triggeredBy())
                .modelName(firstNonBlank(inspectorHeader == null ? null : inspectorHeader.modelName(), failureHeader == null ? null : failureHeader.modelName()))
                .modelVersion(firstNonBlank(
                        inspectorHeader == null || inspectorHeader.modelVersionId() == null ? null : inspectorHeader.modelVersionId().toString(),
                        failureHeader == null || failureHeader.modelVersionId() == null ? null : failureHeader.modelVersionId().toString(),
                        request.modelVersionId() == null ? null : request.modelVersionId().toString()
                ))
                .baselineRunId(request.baselineRunId())
                .live(isLive(status))
                .build();
    }

    private List<RuntimeDiagnosticsResponse.BreadcrumbDto> breadcrumbs(UUID runId) {
        return List.of(
                breadcrumb("Тестирование AI-агентов", "/ai-agent-testing", false),
                breadcrumb("Прогоны", "/ai-agent-testing", false),
                breadcrumb("Запуск #" + compactId(runId), "/ai-agent-testing/runs/" + runId, false),
                breadcrumb("Диагностика", null, true)
        );
    }

    private RuntimeDiagnosticsResponse.BreadcrumbDto breadcrumb(String label, String path, boolean current) {
        return RuntimeDiagnosticsResponse.BreadcrumbDto.builder()
                .label(label)
                .path(path)
                .current(current)
                .build();
    }

    private List<RuntimeDiagnosticsResponse.TabDto> tabs(
            UUID runId,
            RuntimeDiagnosticsRequest request,
            RunInspectorResponse inspector,
            RuntimeDiagnosticsResponse.EventPageDto eventPage
    ) {
        String query = query(request.modelVersionId(), request.projectId());
        String pathQuery = pathQuery(request.modelVersionId(), request.projectId());
        return List.of(
                tab("overview", "Обзор", "/ai-agent-testing/runs/" + runId + "/diagnostics", true, true, null),
                tab("events", "События", "#events", false, true, (int) eventPage.pagination().totalElements()),
                tab("traces", "Трассы", "/agentops/run-inspector?runId=" + runId + query, false, true, size(inspector == null ? null : inspector.traceEvents())),
                tab("metrics", "Метрики", "#kpis", false, true, size(inspector == null ? null : inspector.metricsImpact())),
                tab("quality", "Качество", "#quality", false, true, size(inspector == null ? null : inspector.triggeredChecks())),
                tab("contracts", "Контракты", "#contracts", false, false, null),
                tab("artifacts", "Артефакты", "/agentops/evidence-trace?runId=" + runId + query, false, true, size(inspector == null ? null : inspector.evidence())),
                tab("logs", "Логи", "/agentops/runs/" + runId + "/failure-diagnostics" + pathQuery, false, true, null),
                tab("comparison", "Сравнение", "/ai-agent-testing/compare?rightRunId=" + runId, false, request.baselineRunId() != null, null),
                tab("configuration", "Конфигурация", "/agentops/runs/" + runId + "/review" + pathQuery, false, true, null)
        );
    }

    private RuntimeDiagnosticsResponse.TabDto tab(String key, String label, String route, boolean active, boolean enabled, Integer badgeCount) {
        return RuntimeDiagnosticsResponse.TabDto.builder()
                .key(key)
                .label(label)
                .targetRoute(route)
                .active(active)
                .enabled(enabled)
                .badgeCount(badgeCount)
                .build();
    }

    private RuntimeDiagnosticsResponse.PlanFactDto planFact(List<RuntimeDiagnosticsResponse.TimelineStepDto> steps) {
        long maxPositive = steps.stream()
                .map(RuntimeDiagnosticsResponse.TimelineStepDto::deviationMs)
                .filter(Objects::nonNull)
                .filter(value -> value > 0)
                .max(Long::compareTo)
                .orElse(0L);
        long maxNegative = steps.stream()
                .map(RuntimeDiagnosticsResponse.TimelineStepDto::deviationMs)
                .filter(Objects::nonNull)
                .filter(value -> value < 0)
                .min(Long::compareTo)
                .orElse(0L);
        return RuntimeDiagnosticsResponse.PlanFactDto.builder()
                .steps(steps)
                .legend(List.of(
                        legend("success", "Выполнено успешно", "success"),
                        legend("warning", "С предупреждениями", "warning"),
                        legend("error", "Ошибка", "danger"),
                        legend("missing", "Не применимо", "neutral")
                ))
                .expandable(steps.size() > 6)
                .expanded(false)
                .maxPositiveDeviationMs(maxPositive)
                .maxNegativeDeviationMs(maxNegative)
                .build();
    }

    private RuntimeDiagnosticsResponse.LegendItemDto legend(String key, String label, String tone) {
        return RuntimeDiagnosticsResponse.LegendItemDto.builder()
                .key(key)
                .label(label)
                .tone(tone)
                .build();
    }

    private List<RuntimeDiagnosticsResponse.TimelineStepDto> timelineSteps(
            RuntimeDiagnosticsResponse.HeaderDto header,
            RunInspectorResponse inspector,
            RunMonitoringResponse monitoring,
            List<ScenarioBuilderPipelineStepResponse> scenarioSteps
    ) {
        List<ScenarioBuilderPipelineStepResponse> safeSteps = scenarioSteps == null ? List.of() : scenarioSteps;
        if (!safeSteps.isEmpty()) {
            return scenarioTimeline(header, inspector, safeSteps);
        }
        if (monitoring != null && monitoring.timeline() != null && monitoring.timeline().steps() != null && !monitoring.timeline().steps().isEmpty()) {
            return monitoring.timeline().steps().stream()
                    .sorted(Comparator.comparing(RunMonitoringResponse.PipelineStepDto::order, Comparator.nullsLast(Integer::compareTo)))
                    .map(step -> timelineStepFromMonitoring(header, step))
                    .toList();
        }
        List<RunInspectorResponse.TraceEventDto> traceEvents = inspector == null || inspector.traceEvents() == null
                ? List.of()
                : inspector.traceEvents();
        OffsetDateTime traceBase = firstNonNull(header.startedAt(), earliestEventStart(traceEvents));
        return traceEvents.stream()
                .limit(7)
                .map(event -> timelineStepFromTrace(header, event, traceEvents.indexOf(event) + 1, traceBase))
                .toList();
    }

    private List<RuntimeDiagnosticsResponse.TimelineStepDto> scenarioTimeline(
            RuntimeDiagnosticsResponse.HeaderDto header,
            RunInspectorResponse inspector,
            List<ScenarioBuilderPipelineStepResponse> scenarioSteps
    ) {
        List<RunInspectorResponse.TraceEventDto> traceEvents = inspector == null || inspector.traceEvents() == null
                ? List.of()
                : inspector.traceEvents();
        int stepCount = Math.max(1, scenarioSteps.size());
        long budget = header.durationMs() == null ? 500L : Math.max(100L, header.durationMs() / stepCount);
        OffsetDateTime base = firstNonNull(header.startedAt(), earliestStepStart(scenarioSteps), earliestEventStart(traceEvents));
        return scenarioSteps.stream()
                .sorted(Comparator.comparingInt(ScenarioBuilderPipelineStepResponse::order))
                .map(step -> {
                    OffsetDateTime plannedAt = base == null ? null : base.plus(Duration.ofMillis(Math.max(0, (long) (step.order() - 1) * budget)));
                    OffsetDateTime actualAt = firstNonNull(step.startedAt(), firstMatchingEventTime(traceEvents, step.expectedEventTypes()));
                    Long actualDuration = firstNonNull(step.durationMs(), durationBetween(step.startedAt(), step.finishedAt()));
                    Long deviation = actualAt == null || plannedAt == null ? null : Duration.between(plannedAt, actualAt).toMillis();
                    String status = timelineStatus(step.status(), step.missingEventTypes(), step.errorMessage());
                    return RuntimeDiagnosticsResponse.TimelineStepDto.builder()
                            .stepKey(firstNonBlank(step.stepKey(), "step-" + step.order()))
                            .title(firstNonBlank(step.title(), "Шаг " + step.order()))
                            .order(step.order())
                            .plannedLabel(timeLabel(plannedAt))
                            .actualLabel(actualAt == null ? "-" : timeLabel(actualAt))
                            .plannedAt(plannedAt)
                            .actualAt(actualAt)
                            .plannedDurationMs(budget)
                            .actualDurationMs(actualDuration)
                            .deviationMs(deviation)
                            .deviationText(deviationText(deviation, actualAt == null))
                            .status(status)
                            .severity(toneForTimelineStatus(status, deviation))
                            .blocking(step.required())
                            .evidenceId(null)
                            .expectedEventTypes(safeList(step.expectedEventTypes()))
                            .actualEventTypes(safeList(step.actualEventTypes()))
                            .missingEventTypes(safeList(step.missingEventTypes()))
                            .eventFilter(eventFilter(null, firstListValue(step.expectedEventTypes()), null, null))
                            .inspectorPath(runInspectorPath(header.runId(), null, null))
                            .build();
                })
                .toList();
    }

    private RuntimeDiagnosticsResponse.TimelineStepDto timelineStepFromMonitoring(
            RuntimeDiagnosticsResponse.HeaderDto header,
            RunMonitoringResponse.PipelineStepDto step
    ) {
        OffsetDateTime base = firstNonNull(header.startedAt(), step.startedAt());
        long budget = Math.max(100L, firstNonNull(step.durationMs(), 500L));
        OffsetDateTime plannedAt = base == null ? null : base.plus(Duration.ofMillis(Math.max(0, (long) Math.max(0, firstNonNull(step.order(), 1) - 1) * budget)));
        OffsetDateTime actualAt = step.startedAt();
        Long deviation = actualAt == null || plannedAt == null ? null : Duration.between(plannedAt, actualAt).toMillis();
        String status = timelineStatus(step.status(), List.of(), null);
        return RuntimeDiagnosticsResponse.TimelineStepDto.builder()
                .stepKey(firstNonBlank(step.id(), "step-" + firstNonNull(step.order(), 1)))
                .title(firstNonBlank(step.title(), "Шаг " + firstNonNull(step.order(), 1)))
                .order(firstNonNull(step.order(), 1))
                .plannedLabel(timeLabel(plannedAt))
                .actualLabel(actualAt == null ? "-" : timeLabel(actualAt))
                .plannedAt(plannedAt)
                .actualAt(actualAt)
                .plannedDurationMs(budget)
                .actualDurationMs(step.durationMs())
                .deviationMs(deviation)
                .deviationText(deviationText(deviation, actualAt == null))
                .status(status)
                .severity(toneForTimelineStatus(status, deviation))
                .blocking(step.blocked())
                .expectedEventTypes(List.of())
                .actualEventTypes(List.of())
                .missingEventTypes(List.of())
                .eventFilter(eventFilter(null, null, null, step.title()))
                .inspectorPath(runInspectorPath(header.runId(), null, null))
                .build();
    }

    private RuntimeDiagnosticsResponse.TimelineStepDto timelineStepFromTrace(
            RuntimeDiagnosticsResponse.HeaderDto header,
            RunInspectorResponse.TraceEventDto event,
            int order,
            OffsetDateTime traceBase
    ) {
        OffsetDateTime base = firstNonNull(header.startedAt(), traceBase);
        OffsetDateTime plannedAt = base == null ? null : base.plus(Duration.ofMillis(event.offsetMs() == null ? (long) (order - 1) * 500L : event.offsetMs()));
        OffsetDateTime actualAt = event.startedAt();
        Long deviation = actualAt == null || plannedAt == null ? null : Duration.between(plannedAt, actualAt).toMillis();
        String status = timelineStatus(event.status(), List.of(), event.errorType());
        return RuntimeDiagnosticsResponse.TimelineStepDto.builder()
                .stepKey(firstNonBlank(event.eventType(), "event-" + order))
                .title(firstNonBlank(event.name(), event.eventType(), "Событие " + order))
                .order(order)
                .plannedLabel(timeLabel(plannedAt))
                .actualLabel(actualAt == null ? "-" : timeLabel(actualAt))
                .plannedAt(plannedAt)
                .actualAt(actualAt)
                .plannedDurationMs(event.durationMs())
                .actualDurationMs(event.durationMs())
                .deviationMs(deviation)
                .deviationText(deviationText(deviation, actualAt == null))
                .status(status)
                .severity(toneForTimelineStatus(status, deviation))
                .blocking(isFailedStatus(event.status()))
                .expectedEventTypes(List.of(event.eventType()))
                .actualEventTypes(List.of(event.eventType()))
                .missingEventTypes(List.of())
                .eventFilter(eventFilter(null, event.eventType(), payloadStatus(event.status(), event.errorType()), null))
                .inspectorPath(runInspectorPath(header.runId(), event.traceId(), event.spanId()))
                .build();
    }

    private RuntimeDiagnosticsResponse.KpiGridDto kpis(
            RunInspectorResponse inspector,
            RunMonitoringResponse monitoring,
            List<ScenarioBuilderPipelineStepResponse> scenarioSteps,
            List<RuntimeDiagnosticsResponse.EventRowDto> events,
            RuntimeDiagnosticsResponse.QualityGateDto qualityGate
    ) {
        RunInspectorResponse.RunHeaderDto header = inspector == null ? null : inspector.runHeader();
        List<RunInspectorResponse.TraceEventDto> traceEvents = inspector == null || inspector.traceEvents() == null
                ? List.of()
                : inspector.traceEvents();
        List<Long> latencies = traceEvents.stream()
                .map(RunInspectorResponse.TraceEventDto::durationMs)
                .filter(Objects::nonNull)
                .filter(value -> value >= 0)
                .sorted()
                .toList();
        int missingEvents = missingEventCount(scenarioSteps) + size(inspector == null ? null : inspector.missingSignals());
        int errors = (int) events.stream().filter(event -> "ERROR".equalsIgnoreCase(event.payloadStatus())).count();
        int warnings = (int) events.stream().filter(event -> "WARN".equalsIgnoreCase(event.payloadStatus())).count();
        int rejected = (int) events.stream().filter(event -> containsAny(event.eventType(), "reject", "invalid", "schema")).count();
        int successfulSteps = (int) events.stream().filter(event -> "OK".equalsIgnoreCase(event.payloadStatus())).count();
        int signalsTotal = size(inspector == null ? null : inspector.rawSignals()) + size(inspector == null ? null : inspector.derivedSignals());
        BigDecimal completeness = traceCompleteness(monitoring, scenarioSteps, traceEvents);
        BigDecimal traceCompletenessThreshold = thresholdFromChecks(inspector, "trace", "трасс", "completeness", "полнота");
        ThresholdHint latencyThresholdHint = thresholdHintFromChecks(inspector, "p95", "latency", "задерж");
        Long latencyP95ThresholdMs = durationThresholdMs(latencyThresholdHint);
        Long p95Latency = percentile(latencies, 95);
        BigDecimal costBudget = thresholdFromChecks(inspector, "cost", "budget", "стоим", "бюджет");
        BigDecimal cost = header == null ? null : header.costUsd();

        List<RuntimeDiagnosticsResponse.KpiCardDto> cards = List.of(
                kpi("traceCompleteness", "Полнота трассы", formatPercent(completeness), null, expectedAtLeast(traceCompletenessThreshold, "%"), thresholdText(traceCompletenessThreshold, "≥ ", "%"), thresholdStatus(completeness, traceCompletenessThreshold, true, "neutral"), "Activity", completeness, traceCompletenessThreshold),
                kpi("missingEvents", "Отсутствующие события", String.valueOf(missingEvents), null, "Ожидалось: 0", "0", missingEvents == 0 ? "success" : "warning", "CircleDashed", BigDecimal.valueOf(missingEvents), BigDecimal.ZERO),
                kpi("schemaValidation", "Валидация схемы", schemaStatus(inspector), null, "Ошибок: " + rejected, "Ошибок: 0", rejected == 0 ? "success" : "warning", "FileCheck2", BigDecimal.valueOf(rejected), BigDecimal.ZERO),
                kpi("contractValidation", "Проверка контракта", contractStatus(inspector), null, "Нарушений: " + blockingViolations(inspector), "Нарушений: 0", blockingViolations(inspector) == 0 ? "success" : "danger", "ShieldCheck", BigDecimal.valueOf(blockingViolations(inspector)), BigDecimal.ZERO),
                kpi("latencyPercentiles", "P50 / P95 / P99", latencyTriplet(latencies), null, latencyP95ThresholdMs == null ? null : "P95: " + formatDuration(latencyP95ThresholdMs), latencyP95ThresholdMs == null ? null : "P95 ≤ " + formatDuration(latencyP95ThresholdMs), latencyThresholdStatus(p95Latency, latencyP95ThresholdMs), "Timer", p95Latency == null ? null : BigDecimal.valueOf(p95Latency), latencyP95ThresholdMs == null ? null : BigDecimal.valueOf(latencyP95ThresholdMs)),
                kpi("tokensTotal", "Токены всего", formatInteger(header == null ? null : header.totalTokens()), null, tokensSecondary(header), null, "success", "Coins", BigDecimal.valueOf(firstNonNull(header == null ? null : header.totalTokens(), 0)), null),
                kpi("cost", "Стоимость", formatCost(cost), null, costBudget == null ? null : "Бюджет: $" + formatDecimal(costBudget, 4), costBudget == null ? null : "$" + formatDecimal(costBudget, 4), thresholdStatus(cost, costBudget, false, "neutral"), "BadgeDollarSign", cost, costBudget),
                kpi("retries", "Повторы", String.valueOf(retryCount(traceEvents, header)), null, "Всего попыток: " + Math.max(1, retryCount(traceEvents, header) + 1), null, retryCount(traceEvents, header) == 0 ? "success" : "warning", "RotateCcw", BigDecimal.valueOf(retryCount(traceEvents, header)), null),
                kpi("errors", "Ошибки", String.valueOf(errors), null, "Критические: " + blockingViolations(inspector), "0", errors == 0 ? "success" : "danger", "CircleX", BigDecimal.valueOf(errors), BigDecimal.ZERO),
                kpi("warnings", "Предупреждения", String.valueOf(warnings), null, "Новые: " + warnings, "0", warnings == 0 ? "success" : "warning", "TriangleAlert", BigDecimal.valueOf(warnings), BigDecimal.ZERO),
                kpi("rejectedEvents", "Отклоненные события", String.valueOf(rejected), null, "Schema/quality rejects", "0", rejected == 0 ? "success" : "warning", "Ban", BigDecimal.valueOf(rejected), BigDecimal.ZERO),
                kpi("avgLatency", "Средняя задержка", formatDuration(avgLatency(latencies)), null, null, null, "neutral", "Clock3", BigDecimal.valueOf(firstNonNull(avgLatency(latencies), 0L)), null),
                kpi("maxLatency", "Макс. задержка", formatDuration(latencies.isEmpty() ? null : latencies.getLast()), null, null, null, "neutral", "Gauge", BigDecimal.valueOf(latencies.isEmpty() ? 0L : latencies.getLast()), null),
                kpi("successfulSteps", "Успешные шаги", successfulSteps + " / " + Math.max(successfulSteps, events.size()), null, events.isEmpty() ? null : formatPercent(percent(successfulSteps, events.size())), null, errors == 0 ? "success" : "warning", "Footprints", BigDecimal.valueOf(successfulSteps), null),
                kpi("rulesPassed", "Пройдено правил", qualityGate.rulesPassed() + " / " + qualityGate.rulesTotal(), null, formatPercent(percent(qualityGate.rulesPassed(), Math.max(qualityGate.rulesTotal(), 1))), null, qualityGate.blockingViolations() == 0 ? "success" : "danger", "ListChecks", BigDecimal.valueOf(qualityGate.rulesPassed()), null),
                kpi("signalsTotal", "Сигналы всего", formatInteger(signalsTotal), null, "Уникальных: " + signalsTotal, null, "neutral", "Radio", BigDecimal.valueOf(signalsTotal), null)
        );
        return RuntimeDiagnosticsResponse.KpiGridDto.builder()
                .cards(cards)
                .columnsDesktop(4)
                .columnsTablet(3)
                .columnsMobile(1)
                .build();
    }

    private RuntimeDiagnosticsResponse.KpiCardDto kpi(
            String key,
            String title,
            String value,
            String unit,
            String subtitle,
            String expectedText,
            String status,
            String icon,
            BigDecimal numericValue,
            BigDecimal threshold
    ) {
        return RuntimeDiagnosticsResponse.KpiCardDto.builder()
                .key(key)
                .title(title)
                .value(value)
                .unit(unit)
                .subtitle(subtitle)
                .expectedText(expectedText)
                .status(status)
                .severity(status)
                .icon(icon)
                .numericValue(numericValue)
                .threshold(threshold)
                .trend(null)
                .eventFilter(kpiEventFilter(key))
                .baselineDelta(null)
                .build();
    }

    private RuntimeDiagnosticsResponse.EventPageDto eventPage(
            List<RuntimeDiagnosticsResponse.EventRowDto> allEvents,
            RuntimeDiagnosticsRequest request,
            RunMonitoringResponse monitoring
    ) {
        List<RuntimeDiagnosticsResponse.EventRowDto> filtered = allEvents.stream()
                .filter(event -> matchesFilter(event.source(), request.eventSource()))
                .filter(event -> matchesFilter(event.eventType(), request.eventType()))
                .filter(event -> matchesFilter(event.payloadStatus(), request.eventStatus()))
                .filter(event -> matchesSearch(event, request.search()))
                .sorted(eventComparator(request.sort()))
                .toList();
        int page = firstNonNull(request.page(), 0);
        int size = firstNonNull(request.size(), 50);
        int from = Math.min(filtered.size(), page * size);
        int to = Math.min(filtered.size(), from + size);
        List<RuntimeDiagnosticsResponse.EventRowDto> rows = filtered.subList(from, to);
        int totalPages = filtered.isEmpty() ? 0 : (int) Math.ceil(filtered.size() / (double) size);
        return RuntimeDiagnosticsResponse.EventPageDto.builder()
                .rows(rows)
                .filters(filters(allEvents, request))
                .pagination(RuntimeDiagnosticsResponse.PaginationDto.builder()
                        .page(page)
                        .size(size)
                        .totalElements(filtered.size())
                        .totalPages(totalPages)
                        .first(page == 0)
                        .last(page + 1 >= totalPages)
                        .build())
                .columns(eventColumns())
                .autoRefreshEnabled(monitoring != null && monitoring.pageState() != null && monitoring.pageState().streamRecommended())
                .lastUpdatedAt(monitoring == null || monitoring.pageState() == null
                        ? latestEventTime(allEvents)
                        : monitoring.pageState().generatedAt())
                .build();
    }

    private List<RuntimeDiagnosticsResponse.EventRowDto> eventRows(RunInspectorResponse inspector, boolean includePayload) {
        if (inspector == null || inspector.traceEvents() == null) {
            return List.of();
        }
        return inspector.traceEvents().stream()
                .sorted(Comparator.comparing(
                        event -> firstNonNull(event.startedAt(), OffsetDateTime.MIN),
                        Comparator.nullsLast(Comparator.naturalOrder())
                ))
                .map(event -> eventRow(event, includePayload))
                .toList();
    }

    private RuntimeDiagnosticsResponse.EventRowDto eventRow(RunInspectorResponse.TraceEventDto event, boolean includePayload) {
        String source = firstNonBlank(event.agentName(), event.provider(), event.spanKind(), "runtime");
        String payloadStatus = payloadStatus(event.status(), event.errorType());
        RuntimeDiagnosticsPayloadSanitizer.SanitizedPayload sanitizedPayload = includePayload
                ? payloadSanitizer.sanitize(event.payload())
                : new RuntimeDiagnosticsPayloadSanitizer.SanitizedPayload(Map.of(), List.of());
        List<String> tags = new ArrayList<>();
        addIfPresent(tags, event.spanKind());
        addIfPresent(tags, event.toolName());
        addIfPresent(tags, event.modelName());
        return RuntimeDiagnosticsResponse.EventRowDto.builder()
                .id(firstNonBlank(event.id() == null ? null : event.id().toString(), eventKey(event)))
                .occurredAt(event.startedAt())
                .timeText(timeLabel(event.startedAt()))
                .stepTitle(firstNonBlank(event.name(), event.eventType(), "-"))
                .source(source)
                .eventType(firstNonBlank(event.eventType(), "-"))
                .payloadStatus(payloadStatus)
                .payloadStatusLabel(payloadStatusLabel(payloadStatus))
                .payloadSummary(payloadSummary(event))
                .evidenceLinks(evidenceLinks(event))
                .tags(tags)
                .severity(toneForStatus(payloadStatus))
                .expandable(includePayload && event.payload() != null && !event.payload().isEmpty())
                .traceId(event.traceId())
                .spanId(event.spanId())
                .parentSpanId(event.parentSpanId())
                .inspectorPath(runInspectorPath(null, event.traceId(), event.spanId()))
                .maskedPayload(!sanitizedPayload.redactedFields().isEmpty())
                .redactedFields(sanitizedPayload.redactedFields())
                .payload(sanitizedPayload.payload())
                .build();
    }

    private OffsetDateTime latestEventTime(List<RuntimeDiagnosticsResponse.EventRowDto> events) {
        if (events == null || events.isEmpty()) {
            return null;
        }
        return events.stream()
                .map(RuntimeDiagnosticsResponse.EventRowDto::occurredAt)
                .filter(Objects::nonNull)
                .max(OffsetDateTime::compareTo)
                .orElse(null);
    }

    private RuntimeDiagnosticsResponse.EventFiltersDto filters(List<RuntimeDiagnosticsResponse.EventRowDto> rows, RuntimeDiagnosticsRequest request) {
        return RuntimeDiagnosticsResponse.EventFiltersDto.builder()
                .eventSource(request.eventSource())
                .eventType(request.eventType())
                .eventStatus(request.eventStatus())
                .search(request.search())
                .sort(request.sort())
                .sources(options(rows, RuntimeDiagnosticsResponse.EventRowDto::source))
                .eventTypes(options(rows, RuntimeDiagnosticsResponse.EventRowDto::eventType))
                .statuses(options(rows, RuntimeDiagnosticsResponse.EventRowDto::payloadStatus))
                .build();
    }

    private List<RuntimeDiagnosticsResponse.FilterOptionDto> options(
            List<RuntimeDiagnosticsResponse.EventRowDto> rows,
            Function<RuntimeDiagnosticsResponse.EventRowDto, String> extractor
    ) {
        Map<String, Long> counts = rows.stream()
                .map(extractor)
                .filter(this::hasText)
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()));
        return counts.entrySet().stream()
                .map(entry -> RuntimeDiagnosticsResponse.FilterOptionDto.builder()
                        .value(entry.getKey())
                        .label(entry.getKey())
                        .count(entry.getValue())
                        .build())
                .toList();
    }

    private List<RuntimeDiagnosticsResponse.TableColumnDto> eventColumns() {
        return List.of(
                column("timeText", "Время", "112px"),
                column("stepTitle", "Шаг", "180px"),
                column("source", "Источник", "150px"),
                column("eventType", "Тип события", "170px"),
                column("payloadStatusLabel", "Данные", "112px"),
                column("payloadSummary", "Сводка / данные", "minmax(300px, 1fr)"),
                column("evidenceLinks", "Доказательства", "120px"),
                column("tags", "Теги", "150px")
        );
    }

    private RuntimeDiagnosticsResponse.TableColumnDto column(String key, String label, String width) {
        return RuntimeDiagnosticsResponse.TableColumnDto.builder()
                .key(key)
                .label(label)
                .width(width)
                .visible(true)
                .build();
    }

    private RuntimeDiagnosticsResponse.QualityGateDto qualityGate(RunInspectorResponse inspector) {
        List<RuntimeDiagnosticsResponse.TriggeredRuleDto> rules = inspector == null || inspector.triggeredChecks() == null
                ? List.of()
                : inspector.triggeredChecks().stream().map(this::triggeredRule).toList();
        int passed = (int) rules.stream().filter(RuntimeDiagnosticsResponse.TriggeredRuleDto::passed).count();
        int blocking = (int) rules.stream().filter(rule -> rule.blocking() && !rule.passed()).count();
        BigDecimal score = scorePercent(firstNonNull(
                inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().adjustedScore(),
                inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().totalScore(),
                inspector == null || inspector.scoreSummary() == null ? null : inspector.scoreSummary().adjustedScore(),
                inspector == null || inspector.scoreSummary() == null ? null : inspector.scoreSummary().totalScore()
        ));
        BigDecimal threshold = qualityThreshold();
        String status = blocking > 0 ? "fail" : score.compareTo(threshold) >= 0 ? "pass" : "warn";
        return RuntimeDiagnosticsResponse.QualityGateDto.builder()
                .status(status)
                .statusLabel(statusLabel(status))
                .score(score)
                .threshold(threshold)
                .rulesPassed(passed)
                .rulesTotal(rules.size())
                .blockingViolations(blocking)
                .triggeredRules(rules)
                .build();
    }

    private RuntimeDiagnosticsResponse.TriggeredRuleDto triggeredRule(RunInspectorResponse.TriggeredCheckDto check) {
        boolean passed = !isFailedStatus(check.status());
        boolean blocking = containsAny(check.severity(), "critical", "blocker", "high");
        String tone = passed ? "success" : blocking ? "danger" : "warning";
        return RuntimeDiagnosticsResponse.TriggeredRuleDto.builder()
                .code(firstNonBlank(check.code(), check.checkId() == null ? null : check.checkId().toString()))
                .name(firstNonBlank(check.name(), check.description(), check.code()))
                .source(firstNonBlank(check.source(), "quality_gate"))
                .severity(firstNonBlank(check.severity(), passed ? "low" : "medium"))
                .status(firstNonBlank(check.status(), passed ? "pass" : "fail"))
                .statusLabel(statusLabel(check.status()))
                .tone(tone)
                .passed(passed)
                .blocking(blocking)
                .actualValue(check.actualValue())
                .expectedValue(check.expectedValue())
                .build();
    }

    private RuntimeDiagnosticsResponse.DiagnosticsSummaryDto diagnosticsSummary(
            RunInspectorResponse inspector,
            RunMonitoringResponse monitoring,
            List<ScenarioBuilderPipelineStepResponse> scenarioSteps,
            List<RuntimeDiagnosticsResponse.EventRowDto> events,
            FailureDiagnosticsResponse failure
    ) {
        int missingEvents = missingEventCount(scenarioSteps);
        int errors = (int) events.stream().filter(event -> "ERROR".equalsIgnoreCase(event.payloadStatus())).count();
        int warnings = (int) events.stream().filter(event -> "WARN".equalsIgnoreCase(event.payloadStatus())).count();
        List<RuntimeDiagnosticsResponse.SummaryItemDto> items = new ArrayList<>();
        items.add(summaryItem("traceCompleteness", "Полнота трассы", formatPercent(traceCompleteness(monitoring, scenarioSteps, inspector == null ? List.of() : inspector.traceEvents())), "success", null));
        items.add(summaryItem("missingEvents", "Отсутствующие события", String.valueOf(missingEvents), missingEvents == 0 ? "success" : "warning", null));
        items.add(summaryItem("errors", "Ошибки", String.valueOf(errors), errors == 0 ? "success" : "danger", null));
        items.add(summaryItem("warnings", "Предупреждения", String.valueOf(warnings), warnings == 0 ? "success" : "warning", null));
        items.add(summaryItem("tokens", "Токены всего", formatInteger(inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().totalTokens()), "neutral", null));
        items.add(summaryItem("cost", "Стоимость", formatCost(inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().costUsd()), "neutral", null));
        if (failure != null && failure.rootCause() != null) {
            items.add(summaryItem("rootCause", "Первопричина", firstNonBlank(failure.rootCause().likelyRootCause(), "Не определена"), "warning", failure.rootCause().confidence()));
        }
        List<String> warningsList = new ArrayList<>();
        if (monitoring != null && monitoring.pageState() != null && monitoring.pageState().warnings() != null) {
            warningsList.addAll(monitoring.pageState().warnings());
        }
        if (failure != null && failure.pageMeta() != null && failure.pageMeta().warnings() != null) {
            warningsList.addAll(failure.pageMeta().warnings());
        }
        return RuntimeDiagnosticsResponse.DiagnosticsSummaryDto.builder()
                .items(items)
                .warnings(warningsList.stream().distinct().toList())
                .build();
    }

    private RuntimeDiagnosticsResponse.SummaryItemDto summaryItem(String key, String label, String value, String tone, String description) {
        return RuntimeDiagnosticsResponse.SummaryItemDto.builder()
                .key(key)
                .label(label)
                .value(value)
                .tone(tone)
                .description(description)
                .build();
    }

    private RuntimeDiagnosticsResponse.VerdictExplanationDto verdictExplanation(
            RuntimeDiagnosticsResponse.HeaderDto header,
            RunInspectorResponse inspector,
            FailureDiagnosticsResponse failure
    ) {
        String verdict = firstNonBlank(header.verdict(), "unknown");
        List<RuntimeDiagnosticsResponse.SummaryItemDto> factors = new ArrayList<>();
        if (inspector != null && inspector.scoreImpact() != null) {
            addIfPresent(factors, summaryItem("baseScore", "Базовый score", formatPercent(scorePercent(inspector.scoreImpact().baseScore())), "neutral", null));
            addIfPresent(factors, summaryItem("anomalyPenalty", "Штраф за аномалии", formatPercent(scorePercent(inspector.scoreImpact().anomalyPenalty())), "warning", null));
            addIfPresent(factors, summaryItem("missingSignalPenalty", "Штраф за сигналы", formatPercent(scorePercent(inspector.scoreImpact().missingSignalPenalty())), "warning", null));
        }
        if (failure != null && failure.failureReason() != null) {
            addIfPresent(factors, summaryItem("failureReason", "Причина сбоя", failure.failureReason().title(), "danger", failure.failureReason().summary()));
        }
        List<String> recommendations = inspector == null || inspector.recommendations() == null
                ? List.of()
                : inspector.recommendations().stream()
                .map(RunInspectorResponse.RunRecommendationDto::title)
                .filter(this::hasText)
                .limit(4)
                .toList();
        return RuntimeDiagnosticsResponse.VerdictExplanationDto.builder()
                .verdict(verdict)
                .verdictLabel(verdictLabel(verdict))
                .tone(toneForStatus(verdict))
                .summary(verdictSummary(verdict, header))
                .factors(factors)
                .recommendations(recommendations)
                .build();
    }

    private RuntimeDiagnosticsResponse.FinalVerdictDto finalVerdict(
            RuntimeDiagnosticsResponse.HeaderDto header,
            RuntimeDiagnosticsResponse.VerdictExplanationDto explanation
    ) {
        boolean successful = isSuccessfulStatus(header.verdict()) || isSuccessfulStatus(header.status());
        return RuntimeDiagnosticsResponse.FinalVerdictDto.builder()
                .verdict(header.verdict())
                .label(explanation.verdictLabel())
                .tone(explanation.tone())
                .summary(explanation.summary())
                .successful(successful)
                .build();
    }

    private RuntimeDiagnosticsResponse.QualityScoreDto qualityScore(BigDecimal score, BigDecimal threshold) {
        BigDecimal safeScore = score == null ? BigDecimal.ZERO : score;
        String tone = safeScore.compareTo(threshold) >= 0 ? "success" : safeScore.compareTo(BigDecimal.valueOf(60)) >= 0 ? "warning" : "danger";
        return RuntimeDiagnosticsResponse.QualityScoreDto.builder()
                .value(safeScore)
                .maxValue(BigDecimal.valueOf(100))
                .threshold(threshold)
                .tone(tone)
                .label(formatDecimal(safeScore, 1) + " / 100")
                .build();
    }

    private RuntimeDiagnosticsResponse.ChartsDto charts(
            RunInspectorResponse inspector,
            List<RuntimeDiagnosticsResponse.EventRowDto> events,
            List<AgentOpsScorecard> comparableScorecards
    ) {
        return RuntimeDiagnosticsResponse.ChartsDto.builder()
                .eventSources(eventSourcesChart(events))
                .latencyDistribution(latencyChart(inspector))
                .tokenUsage(tokenChart(inspector))
                .qualityTrend(qualityTrendChart(inspector, comparableScorecards))
                .build();
    }

    private RuntimeDiagnosticsResponse.ChartDto eventSourcesChart(List<RuntimeDiagnosticsResponse.EventRowDto> events) {
        Map<String, Long> counts = events.stream()
                .collect(Collectors.groupingBy(RuntimeDiagnosticsResponse.EventRowDto::source, LinkedHashMap::new, Collectors.counting()));
        List<RuntimeDiagnosticsResponse.ChartPointDto> points = counts.entrySet().stream()
                .map(entry -> chartPoint(entry.getKey(), BigDecimal.valueOf(entry.getValue()), toneForSource(entry.getKey()), Map.of("count", entry.getValue())))
                .toList();
        return chart("eventSources", "Топ источников событий", "donut", points, "Нет событий для группировки");
    }

    private RuntimeDiagnosticsResponse.ChartDto latencyChart(RunInspectorResponse inspector) {
        List<Long> values = inspector == null || inspector.traceEvents() == null
                ? List.of()
                : inspector.traceEvents().stream()
                .map(RunInspectorResponse.TraceEventDto::durationMs)
                .filter(Objects::nonNull)
                .filter(value -> value >= 0)
                .toList();
        long fast = values.stream().filter(value -> value < 250).count();
        long normal = values.stream().filter(value -> value >= 250 && value < 750).count();
        long slow = values.stream().filter(value -> value >= 750 && value < 1500).count();
        long verySlow = values.stream().filter(value -> value >= 1500).count();
        List<RuntimeDiagnosticsResponse.ChartPointDto> points = List.of(
                chartPoint("0-250ms", BigDecimal.valueOf(fast), "success", Map.of()),
                chartPoint("250-750ms", BigDecimal.valueOf(normal), "info", Map.of()),
                chartPoint("750ms-1.5s", BigDecimal.valueOf(slow), "warning", Map.of()),
                chartPoint(">1.5s", BigDecimal.valueOf(verySlow), "danger", Map.of())
        );
        return chart("latencyDistribution", "Распределение задержек", "histogram", points, "Недостаточно данных по задержкам");
    }

    private RuntimeDiagnosticsResponse.ChartDto tokenChart(RunInspectorResponse inspector) {
        RunInspectorResponse.RunHeaderDto header = inspector == null ? null : inspector.runHeader();
        int inputTokens = firstNonNull(header == null ? null : header.inputTokens(), 0);
        int outputTokens = firstNonNull(header == null ? null : header.outputTokens(), 0);
        List<RuntimeDiagnosticsResponse.ChartPointDto> points = List.of(
                chartPoint("Входные", BigDecimal.valueOf(inputTokens), "info", Map.of()),
                chartPoint("Выходные", BigDecimal.valueOf(outputTokens), "success", Map.of())
        );
        return chart("tokenUsage", "Использование токенов", "donut", points, inputTokens + outputTokens == 0 ? "Токены не зафиксированы" : null);
    }

    private RuntimeDiagnosticsResponse.ChartDto qualityTrendChart(RunInspectorResponse inspector, List<AgentOpsScorecard> comparableScorecards) {
        RunInspectorResponse.RunHeaderDto header = inspector == null ? null : inspector.runHeader();
        BigDecimal current = currentQualityScore(inspector);
        BigDecimal threshold = qualityThreshold();
        List<AgentOpsScorecard> history = comparableScorecards == null
                ? List.of()
                : comparableScorecards.stream()
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(AgentOpsScorecard::getCalculatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        List<RuntimeDiagnosticsResponse.ChartPointDto> points = new ArrayList<>();
        int historyIndex = Math.max(1, 10 - history.size());
        for (AgentOpsScorecard scorecard : history) {
            BigDecimal score = scorePercent(scorecard.getTotalScore());
            UUID scorecardRunId = scorecard.getRunId();
            points.add(chartPoint(
                    scorecardRunId == null ? "История " + historyIndex : "Запуск #" + compactId(scorecardRunId),
                    score,
                    score.compareTo(threshold) >= 0 ? "success" : "warning",
                    Map.of(
                            "series", "history",
                            "runId", scorecardRunId == null ? "" : scorecardRunId.toString(),
                            "calculatedAt", scorecard.getCalculatedAt() == null ? "" : scorecard.getCalculatedAt().toString(),
                            "threshold", threshold
                    )
            ));
            historyIndex++;
        }
        if (current != null) {
            UUID currentRunId = header == null ? null : header.runId();
            points.add(chartPoint(
                    currentRunId == null ? "Текущий" : "Запуск #" + compactId(currentRunId),
                    current,
                    current.compareTo(threshold) >= 0 ? "success" : "warning",
                    Map.of(
                            "series", "current",
                            "runId", currentRunId == null ? "" : currentRunId.toString(),
                            "threshold", threshold
                    )
            ));
        }
        return chart(
                "qualityTrend",
                "Динамика оценки качества",
                "line",
                points,
                "Нет истории оценок качества"
        );
    }

    private BigDecimal currentQualityScore(RunInspectorResponse inspector) {
        BigDecimal score = firstNonNull(
                inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().adjustedScore(),
                inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().totalScore(),
                inspector == null || inspector.scoreSummary() == null ? null : inspector.scoreSummary().adjustedScore(),
                inspector == null || inspector.scoreSummary() == null ? null : inspector.scoreSummary().totalScore()
        );
        return score == null ? null : scorePercent(score);
    }

    private RuntimeDiagnosticsResponse.ChartDto chart(
            String key,
            String title,
            String type,
            List<RuntimeDiagnosticsResponse.ChartPointDto> points,
            String emptyReason
    ) {
        boolean empty = points == null || points.stream().allMatch(point -> point.value() == null || point.value().compareTo(BigDecimal.ZERO) == 0);
        return RuntimeDiagnosticsResponse.ChartDto.builder()
                .key(key)
                .title(title)
                .type(type)
                .points(points == null ? List.of() : points)
                .emptyReason(empty ? emptyReason : null)
                .build();
    }

    private RuntimeDiagnosticsResponse.ChartPointDto chartPoint(String label, BigDecimal value, String tone, Map<String, Object> metadata) {
        return RuntimeDiagnosticsResponse.ChartPointDto.builder()
                .label(label)
                .value(value)
                .tone(tone)
                .metadata(metadata == null ? Map.of() : metadata)
                .build();
    }

    private RuntimeDiagnosticsResponse.ActionsDto actions(UUID runId, RuntimeDiagnosticsRequest request, RuntimeDiagnosticsResponse.HeaderDto header) {
        String query = query(request.modelVersionId(), request.projectId());
        RuntimeDiagnosticsResponse.ActionDto inspector = action("openRunInspector", "Открыть инспектор запуска", "ExternalLink", "/agentops/run-inspector?runId=" + runId + query, true, null, "primary");
        RuntimeDiagnosticsResponse.ActionDto compare = action("compareBaseline", "Сравнить с эталоном", "GitCompare", request.baselineRunId() == null ? null : "/ai-agent-testing/compare?leftRunId=" + request.baselineRunId() + "&rightRunId=" + runId, request.baselineRunId() != null, "Эталон для запуска не задан", "neutral");
        RuntimeDiagnosticsResponse.ActionDto retry = action("retryRun", "Повторить запуск", "RotateCcw", "/ai-agent-testing/runs/" + runId, !header.live(), header.live() ? "Запуск еще выполняется" : null, "neutral");
        return RuntimeDiagnosticsResponse.ActionsDto.builder()
                .primary(List.of(inspector, compare, retry))
                .secondary(List.of())
                .build();
    }

    private RuntimeDiagnosticsResponse.ActionDto action(String key, String label, String icon, String path, boolean enabled, String disabledReason, String tone) {
        return RuntimeDiagnosticsResponse.ActionDto.builder()
                .key(key)
                .label(label)
                .icon(icon)
                .path(path)
                .enabled(enabled)
                .disabledReason(enabled ? null : disabledReason)
                .tone(tone)
                .build();
    }

    private RuntimeDiagnosticsResponse.PageStateDto pageState(
            UUID runId,
            RuntimeDiagnosticsRequest request,
            RuntimeDiagnosticsResponse.HeaderDto header,
            RunMonitoringResponse monitoring,
            RuntimeDiagnosticsResponse.DiagnosticsSummaryDto summary
    ) {
        List<String> warnings = summary == null || summary.warnings() == null ? List.of() : summary.warnings();
        boolean streamRecommended = monitoring != null && monitoring.pageState() != null && monitoring.pageState().streamRecommended();
        boolean liveMode = header.live() || streamRecommended;
        return RuntimeDiagnosticsResponse.PageStateDto.builder()
                .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .terminal(!header.live())
                .streamRecommended(streamRecommended)
                .liveMode(liveMode)
                .refreshIntervalMs(liveMode ? 2_000 : null)
                .sseEndpoint(liveMode ? sseEndpoint(runId, request) : null)
                .status(warnings.isEmpty() ? "ready" : "partial")
                .emptyReason(null)
                .warnings(warnings)
                .build();
    }

    private RuntimeDiagnosticsResponse.InsightsDto insights(
            RuntimeDiagnosticsResponse.HeaderDto header,
            RunInspectorResponse inspector,
            RunMonitoringResponse monitoring,
            List<ScenarioBuilderPipelineStepResponse> scenarioSteps,
            List<RuntimeDiagnosticsResponse.EventRowDto> events,
            FailureDiagnosticsResponse failure,
            List<RuntimeDiagnosticsResponse.BaselineDeltaDto> baselineDeltas
    ) {
        RuntimeDiagnosticsResponse.DiagnosticInsightDto rootCause = rootCauseInsight(header, inspector, events, failure);
        List<RuntimeDiagnosticsResponse.DiagnosticInsightDto> anomalies = anomalyInsights(header, inspector);
        List<RuntimeDiagnosticsResponse.ActionableRecommendationDto> recommendations = recommendations(rootCause, inspector, failure, events);
        List<RuntimeDiagnosticsResponse.EmptyStateDto> emptyStates = emptyStates(header, inspector, monitoring, scenarioSteps, events);
        return RuntimeDiagnosticsResponse.InsightsDto.builder()
                .rootCause(rootCause)
                .anomalies(anomalies)
                .recommendations(recommendations)
                .baselineDeltas(baselineDeltas == null ? List.of() : baselineDeltas)
                .emptyStates(emptyStates)
                .build();
    }

    private RuntimeDiagnosticsResponse.DiagnosticInsightDto rootCauseInsight(
            RuntimeDiagnosticsResponse.HeaderDto header,
            RunInspectorResponse inspector,
            List<RuntimeDiagnosticsResponse.EventRowDto> events,
            FailureDiagnosticsResponse failure
    ) {
        if (failure != null && failure.rootCause() != null && hasText(failure.rootCause().likelyRootCause())) {
            return RuntimeDiagnosticsResponse.DiagnosticInsightDto.builder()
                    .code("failure-root-cause")
                    .title("Вероятная первопричина")
                    .summary(failure.rootCause().likelyRootCause())
                    .tone("danger")
                    .severity("high")
                    .confidence(failure.rootCause().confidence())
                    .source("failure_diagnostics")
                    .actionPath("/agentops/runs/" + header.runId() + "/failure-diagnostics")
                    .build();
        }
        RuntimeDiagnosticsResponse.EventRowDto firstError = events == null ? null : events.stream()
                .filter(event -> "ERROR".equalsIgnoreCase(event.payloadStatus()))
                .findFirst()
                .orElse(null);
        if (firstError != null) {
            return RuntimeDiagnosticsResponse.DiagnosticInsightDto.builder()
                    .code("first-error-event")
                    .title("Первое ошибочное событие")
                    .summary(firstNonBlank(firstError.payloadSummary(), firstError.stepTitle(), firstError.eventType()))
                    .tone("danger")
                    .severity("high")
                    .confidence("по первому ERROR-событию")
                    .source(firstError.source())
                    .eventId(firstError.id())
                    .actionPath(firstNonBlank(firstError.inspectorPath(), runInspectorPath(header.runId(), firstError.traceId(), firstError.spanId())))
                    .build();
        }
        RunInspectorResponse.MissingSignalDto missingSignal = inspector == null || inspector.missingSignals() == null
                ? null
                : inspector.missingSignals().stream().findFirst().orElse(null);
        if (missingSignal != null) {
            return RuntimeDiagnosticsResponse.DiagnosticInsightDto.builder()
                    .code("missing-signal")
                    .title("Не хватает сигнала качества")
                    .summary(firstNonBlank(missingSignal.reason(), missingSignal.displayName(), missingSignal.signalCode()))
                    .tone("warning")
                    .severity(firstNonBlank(missingSignal.delayed() ? "medium" : "high", "medium"))
                    .confidence("по данным quality checks")
                    .source(firstNonBlank(missingSignal.source(), "signal_quality"))
                    .build();
        }
        return null;
    }

    private List<RuntimeDiagnosticsResponse.DiagnosticInsightDto> anomalyInsights(
            RuntimeDiagnosticsResponse.HeaderDto header,
            RunInspectorResponse inspector
    ) {
        List<RuntimeDiagnosticsResponse.DiagnosticInsightDto> insights = new ArrayList<>();
        if (inspector != null && inspector.anomalies() != null) {
            inspector.anomalies().forEach(anomaly -> insights.add(RuntimeDiagnosticsResponse.DiagnosticInsightDto.builder()
                    .code(firstNonBlank(anomaly.code(), anomaly.metricCode(), anomaly.signalCode(), "anomaly"))
                    .title(firstNonBlank(anomaly.title(), "Аномалия метрики"))
                    .summary(firstNonBlank(anomaly.explanation(), "Значение отличается от ожидаемого профиля."))
                    .tone(toneForStatus(anomaly.severity()))
                    .severity(firstNonBlank(anomaly.severity(), "medium"))
                    .confidence(anomaly.confidenceImpact() == null ? null : formatPercent(scorePercent(anomaly.confidenceImpact())))
                    .source(firstNonBlank(anomaly.metricCode(), anomaly.signalCode(), "anomaly_detector"))
                    .actionPath(runInspectorPath(header.runId(), null, null))
                    .build()));
        }
        if (inspector != null && inspector.suspiciousValues() != null) {
            inspector.suspiciousValues().forEach(value -> insights.add(RuntimeDiagnosticsResponse.DiagnosticInsightDto.builder()
                    .code(firstNonBlank(value.signalCode(), "suspicious-value"))
                    .title(firstNonBlank(value.label(), value.displayName(), "Подозрительное значение"))
                    .summary(firstNonBlank(value.reason(), "Сигнал вышел за ожидаемые границы."))
                    .tone(toneForStatus(value.severity()))
                    .severity(firstNonBlank(value.severity(), "medium"))
                    .source(firstNonBlank(value.signalCode(), "signal_quality"))
                    .eventId(value.traceEventId() == null ? null : value.traceEventId().toString())
                    .actionPath(runInspectorPath(header.runId(), null, null))
                    .build()));
        }
        return insights.stream().limit(8).toList();
    }

    private List<RuntimeDiagnosticsResponse.ActionableRecommendationDto> recommendations(
            RuntimeDiagnosticsResponse.DiagnosticInsightDto rootCause,
            RunInspectorResponse inspector,
            FailureDiagnosticsResponse failure,
            List<RuntimeDiagnosticsResponse.EventRowDto> events
    ) {
        List<RuntimeDiagnosticsResponse.ActionableRecommendationDto> result = new ArrayList<>();
        if (inspector != null && inspector.recommendations() != null) {
            inspector.recommendations().forEach(recommendation -> result.add(RuntimeDiagnosticsResponse.ActionableRecommendationDto.builder()
                    .code(firstNonBlank(recommendation.code(), recommendation.metricCode(), recommendation.signalCode(), "recommendation"))
                    .title(firstNonBlank(recommendation.title(), "Рекомендация"))
                    .description(recommendation.description())
                    .priority(firstNonBlank(recommendation.priority(), "medium"))
                    .tone(toneForPriority(recommendation.priority()))
                    .expectedImpact(recommendation.expectedImpact() == null ? null : formatPercent(scorePercent(recommendation.expectedImpact())))
                    .eventFilter(eventFilter(null, null, null, firstNonBlank(recommendation.signalCode(), recommendation.metricCode())))
                    .actionPath(recommendation.traceEventId() == null ? null : runInspectorPath(null, null, recommendation.traceEventId().toString()))
                    .build()));
        }
        if (failure != null && failure.rootCause() != null && failure.rootCause().recommendations() != null) {
            failure.rootCause().recommendations().forEach(recommendation -> result.add(RuntimeDiagnosticsResponse.ActionableRecommendationDto.builder()
                    .code(firstNonBlank(recommendation.code(), recommendation.metricCode(), recommendation.signalCode(), "failure-recommendation"))
                    .title(firstNonBlank(recommendation.title(), "Рекомендация по отказу"))
                    .description(recommendation.description())
                    .priority(firstNonBlank(recommendation.priority(), "high"))
                    .tone(toneForPriority(recommendation.priority()))
                    .expectedImpact(recommendation.expectedImpact() == null ? null : formatPercent(scorePercent(recommendation.expectedImpact())))
                    .eventFilter(eventFilter(null, null, null, firstNonBlank(recommendation.signalCode(), recommendation.metricCode())))
                    .build()));
        }
        if (result.isEmpty() && rootCause != null) {
            result.add(RuntimeDiagnosticsResponse.ActionableRecommendationDto.builder()
                    .code("inspect-root-cause")
                    .title("Разобрать первопричину в инспекторе")
                    .description(rootCause.summary())
                    .priority("high")
                    .tone("danger")
                    .actionPath(rootCause.actionPath())
                    .eventFilter(rootCause.eventId() == null ? null : eventFilter(null, null, "ERROR", rootCause.eventId()))
                    .build());
        }
        if (events != null && events.stream().anyMatch(event -> "WARN".equalsIgnoreCase(event.payloadStatus()))) {
            result.add(RuntimeDiagnosticsResponse.ActionableRecommendationDto.builder()
                    .code("review-warning-events")
                    .title("Проверить предупреждения выполнения")
                    .description("В запуске есть предупреждения, которые могут стать причиной деградации следующих прогонов.")
                    .priority("medium")
                    .tone("warning")
                    .eventFilter(eventFilter(null, null, "WARN", null))
                    .build());
        }
        return result.stream()
                .filter(recommendation -> hasText(recommendation.title()))
                .collect(Collectors.toMap(
                        RuntimeDiagnosticsResponse.ActionableRecommendationDto::code,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ))
                .values()
                .stream()
                .limit(8)
                .toList();
    }

    private List<RuntimeDiagnosticsResponse.BaselineDeltaDto> baselineDeltas(
            RuntimeDiagnosticsRequest request,
            RunInspectorResponse inspector,
            List<AgentOpsScorecard> comparableScorecards
    ) {
        BigDecimal currentScore = currentQualityScore(inspector);
        AgentOpsScorecard baseline = baselineScorecard(request, inspector, comparableScorecards);
        if (currentScore == null || baseline == null || baseline.getTotalScore() == null) {
            return List.of();
        }
        BigDecimal baselineScore = scorePercent(baseline.getTotalScore());
        BigDecimal delta = currentScore.subtract(baselineScore).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        return List.of(RuntimeDiagnosticsResponse.BaselineDeltaDto.builder()
                .key("qualityScore")
                .label("Оценка качества")
                .currentValue(formatDecimal(currentScore, 2))
                .baselineValue(formatDecimal(baselineScore, 2))
                .deltaValue(delta)
                .deltaText((delta.signum() > 0 ? "+" : "") + formatDecimal(delta, 2))
                .tone(delta.signum() >= 0 ? "success" : "warning")
                .improved(delta.signum() >= 0)
                .build());
    }

    private AgentOpsScorecard baselineScorecard(
            RuntimeDiagnosticsRequest request,
            RunInspectorResponse inspector,
            List<AgentOpsScorecard> comparableScorecards
    ) {
        if (comparableScorecards == null || comparableScorecards.isEmpty()) {
            return null;
        }
        UUID currentRunId = inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().runId();
        UUID requestedBaselineRunId = request == null ? null : request.baselineRunId();
        if (requestedBaselineRunId != null) {
            Optional<AgentOpsScorecard> exact = comparableScorecards.stream()
                    .filter(scorecard -> requestedBaselineRunId.equals(scorecard.getRunId()))
                    .findFirst();
            if (exact.isPresent()) {
                return exact.get();
            }
        }
        return comparableScorecards.stream()
                .filter(scorecard -> currentRunId == null || !currentRunId.equals(scorecard.getRunId()))
                .max(Comparator.comparing(AgentOpsScorecard::getCalculatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .orElse(null);
    }

    private List<RuntimeDiagnosticsResponse.EmptyStateDto> emptyStates(
            RuntimeDiagnosticsResponse.HeaderDto header,
            RunInspectorResponse inspector,
            RunMonitoringResponse monitoring,
            List<ScenarioBuilderPipelineStepResponse> scenarioSteps,
            List<RuntimeDiagnosticsResponse.EventRowDto> events
    ) {
        List<RuntimeDiagnosticsResponse.EmptyStateDto> states = new ArrayList<>();
        if (events == null || events.isEmpty()) {
            states.add(emptyState("events", "События выполнения не найдены", "Для запуска нет trace events или источник трассировки пока не передал данные.", "Открыть мониторинг", "/agentops/run-monitoring?runId=" + header.runId(), "warning"));
        }
        if ((scenarioSteps == null || scenarioSteps.isEmpty()) && (monitoring == null || monitoring.timeline() == null || monitoring.timeline().steps() == null || monitoring.timeline().steps().isEmpty())) {
            states.add(emptyState("timeline", "Плановые шаги не настроены", "Система построит таймлайн по фактическим событиям, но SLA шагов недоступны.", "Открыть сценарий", header.scenarioId() == null ? null : "/ai-agent-testing/scenarios/" + header.scenarioId(), "info"));
        }
        if (inspector == null || inspector.evidence() == null || inspector.evidence().isEmpty()) {
            states.add(emptyState("evidence", "Доказательства не приложены", "Для запуска нет связанных артефактов или evidence lineage.", "Открыть трассу доказательств", "/agentops/evidence-trace?runId=" + header.runId(), "neutral"));
        }
        if (inspector == null || inspector.triggeredChecks() == null || inspector.triggeredChecks().isEmpty()) {
            states.add(emptyState("qualityRules", "Quality checks не срабатывали", "Оценка качества может быть неполной без правил и hard gates.", "Открыть правила качества", "/agentops/signal-quality-rules", "warning"));
        }
        return states;
    }

    private RuntimeDiagnosticsResponse.EmptyStateDto emptyState(String key, String title, String reason, String actionLabel, String actionPath, String tone) {
        return RuntimeDiagnosticsResponse.EmptyStateDto.builder()
                .key(key)
                .title(title)
                .reason(reason)
                .actionLabel(actionLabel)
                .actionPath(actionPath)
                .tone(tone)
                .build();
    }

    private RuntimeDiagnosticsResponse.EvidenceLinkDto evidenceLink(String id, String label, String href, String kind) {
        return RuntimeDiagnosticsResponse.EvidenceLinkDto.builder()
                .id(id)
                .label(label)
                .href(href)
                .kind(kind)
                .build();
    }

    private List<RuntimeDiagnosticsResponse.EvidenceLinkDto> evidenceLinks(RunInspectorResponse.TraceEventDto event) {
        List<RuntimeDiagnosticsResponse.EvidenceLinkDto> links = new ArrayList<>();
        String id = firstNonBlank(event.id() == null ? null : event.id().toString(), eventKey(event));
        links.add(evidenceLink(id + "-payload", "payload.json", null, "payload"));
        if (hasText(event.traceId())) {
            links.add(evidenceLink(id + "-trace", "trace.json", null, "trace"));
        }
        return links;
    }

    private String payloadSummary(RunInspectorResponse.TraceEventDto event) {
        return firstNonBlank(
                event.decisionReason(),
                event.errorType(),
                textFrom(event.payload(), "summary", "message", "result", "status", "reason"),
                event.toolName() == null ? null : "tool: " + event.toolName(),
                event.name(),
                event.eventType()
        );
    }

    private OffsetDateTime firstMatchingEventTime(List<RunInspectorResponse.TraceEventDto> events, List<String> expectedEventTypes) {
        if (events == null || events.isEmpty() || expectedEventTypes == null || expectedEventTypes.isEmpty()) {
            return null;
        }
        return events.stream()
                .filter(event -> expectedEventTypes.stream().anyMatch(expected -> containsAny(event.eventType(), expected) || containsAny(event.name(), expected)))
                .map(RunInspectorResponse.TraceEventDto::startedAt)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private OffsetDateTime earliestStepStart(List<ScenarioBuilderPipelineStepResponse> steps) {
        if (steps == null || steps.isEmpty()) {
            return null;
        }
        return steps.stream()
                .map(ScenarioBuilderPipelineStepResponse::startedAt)
                .filter(Objects::nonNull)
                .min(OffsetDateTime::compareTo)
                .orElse(null);
    }

    private OffsetDateTime earliestEventStart(List<RunInspectorResponse.TraceEventDto> events) {
        if (events == null || events.isEmpty()) {
            return null;
        }
        return events.stream()
                .map(event -> firstNonNull(event.startedAt(), event.completedAt()))
                .filter(Objects::nonNull)
                .min(OffsetDateTime::compareTo)
                .orElse(null);
    }

    private BigDecimal traceCompleteness(
            RunMonitoringResponse monitoring,
            List<ScenarioBuilderPipelineStepResponse> steps,
            List<RunInspectorResponse.TraceEventDto> traceEvents
    ) {
        if (monitoring != null && monitoring.pipelineComparison() != null && monitoring.pipelineComparison().completenessPercent() != null) {
            return BigDecimal.valueOf(monitoring.pipelineComparison().completenessPercent());
        }
        int expected = steps == null
                ? 0
                : steps.stream().mapToInt(step -> Math.max(1, safeList(step.expectedEventTypes()).size())).sum();
        int actual = traceEvents == null ? 0 : traceEvents.size();
        if (expected <= 0) {
            return actual > 0 ? BigDecimal.valueOf(100) : BigDecimal.ZERO;
        }
        return percent(actual, expected);
    }

    private int missingEventCount(List<ScenarioBuilderPipelineStepResponse> steps) {
        if (steps == null) {
            return 0;
        }
        return steps.stream().mapToInt(step -> safeList(step.missingEventTypes()).size()).sum();
    }

    private int blockingViolations(RunInspectorResponse inspector) {
        if (inspector == null || inspector.triggeredChecks() == null) {
            return 0;
        }
        return (int) inspector.triggeredChecks().stream()
                .filter(check -> isFailedStatus(check.status()))
                .filter(check -> containsAny(check.severity(), "critical", "blocker", "high"))
                .count();
    }

    private int retryCount(List<RunInspectorResponse.TraceEventDto> traceEvents, RunInspectorResponse.RunHeaderDto header) {
        int eventRetries = (int) traceEvents.stream()
                .filter(event -> containsAny(event.eventType(), "retry") || containsAny(event.name(), "retry"))
                .count();
        Integer headerRetries = null;
        if (header != null && header.totalTokens() != null) {
            headerRetries = null;
        }
        return Math.max(eventRetries, firstNonNull(headerRetries, 0));
    }

    private Long percentile(List<Long> values, int percentile) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        int index = Math.max(0, (int) Math.ceil((percentile / 100.0) * values.size()) - 1);
        return values.get(Math.min(values.size() - 1, index));
    }

    private Long avgLatency(List<Long> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        return Math.round(values.stream().mapToLong(Long::longValue).average().orElse(0));
    }

    private BigDecimal percent(long value, long total) {
        if (total <= 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(value)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP)
                .stripTrailingZeros();
    }

    private BigDecimal scorePercent(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal normalized = value.compareTo(BigDecimal.ONE) <= 0 ? value.multiply(BigDecimal.valueOf(100)) : value;
        return normalized.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal qualityThreshold() {
        return qualityThreshold == null ? BigDecimal.valueOf(80) : qualityThreshold;
    }

    private BigDecimal thresholdFromChecks(RunInspectorResponse inspector, String... markers) {
        ThresholdHint hint = thresholdHintFromChecks(inspector, markers);
        return hint == null ? null : hint.value();
    }

    private ThresholdHint thresholdHintFromChecks(RunInspectorResponse inspector, String... markers) {
        if (inspector == null || inspector.triggeredChecks() == null || markers == null || markers.length == 0) {
            return null;
        }
        for (RunInspectorResponse.TriggeredCheckDto check : inspector.triggeredChecks()) {
            String markerText = String.join(" ",
                    firstNonBlank(check.code(), ""),
                    firstNonBlank(check.name(), ""),
                    firstNonBlank(check.description(), ""),
                    firstNonBlank(objectText(check.expectedValue()), "")
            );
            if (!containsAny(markerText, markers)) {
                continue;
            }
            String sourceText = firstNonBlank(objectText(check.expectedValue()), check.name(), check.description(), objectText(check.actualValue()));
            BigDecimal value = firstDecimal(sourceText);
            if (value != null) {
                return new ThresholdHint(value, sourceText);
            }
        }
        return null;
    }

    private Long durationThresholdMs(ThresholdHint hint) {
        if (hint == null || hint.value() == null) {
            return null;
        }
        String text = hint.sourceText() == null ? "" : hint.sourceText().toLowerCase(Locale.ROOT);
        BigDecimal value = hint.value();
        if (text.contains("ms") || text.contains("мс")) {
            return value.setScale(0, RoundingMode.HALF_UP).longValue();
        }
        if (text.contains("sec") || text.contains("сек") || text.matches(".*\\d+(?:[.,]\\d+)?\\s*s\\b.*")) {
            return value.multiply(BigDecimal.valueOf(1000)).setScale(0, RoundingMode.HALF_UP).longValue();
        }
        return value.compareTo(BigDecimal.valueOf(100)) > 0
                ? value.setScale(0, RoundingMode.HALF_UP).longValue()
                : value.multiply(BigDecimal.valueOf(1000)).setScale(0, RoundingMode.HALF_UP).longValue();
    }

    private BigDecimal firstDecimal(String value) {
        if (!hasText(value)) {
            return null;
        }
        Matcher matcher = DECIMAL_NUMBER.matcher(value);
        if (!matcher.find()) {
            return null;
        }
        try {
            return new BigDecimal(matcher.group().replace(',', '.')).abs().stripTrailingZeros();
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String objectText(Object value) {
        return value == null ? null : value.toString();
    }

    private String expectedAtLeast(BigDecimal threshold, String unit) {
        return threshold == null ? null : "Ожидалось: ≥ " + formatDecimal(threshold, 2) + (unit == null ? "" : unit);
    }

    private String thresholdText(BigDecimal threshold, String prefix, String unit) {
        return threshold == null ? null : (prefix == null ? "" : prefix) + formatDecimal(threshold, 2) + (unit == null ? "" : unit);
    }

    private String thresholdStatus(BigDecimal value, BigDecimal threshold, boolean higherIsBetter, String emptyStatus) {
        if (value == null || threshold == null) {
            return firstNonBlank(emptyStatus, "neutral");
        }
        int comparison = value.compareTo(threshold);
        return higherIsBetter
                ? comparison >= 0 ? "success" : "warning"
                : comparison <= 0 ? "success" : "warning";
    }

    private String latencyThresholdStatus(Long valueMs, Long thresholdMs) {
        if (valueMs == null || thresholdMs == null) {
            return "neutral";
        }
        return valueMs <= thresholdMs ? "success" : "warning";
    }

    private String latencyTriplet(List<Long> values) {
        return formatDuration(percentile(values, 50)) + " / " + formatDuration(percentile(values, 95)) + " / " + formatDuration(percentile(values, 99));
    }

    private String schemaStatus(RunInspectorResponse inspector) {
        if (inspector == null || inspector.signalQualityCheck() == null) {
            return "Нет данных";
        }
        String status = firstNonBlank(inspector.signalQualityCheck().status(), inspector.signalQualityCheck().metricCalculationStatus());
        return isFailedStatus(status) ? "Ошибка" : "Успешно";
    }

    private String contractStatus(RunInspectorResponse inspector) {
        return blockingViolations(inspector) > 0 ? "Нарушения" : "Успешно";
    }

    private String tokensSecondary(RunInspectorResponse.RunHeaderDto header) {
        if (header == null) {
            return null;
        }
        return "Вход: " + formatInteger(header.inputTokens()) + " / Выход: " + formatInteger(header.outputTokens());
    }

    private Long monitoringDuration(RunMonitoringResponse.HeaderDto header) {
        if (header == null || header.startedAt() == null || header.updatedAt() == null) {
            return null;
        }
        return Duration.between(header.startedAt(), header.updatedAt()).toMillis();
    }

    private UUID scenarioId(RunInspectorResponse inspector) {
        if (inspector == null || inspector.traceEvents() == null) {
            return null;
        }
        return inspector.traceEvents().stream()
                .map(RunInspectorResponse.TraceEventDto::scenarioId)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private String timelineStatus(String status, List<String> missing, String errorMessage) {
        if (hasText(errorMessage) || isFailedStatus(status)) {
            return "ERROR";
        }
        if (missing != null && !missing.isEmpty()) {
            return "MISSING";
        }
        if (containsAny(status, "running", "progress", "active")) {
            return "IN_PROGRESS";
        }
        if (containsAny(status, "warn", "degraded")) {
            return "WARN";
        }
        if (containsAny(status, "skipped", "not_applicable")) {
            return "SKIPPED";
        }
        return "SUCCESS";
    }

    private String toneForTimelineStatus(String status, Long deviationMs) {
        if ("ERROR".equalsIgnoreCase(status)) {
            return "danger";
        }
        if ("MISSING".equalsIgnoreCase(status) || "WARN".equalsIgnoreCase(status)) {
            return "warning";
        }
        if ("IN_PROGRESS".equalsIgnoreCase(status)) {
            return "info";
        }
        if (deviationMs != null && Math.abs(deviationMs) > 1000) {
            return "warning";
        }
        return "success";
    }

    private String deviationText(Long deviationMs, boolean missing) {
        if (missing) {
            return "missing";
        }
        if (deviationMs == null) {
            return "-";
        }
        String sign = deviationMs > 0 ? "+" : "";
        return sign + deviationMs + "ms";
    }

    private String payloadStatus(String status, String errorType) {
        if (hasText(errorType) || isFailedStatus(status)) {
            return "ERROR";
        }
        if (containsAny(status, "warn", "degraded", "retry")) {
            return "WARN";
        }
        return "OK";
    }

    private String payloadStatusLabel(String status) {
        return switch (normalize(status)) {
            case "ok" -> "OK";
            case "warn" -> "WARN";
            case "error" -> "ERROR";
            default -> status;
        };
    }

    private String statusLabel(String status) {
        String normalized = normalize(status);
        if (isSuccessfulStatus(normalized)) {
            return "Завершен";
        }
        if (isFailedStatus(normalized)) {
            return "Ошибка";
        }
        if (containsAny(normalized, "warn", "degraded")) {
            return "С предупреждениями";
        }
        if (containsAny(normalized, "running", "progress")) {
            return "Выполняется";
        }
        if (containsAny(normalized, "queued", "pending")) {
            return "Ожидает";
        }
        return hasText(status) ? status : "Нет данных";
    }

    private String verdictLabel(String verdict) {
        String normalized = normalize(verdict);
        if (containsAny(normalized, "pass", "success", "completed")) {
            return "УСПЕШНО";
        }
        if (containsAny(normalized, "warn", "conditional")) {
            return "С ПРЕДУПРЕЖДЕНИЯМИ";
        }
        if (containsAny(normalized, "blocked")) {
            return "ЗАБЛОКИРОВАНО";
        }
        if (containsAny(normalized, "fail", "error", "cancel")) {
            return "ОШИБКА";
        }
        if (containsAny(normalized, "progress", "running")) {
            return "В РАБОТЕ";
        }
        return "НЕТ ДАННЫХ";
    }

    private String verdictSummary(String verdict, RuntimeDiagnosticsResponse.HeaderDto header) {
        if (isSuccessfulStatus(verdict)) {
            return "Run завершен успешно и соответствует основным критериям качества.";
        }
        if (isFailedStatus(verdict)) {
            return "Run завершен с ошибкой или блокирующим нарушением качества.";
        }
        if (header.live()) {
            return "Run еще выполняется, итоговый вердикт может измениться.";
        }
        return "Итоговый вердикт требует дополнительной проверки.";
    }

    private String toneForStatus(String status) {
        if (isSuccessfulStatus(status)) {
            return "success";
        }
        if (isFailedStatus(status)) {
            return "danger";
        }
        if (containsAny(status, "warn", "degraded", "pending", "queued")) {
            return "warning";
        }
        if (containsAny(status, "running", "progress")) {
            return "info";
        }
        return "neutral";
    }

    private String toneForSource(String source) {
        String normalized = normalize(source);
        if (normalized.contains("agent")) {
            return "info";
        }
        if (normalized.contains("orchestrator")) {
            return "success";
        }
        if (normalized.contains("quality")) {
            return "warning";
        }
        if (normalized.contains("error")) {
            return "danger";
        }
        return "neutral";
    }

    private boolean matchesFilter(String value, String filter) {
        return !hasText(filter) || "all".equalsIgnoreCase(filter) || normalize(value).equals(normalize(filter));
    }

    private boolean matchesSearch(RuntimeDiagnosticsResponse.EventRowDto event, String search) {
        if (!hasText(search)) {
            return true;
        }
        String needle = normalize(search);
        return normalize(event.eventType()).contains(needle)
                || normalize(event.stepTitle()).contains(needle)
                || normalize(event.source()).contains(needle)
                || normalize(event.payloadSummary()).contains(needle)
                || event.tags().stream().anyMatch(tag -> normalize(tag).contains(needle));
    }

    private Comparator<RuntimeDiagnosticsResponse.EventRowDto> eventComparator(String sort) {
        Comparator<RuntimeDiagnosticsResponse.EventRowDto> comparator = Comparator.comparing(
                event -> firstNonNull(event.occurredAt(), OffsetDateTime.MIN),
                Comparator.nullsLast(Comparator.naturalOrder())
        );
        if (sort != null && sort.toLowerCase(Locale.ROOT).contains("desc")) {
            return comparator.reversed();
        }
        return comparator;
    }

    private String query(UUID modelVersionId, UUID projectId) {
        List<String> params = new ArrayList<>();
        if (modelVersionId != null) {
            params.add("modelVersionId=" + modelVersionId);
        }
        if (projectId != null) {
            params.add("projectId=" + projectId);
        }
        return params.isEmpty() ? "" : "&" + String.join("&", params);
    }

    private String pathQuery(UUID modelVersionId, UUID projectId) {
        String query = query(modelVersionId, projectId);
        return query.isEmpty() ? "" : "?" + query.substring(1);
    }

    private String sseEndpoint(UUID runId, RuntimeDiagnosticsRequest request) {
        if (runId == null) {
            return null;
        }
        return "/api/v1/agentops/runs/" + runId + "/runtime-diagnostics/stream" + pathQuery(
                request == null ? null : request.modelVersionId(),
                request == null ? null : request.projectId()
        );
    }

    private RuntimeDiagnosticsResponse.EventFilterDto eventFilter(String source, String eventType, String status, String search) {
        return RuntimeDiagnosticsResponse.EventFilterDto.builder()
                .eventSource(source)
                .eventType(eventType)
                .eventStatus(status)
                .search(search)
                .build();
    }

    private RuntimeDiagnosticsResponse.EventFilterDto kpiEventFilter(String key) {
        return switch (key) {
            case "errors" -> eventFilter(null, null, "ERROR", null);
            case "warnings" -> eventFilter(null, null, "WARN", null);
            case "missingEvents" -> eventFilter(null, null, null, "missing");
            case "schemaValidation", "rejectedEvents" -> eventFilter(null, null, null, "schema");
            case "contractValidation", "rulesPassed" -> eventFilter(null, null, null, "quality");
            case "latencyPercentiles", "avgLatency", "maxLatency" -> eventFilter(null, null, null, "latency");
            case "tokensTotal" -> eventFilter(null, null, null, "tokens");
            case "cost" -> eventFilter(null, null, null, "cost");
            case "retries" -> eventFilter(null, null, null, "retry");
            default -> null;
        };
    }

    private String runInspectorPath(UUID runId, String traceId, String spanId) {
        List<String> params = new ArrayList<>();
        if (runId != null) {
            params.add("runId=" + runId);
        }
        if (hasText(traceId)) {
            params.add("traceId=" + traceId);
        }
        if (hasText(spanId)) {
            params.add("spanId=" + spanId);
        }
        return params.isEmpty() ? null : "/agentops/run-inspector?" + String.join("&", params);
    }

    private String firstListValue(List<String> values) {
        return values == null || values.isEmpty() ? null : values.getFirst();
    }

    private String toneForPriority(String priority) {
        if (containsAny(priority, "critical", "high", "p0", "p1")) {
            return "danger";
        }
        if (containsAny(priority, "medium", "p2")) {
            return "warning";
        }
        return "info";
    }

    private String textFrom(Map<String, Object> payload, String... keys) {
        if (payload == null || payload.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            Object value = payload.get(key);
            if (value != null && !value.toString().isBlank()) {
                return value.toString();
            }
        }
        return null;
    }

    private String eventKey(RunInspectorResponse.TraceEventDto event) {
        return normalize(firstNonBlank(event.eventType(), event.name(), "event")) + "-" + firstNonNull(event.offsetMs(), 0L);
    }

    private String timeLabel(OffsetDateTime timestamp) {
        return timestamp == null ? "-" : timestamp.format(TIME_FORMATTER);
    }

    private String formatDuration(Long durationMs) {
        if (durationMs == null) {
            return "н/д";
        }
        if (durationMs < 1000) {
            return durationMs + "ms";
        }
        long millis = durationMs % 1000;
        long totalSeconds = durationMs / 1000;
        long seconds = totalSeconds % 60;
        long minutes = (totalSeconds / 60) % 60;
        long hours = totalSeconds / 3600;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", hours, minutes, seconds, millis);
        }
        return String.format(Locale.ROOT, "%02d:%02d.%03d", minutes, seconds, millis);
    }

    private String formatInteger(Integer value) {
        return value == null ? "н/д" : String.format(Locale.ROOT, "%,d", value).replace(',', ' ');
    }

    private String formatInteger(int value) {
        return String.format(Locale.ROOT, "%,d", value).replace(',', ' ');
    }

    private String formatCost(BigDecimal value) {
        return value == null ? "н/д" : "$" + value.setScale(4, RoundingMode.HALF_UP).toPlainString();
    }

    private String formatPercent(BigDecimal value) {
        return value == null ? "н/д" : formatDecimal(value, 2) + "%";
    }

    private String formatDecimal(BigDecimal value, int scale) {
        if (value == null) {
            return "н/д";
        }
        return value.setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private String compactId(UUID id) {
        if (id == null) {
            return "unknown";
        }
        String value = id.toString();
        return value.length() <= 8 ? value : value.substring(0, 8);
    }

    private boolean isLive(String status) {
        return containsAny(status, "running", "progress", "queued", "pending", "paused", "retry_requested");
    }

    private boolean isSuccessfulStatus(String status) {
        return containsAny(status, "success", "successful", "completed", "pass", "passed", "accepted", "approved", "ok");
    }

    private boolean isFailedStatus(String status) {
        return containsAny(status, "fail", "failed", "failure", "error", "blocked", "violation", "cancel", "rejected");
    }

    private boolean containsAny(String value, String... needles) {
        if (!hasText(value)) {
            return false;
        }
        String normalized = normalize(value);
        for (String needle : needles) {
            if (needle != null && normalized.contains(normalize(needle))) {
                return true;
            }
        }
        return false;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private void addIfPresent(List<String> values, String value) {
        if (hasText(value)) {
            values.add(value);
        }
    }

    private <T> void addIfPresent(List<T> values, T value) {
        if (value != null) {
            values.add(value);
        }
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private <T> List<T> limit(List<T> values, int limit) {
        return values == null ? List.of() : values.stream().limit(limit).toList();
    }

    private int size(List<?> values) {
        return values == null ? 0 : values.size();
    }

    @SafeVarargs
    private <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private Long durationBetween(OffsetDateTime startedAt, OffsetDateTime finishedAt) {
        if (startedAt == null || finishedAt == null) {
            return null;
        }
        return Duration.between(startedAt, finishedAt).toMillis();
    }

    private record ThresholdHint(BigDecimal value, String sourceText) {
    }
}
