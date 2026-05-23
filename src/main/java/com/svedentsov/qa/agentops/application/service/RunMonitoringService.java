package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.RunMonitoringActionRequest;
import com.svedentsov.qa.agentops.api.dto.request.ReviewerInputRequest;
import com.svedentsov.qa.agentops.api.dto.request.RunMonitoringDecisionRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationPanelResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringActionResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringDecisionResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringRecentRunsResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunMonitoringResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderPipelineStepResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalCoverageMatrixResponse;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class RunMonitoringService {

    private static final int REFRESH_INTERVAL_SECONDS = 2;
    private static final Duration SNAPSHOT_CACHE_TTL = Duration.ofSeconds(2);
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final RunInspectorService runInspectorService;
    private final AgentEvaluationPanelService evaluationPanelService;
    private final AgentOpsScenarioBuilderService scenarioBuilderService;
    private final SignalCoverageMatrixService signalCoverageMatrixService;
    private final AgentOpsEvaluationRunRepository runRepository;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final RunInspectorRuntimePersistenceService runtimePersistenceService;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsAuditService auditService;
    private final Map<SnapshotCacheKey, SnapshotCacheEntry> snapshotCache = new ConcurrentHashMap<>();

    public Mono<RunMonitoringResponse> getSnapshot(UUID runId, UUID modelVersionId, UUID projectId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId обязателен"));
        }
        SnapshotCacheKey cacheKey = new SnapshotCacheKey(runId, modelVersionId, projectId);
        RunMonitoringResponse cachedSnapshot = cachedSnapshot(cacheKey);
        if (cachedSnapshot != null) {
            return Mono.just(cachedSnapshot);
        }

        Mono<RunInspectorResponse> inspectorMono = runInspectorService.getRunInspector(
                runId,
                modelVersionId,
                projectId,
                null,
                null,
                false
        );
        Mono<Optional<AgentEvaluationPanelResponse>> panelMono = evaluationPanelService.getPanel(
                        runId,
                        modelVersionId,
                        projectId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        false
                )
                .map(Optional::of)
                .onErrorReturn(Optional.empty());
        Mono<List<ScenarioBuilderPipelineStepResponse>> stepsMono = scenarioBuilderService.getRunSteps(runId)
                .onErrorReturn(List.of());

        return Mono.zip(inspectorMono, panelMono, stepsMono)
                .map(tuple -> buildSnapshot(runId, tuple.getT1(), tuple.getT2().orElse(null), tuple.getT3()))
                .doOnNext(snapshot -> snapshotCache.put(cacheKey, new SnapshotCacheEntry(snapshot, OffsetDateTime.now(ZoneOffset.UTC))));
    }

    public Mono<RunMonitoringRecentRunsResponse> listRecentRuns(UUID projectId, Integer limit) {
        int safeLimit = Math.max(1, Math.min(limit == null ? 12 : limit, 50));
        Instant end = Instant.now();
        Instant start = end.minus(Duration.ofDays(30));
        OffsetDateTime generatedAt = OffsetDateTime.now(ZoneOffset.UTC);
        return runReadModelRepository.findRuns(start, end, projectId, safeLimit)
                .map(this::recentRun)
                .collectList()
                .map(runs -> RunMonitoringRecentRunsResponse.builder()
                        .runs(runs)
                        .generatedAt(generatedAt)
                        .emptyReason(runs.isEmpty()
                                ? "За последние 30 дней AgentOps-прогоны не найдены."
                                : null)
                        .build());
    }

    public Mono<RunMonitoringDecisionResponse> submitDecision(UUID runId, RunMonitoringDecisionRequest request) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId обязателен"));
        }
        RunMonitoringDecisionRequest safeRequest = request == null
                ? RunMonitoringDecisionRequest.builder().build()
                : request;
        String decision = normalizeDecision(safeRequest.decision());
        Map<String, Object> provenance = new LinkedHashMap<>(safeRequest.provenance() == null ? Map.of() : safeRequest.provenance());
        provenance.putIfAbsent("source", "run_monitoring");

        ReviewerInputRequest reviewerInput = ReviewerInputRequest.builder()
                .projectId(safeRequest.projectId())
                .decision(decision)
                .comment(safeRequest.comment())
                .score(safeRequest.score())
                .reviewerId(safeRequest.reviewerId())
                .reviewedAt(safeRequest.reviewedAt())
                .qualityStatus(firstNonBlank(safeRequest.qualityStatus(), "high"))
                .usedMetricCodes(safeRequest.usedMetricCodes())
                .provenance(provenance)
                .createdBy(safeRequest.createdBy())
                .build();

        return signalCoverageMatrixService.recordReviewerInput(runId, reviewerInput)
                .flatMap(response -> applyDecisionToRun(runId, response.decision(), safeRequest)
                        .then(recordControlEvent(
                                runId,
                                "operator_decision",
                                response.decision(),
                                "completed",
                                safeRequest.comment(),
                                response.reviewerId(),
                                provenance
                        ))
                        .then(recordAudit(
                                safeRequest.projectId(),
                                runId,
                                "monitoring_decision_recorded",
                                firstNonBlank(response.reviewerId(), safeRequest.reviewerId(), safeRequest.createdBy()),
                                safeRequest.comment(),
                                response.decision(),
                                provenance
                        ))
                        .thenReturn(toDecisionResponse(response, "recorded")))
                .doOnNext(ignored -> evictCachedSnapshots(runId));
    }

    public Mono<RunMonitoringActionResponse> submitAction(UUID runId, RunMonitoringActionRequest request) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId обязателен"));
        }
        RunMonitoringActionRequest safeRequest = request == null
                ? RunMonitoringActionRequest.builder().build()
                : request;
        String action = normalizeAction(safeRequest.action());
        if ("pause".equals(action)) {
            return pauseRun(runId, safeRequest);
        }
        if ("resume".equals(action)) {
            return resumeRun(runId, safeRequest);
        }
        if ("cancel".equals(action)) {
            return cancelRun(runId, safeRequest);
        }
        if ("retry".equals(action)) {
            return markRetryRequested(runId, safeRequest);
        }
        if ("approve".equals(action)) {
            return submitDecision(runId, RunMonitoringDecisionRequest.builder()
                            .projectId(safeRequest.projectId())
                            .decision("accepted")
                            .comment(safeRequest.comment())
                            .reviewerId(safeRequest.actorId())
                            .qualityStatus("high")
                            .provenance(safeRequest.provenance())
                            .createdBy(safeRequest.createdBy())
                            .build())
                    .map(decision -> actionResponse(runId, action, "approved", "Решение утверждения сохранено."));
        }
        if ("reject".equals(action)) {
            return submitDecision(runId, RunMonitoringDecisionRequest.builder()
                            .projectId(safeRequest.projectId())
                            .decision("rejected")
                            .comment(safeRequest.comment())
                            .reviewerId(safeRequest.actorId())
                            .qualityStatus("needs_review")
                            .provenance(safeRequest.provenance())
                            .createdBy(safeRequest.createdBy())
                            .build())
                    .map(decision -> actionResponse(runId, action, "rejected", "Решение отклонения сохранено."));
        }
        throw new IllegalArgumentException("Неподдерживаемое действие мониторинга: " + safeRequest.action());
    }

    private Mono<RunMonitoringActionResponse> pauseRun(UUID runId, RunMonitoringActionRequest request) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Map<String, Object> provenance = actionProvenance(request);
        return actorResolver.resolve(request == null ? null : firstNonBlank(request.actorId(), request.createdBy()))
                .flatMap(actor -> runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("AgentOps-прогон не найден: " + runId)))
                .flatMap(run -> {
                    String status = normalizeStatus(run.getStatus());
                    if ("paused".equals(status)) {
                        return Mono.just(actionResponse(runId, "pause", "paused", "Прогон уже находится на паузе.", now));
                    }
                    if (!isActiveStatus(status)) {
                        return Mono.error(new IllegalArgumentException("Пауза доступна только для активного прогона."));
                    }
                    run.setStatus("paused");
                    run.setUpdatedAt(now);
                    return runRepository.save(run)
                            .then(recordControlEvent(
                                    runId,
                                    "operator_action",
                                    "pause",
                                    "paused",
                                    request == null ? null : request.comment(),
                                    actor,
                                    provenance
                            ))
                            .then(recordAudit(
                                    request == null ? null : request.projectId(),
                                    runId,
                                    "monitoring_pause_requested",
                                    actor,
                                    request == null ? null : request.comment(),
                                    "paused",
                                    provenance
                            ))
                            .thenReturn(actionResponse(runId, "pause", "paused", "Прогон поставлен на паузу.", now));
                }))
                .doOnNext(ignored -> evictCachedSnapshots(runId));
    }

    private Mono<RunMonitoringActionResponse> resumeRun(UUID runId, RunMonitoringActionRequest request) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Map<String, Object> provenance = actionProvenance(request);
        return actorResolver.resolve(request == null ? null : firstNonBlank(request.actorId(), request.createdBy()))
                .flatMap(actor -> runRepository.findById(runId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("AgentOps-прогон не найден: " + runId)))
                        .flatMap(run -> {
                            String status = normalizeStatus(run.getStatus());
                            if (!"paused".equals(status)) {
                                return Mono.error(new IllegalArgumentException("Возобновление доступно только для прогона на паузе."));
                            }
                            run.setStatus("running");
                            run.setUpdatedAt(now);
                            return runRepository.save(run)
                                    .then(recordControlEvent(
                                            runId,
                                            "operator_action",
                                            "resume",
                                            "running",
                                            request == null ? null : request.comment(),
                                            actor,
                                            provenance
                                    ))
                                    .then(recordAudit(
                                            request == null ? null : request.projectId(),
                                            runId,
                                            "monitoring_resume_requested",
                                            actor,
                                            request == null ? null : request.comment(),
                                            "running",
                                            provenance
                                    ))
                                    .thenReturn(actionResponse(runId, "resume", "running", "Прогон возобновлен.", now));
                        }))
                .doOnNext(ignored -> evictCachedSnapshots(runId));
    }

    private Mono<RunMonitoringActionResponse> cancelRun(UUID runId, RunMonitoringActionRequest request) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Map<String, Object> provenance = actionProvenance(request);
        return actorResolver.resolve(request == null ? null : firstNonBlank(request.actorId(), request.createdBy()))
                .flatMap(actor -> runRepository.findById(runId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("AgentOps-прогон не найден: " + runId)))
                        .flatMap(run -> {
                            String status = normalizeStatus(run.getStatus());
                            if (!isActiveStatus(status)) {
                                return Mono.error(new IllegalArgumentException("Отмена доступна только для активного прогона."));
                            }
                            run.setStatus("cancelled");
                            run.setVerdict("CANCELLED");
                            if (run.getCompletedAt() == null) {
                                run.setCompletedAt(now);
                            }
                            run.setUpdatedAt(now);
                            return runRepository.save(run)
                                    .then(recordControlEvent(
                                            runId,
                                            "operator_action",
                                            "cancel",
                                            "cancelled",
                                            request == null ? null : request.comment(),
                                            actor,
                                            provenance
                                    ))
                                    .then(recordAudit(
                                            request == null ? null : request.projectId(),
                                            runId,
                                            "monitoring_cancel_requested",
                                            actor,
                                            request == null ? null : request.comment(),
                                            "cancelled",
                                            provenance
                                    ))
                                    .thenReturn(actionResponse(runId, "cancel", "cancelled", "Прогон отменен.", now));
                        }))
                .doOnNext(ignored -> evictCachedSnapshots(runId));
    }

    private Mono<RunMonitoringActionResponse> markRetryRequested(UUID runId, RunMonitoringActionRequest request) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Map<String, Object> provenance = actionProvenance(request);
        return actorResolver.resolve(request == null ? null : firstNonBlank(request.actorId(), request.createdBy()))
                .flatMap(actor -> runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("AgentOps-прогон не найден: " + runId)))
                .flatMap(run -> {
                    if (!isFailedStatus(run.getStatus())) {
                        return Mono.error(new IllegalArgumentException("Повтор доступен только для ошибочного или отклоненного прогона."));
                    }
                    run.setStatus("retry_requested");
                    run.setUpdatedAt(now);
                    return runRepository.save(run)
                            .then(recordControlEvent(
                                    runId,
                                    "operator_action",
                                    "retry",
                                    "retry_requested",
                                    request == null ? null : request.comment(),
                                    actor,
                                    provenance
                            ))
                            .then(recordAudit(
                                    request == null ? null : request.projectId(),
                                    runId,
                                    "monitoring_retry_requested",
                                    actor,
                                    request == null ? null : request.comment(),
                                    "retry_requested",
                                    provenance
                            ))
                            .thenReturn(actionResponse(runId, "retry", "retry_requested", "Запрос на повтор зафиксирован.", now));
                }))
                .doOnNext(ignored -> evictCachedSnapshots(runId));
    }

    private Mono<Void> applyDecisionToRun(UUID runId, String decision, RunMonitoringDecisionRequest request) {
        String normalizedDecision = normalizeDecisionLabelCode(decision);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return runRepository.findById(runId)
                .flatMap(run -> {
                    applyDecisionStatus(run, normalizedDecision, now);
                    return runRepository.save(run);
                })
                .then();
    }

    private void applyDecisionStatus(AgentOpsEvaluationRun run, String decision, OffsetDateTime updatedAt) {
        if (run == null) {
            return;
        }
        switch (decision) {
            case "accepted" -> {
                run.setStatus("approved");
                if (!hasText(run.getVerdict())) {
                    run.setVerdict("APPROVED");
                }
            }
            case "rejected" -> {
                run.setStatus("rejected");
                run.setVerdict("REJECTED");
            }
            case "needs_changes" -> {
                run.setStatus("needs_changes");
                run.setVerdict("NEEDS_CHANGES");
            }
            case "overridden" -> {
                run.setStatus("overridden");
                if (!hasText(run.getVerdict())) {
                    run.setVerdict("OVERRIDDEN");
                }
            }
            default -> {
                return;
            }
        }
        if (run.getCompletedAt() == null) {
            run.setCompletedAt(updatedAt);
        }
        run.setUpdatedAt(updatedAt);
    }

    private Mono<Void> recordControlEvent(
            UUID runId,
            String eventType,
            String name,
            String status,
            String comment,
            String actorId,
            Map<String, Object> provenance
    ) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("actorId", actorId);
        payload.put("comment", comment);
        payload.put("provenance", provenance == null ? Map.of() : provenance);
        payload.values().removeIf(value -> value == null || value instanceof String text && text.isBlank());
        return runtimePersistenceService.recordRuntime(
                        List.of(),
                        List.of(RunInspectorRuntimePersistenceService.TraceEventCommand.builder()
                                .runId(runId)
                                .eventType(eventType)
                                .name(name)
                                .status(status)
                                .startedAt(now)
                                .completedAt(now)
                                .durationMs(0L)
                                .payload(payload)
                        .build()))
                .onErrorResume(ignored -> Mono.empty());
    }

    private Mono<Void> recordAudit(
            UUID projectId,
            UUID runId,
            String action,
            String actor,
            String comment,
            String status,
            Map<String, Object> provenance
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", status);
        details.put("comment", comment);
        details.put("provenance", provenance == null ? Map.of() : provenance);
        details.values().removeIf(value -> value == null || value instanceof String text && text.isBlank());
        return auditService.record(projectId, "agentops_run", runId, action, actor, details)
                .onErrorResume(ignored -> Mono.empty());
    }

    private Map<String, Object> actionProvenance(RunMonitoringActionRequest request) {
        Map<String, Object> provenance = new LinkedHashMap<>(request == null || request.provenance() == null
                ? Map.of()
                : request.provenance());
        provenance.putIfAbsent("source", "run_monitoring");
        if (request != null && hasText(request.createdBy())) {
            provenance.putIfAbsent("createdBy", request.createdBy());
        }
        return provenance;
    }

    private RunMonitoringActionResponse actionResponse(UUID runId, String action, String status, String message) {
        return actionResponse(runId, action, status, message, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private RunMonitoringActionResponse actionResponse(
            UUID runId,
            String action,
            String status,
            String message,
            OffsetDateTime recordedAt
    ) {
        return RunMonitoringActionResponse.builder()
                .runId(runId)
                .action(action)
                .status(status)
                .statusLabel(statusLabel(status))
                .message(message)
                .recordedAt(recordedAt)
                .build();
    }

    private RunMonitoringResponse buildSnapshot(
            UUID runId,
            RunInspectorResponse inspector,
            AgentEvaluationPanelResponse panel,
            List<ScenarioBuilderPipelineStepResponse> scenarioSteps
    ) {
        RunInspectorResponse.RunHeaderDto inspectorHeader = inspector == null ? null : inspector.runHeader();
        AgentEvaluationPanelResponse.HeaderDto panelHeader = panel == null ? null : panel.header();
        ProgressSignals progressSignals = extractProgressSignals(inspector);
        String status = normalizeStatus(firstNonBlank(
                panelHeader == null ? null : panelHeader.status(),
                inspectorHeader == null ? null : inspectorHeader.operationalStatus(),
                inspectorHeader == null ? null : inspectorHeader.status(),
                panelHeader == null ? null : panelHeader.verdict(),
                inspectorHeader == null ? null : inspectorHeader.verdict()
        ));
        boolean active = isActiveStatus(status);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime updatedAt = firstTime(
                panel == null || panel.pageMeta() == null ? null : panel.pageMeta().generatedAt(),
                inspectorHeader == null ? null : inspectorHeader.calculatedAt(),
                now
        );
        long freshnessSeconds = updatedAt == null ? 0 : Math.max(0, Duration.between(updatedAt, now).getSeconds());
        RunMonitoringResponse.HeaderDto header = RunMonitoringResponse.HeaderDto.builder()
                .runId(runId)
                .title("Мониторинг тестового прогона")
                .status(status)
                .statusLabel(statusLabel(status))
                .tone(toneForStatus(status))
                .active(active)
                .startedAt(firstTime(
                        panelHeader == null ? null : panelHeader.startedAt(),
                        inspectorHeader == null ? null : inspectorHeader.startedAt(),
                        null
                ))
                .updatedAt(updatedAt)
                .refreshIntervalSeconds(REFRESH_INTERVAL_SECONDS)
                .stale(active && freshnessSeconds > 8)
                .build();

        List<RunMonitoringResponse.PipelineStepDto> steps = buildPipelineSteps(scenarioSteps, inspector, status, progressSignals);
        Integer overallProgress = overallProgress(steps);
        List<String> blockers = blockers(panel, inspector);
        List<RunMonitoringResponse.ArtifactLinkDto> artifacts = artifacts(inspector, panel);
        List<RunMonitoringResponse.EventItemDto> events = eventLog(inspector, header);
        RunMonitoringResponse.PipelineComparisonDto pipelineComparison = pipelineComparison(scenarioSteps, steps, inspector);
        RunMonitoringResponse.DiagnosticsDto diagnostics = diagnostics(
                status,
                blockers,
                events,
                steps,
                panel,
                pipelineComparison
        );

        return RunMonitoringResponse.builder()
                .header(header)
                .metadata(metadata(header, inspector, panel, progressSignals))
                .eventLog(events)
                .timeline(RunMonitoringResponse.TimelineDto.builder()
                        .segments(segments(steps, header))
                        .ticks(ticks(steps, header))
                        .cursorTime(header.updatedAt())
                        .steps(steps)
                        .edges(edges(steps))
                        .activeView("timeline")
                        .overallProgressPercent(overallProgress)
                        .build())
                .currentTask(currentTask(steps, progressSignals, status))
                .metricRail(metricRail(panel, inspector, progressSignals, blockers))
                .actions(actions(status, header.active(), blockers, artifacts))
                .artifacts(artifacts)
                .decisionHistory(decisionHistory(inspector))
                .runComparison(runComparison(panel, inspector))
                .diagnostics(diagnostics)
                .pipelineComparison(pipelineComparison)
                .pageState(RunMonitoringResponse.PageStateDto.builder()
                        .generatedAt(now)
                        .terminal(!header.active())
                        .streamRecommended(header.active())
                        .freshnessSeconds(freshnessSeconds)
                        .streamMode(header.active() ? (header.stale() ? "stale" : "sse") : "terminal")
                        .emptyReason(null)
                        .warnings(pageWarnings(panel, inspector, scenarioSteps))
                        .build())
                .build();
    }

    private List<RunMonitoringResponse.MetaItemDto> metadata(
            RunMonitoringResponse.HeaderDto header,
            RunInspectorResponse inspector,
            AgentEvaluationPanelResponse panel,
            ProgressSignals progressSignals
    ) {
        RunInspectorResponse.RunHeaderDto inspectorHeader = inspector == null ? null : inspector.runHeader();
        AgentEvaluationPanelResponse.HeaderDto panelHeader = panel == null ? null : panel.header();
        String scenario = firstNonBlank(
                panelHeader == null ? null : panelHeader.scenario(),
                inspectorHeader == null ? null : inspectorHeader.scenario(),
                "-"
        );
        String agentName = firstNonBlank(
                panelHeader == null ? null : panelHeader.agentName(),
                inspectorHeader == null ? null : inspectorHeader.agentName(),
                "-"
        );
        String agentLevel = firstNonBlank(
                panelHeader == null ? null : panelHeader.agentLevel(),
                inspectorHeader == null ? null : inspectorHeader.agentLevel()
        );
        String model = firstNonBlank(
                panelHeader == null ? null : panelHeader.modelName(),
                inspectorHeader == null ? null : inspectorHeader.modelName(),
                "н/д"
        );
        Long durationMs = firstLong(
                panelHeader == null ? null : panelHeader.durationMs(),
                inspectorHeader == null ? null : inspectorHeader.durationMs(),
                header.startedAt() == null ? null : Duration.between(header.startedAt(), OffsetDateTime.now(ZoneOffset.UTC)).toMillis()
        );
        Integer totalTokens = firstInt(
                inspectorHeader == null ? null : inspectorHeader.totalTokens(),
                null
        );
        String tokensSecondary = tokensSecondary(inspectorHeader);
        BigDecimal cost = inspectorHeader == null ? null : inspectorHeader.costUsd();
        String promptVersion = metadataValue(
                inspector,
                panel,
                "promptVersion",
                "prompt_version",
                "promptVersionId",
                "prompt_version_id",
                "promptId",
                "prompt_id",
                "promptName",
                "prompt_name",
                "promptTemplate",
                "prompt_template"
        );
        String dataset = metadataValue(
                inspector,
                panel,
                "dataset",
                "datasetName",
                "dataset_name",
                "datasetId",
                "dataset_id",
                "sourceDataset",
                "source_dataset",
                "dataSource",
                "data_source"
        );

        List<RunMonitoringResponse.MetaItemDto> items = new ArrayList<>();
        items.add(meta("scenario", "Сценарий", scenario, null, "neutral"));
        items.add(meta("agent", "Агент", agentName, agentLevel, "neutral"));
        items.add(meta("model", "Модель", model, null, "neutral"));
        items.add(meta("promptVersion", "Версия промпта", firstNonBlank(promptVersion, "н/д"), null, "neutral"));
        items.add(meta(
                "dataset",
                "Датасет",
                firstNonBlank(dataset, "н/д"),
                progressSignals.totalItems() == null ? null : formatNumber(progressSignals.totalItems()) + " записей",
                "neutral"
        ));
        items.add(meta("duration", "Длительность", formatDuration(durationMs), header.active() ? "в процессе" : null, "neutral"));
        items.add(meta("tokens", "Токены", totalTokens == null ? "н/д" : formatNumber(totalTokens), tokensSecondary, "neutral"));
        items.add(meta("cost", "Стоимость", cost == null ? "н/д" : "$" + formatDecimal(cost, 4), null, "neutral"));
        items.add(meta("status", "Статус", header.statusLabel(), null, header.tone()));
        return items;
    }

    private List<RunMonitoringResponse.EventItemDto> eventLog(
            RunInspectorResponse inspector,
            RunMonitoringResponse.HeaderDto header
    ) {
        List<RunInspectorResponse.TraceEventDto> traceEvents = inspector == null || inspector.traceEvents() == null
                ? List.of()
                : inspector.traceEvents();
        if (traceEvents.isEmpty()) {
            return List.of();
        }
        return traceEvents.stream()
                .sorted(Comparator.comparing(event -> firstTime(event.startedAt(), event.completedAt(), OffsetDateTime.MIN)))
                .map(this::eventItem)
                .toList();
    }

    private RunMonitoringResponse.EventItemDto eventItem(RunInspectorResponse.TraceEventDto event) {
        OffsetDateTime timestamp = firstTime(event.startedAt(), event.completedAt(), OffsetDateTime.now(ZoneOffset.UTC));
        String status = normalizeStatus(event.status());
        String tone = toneForStatus(status);
        List<String> details = new ArrayList<>();
        if (hasText(event.eventType())) {
            details.add("Тип: " + event.eventType());
        }
        if (event.durationMs() != null) {
            details.add("Длительность: " + formatDuration(event.durationMs()));
        }
        if (event.payload() != null && !event.payload().isEmpty()) {
            event.payload().entrySet().stream()
                    .limit(2)
                    .forEach(entry -> details.add(entry.getKey() + ": " + compact(entry.getValue())));
        }
        return RunMonitoringResponse.EventItemDto.builder()
                .id(event.id() == null ? eventKey(event) : event.id().toString())
                .timestamp(timestamp)
                .timeLabel(timeLabel(timestamp))
                .severity(status)
                .category(eventCategory(event, status))
                .title(firstNonBlank(event.name(), event.eventType(), "Событие"))
                .details(details)
                .icon(iconForTone(tone))
                .tone(tone)
                .build();
    }

    private List<RunMonitoringResponse.PipelineStepDto> buildPipelineSteps(
            List<ScenarioBuilderPipelineStepResponse> scenarioSteps,
            RunInspectorResponse inspector,
            String runStatus,
            ProgressSignals progressSignals
    ) {
        if (scenarioSteps != null && !scenarioSteps.isEmpty()) {
            return scenarioSteps.stream()
                    .sorted(Comparator.comparingInt(ScenarioBuilderPipelineStepResponse::order))
                    .map(step -> mapScenarioStep(step, progressSignals))
                    .toList();
        }
        List<RunMonitoringResponse.PipelineStepDto> traceSteps = traceSteps(inspector, progressSignals);
        if (!traceSteps.isEmpty()) {
            return traceSteps;
        }
        return List.of();
    }

    private RunMonitoringResponse.PipelineStepDto mapScenarioStep(
            ScenarioBuilderPipelineStepResponse step,
            ProgressSignals progressSignals
    ) {
        String status = normalizeStatus(step.status());
        boolean active = isStepActive(status);
        Integer progress = active && progressSignals.percent() != null
                ? progressSignals.percent()
                : progressFromStep(step.metrics(), status);
        List<RunMonitoringResponse.CounterDto> counters = countersFromMetrics(step.metrics());
        if (active) {
            counters = mergeProgressCounters(counters, progressSignals);
        }
        return RunMonitoringResponse.PipelineStepDto.builder()
                .id(firstNonBlank(step.stepKey(), step.id() == null ? null : step.id().toString()))
                .order(step.order())
                .title(firstNonBlank(step.title(), step.stepKey(), "Шаг " + step.order()))
                .description(step.description())
                .status(status)
                .statusLabel(statusLabel(status))
                .tone(toneForStatus(status))
                .details(stepDetails(step.description(), status, step.durationMs(), counters))
                .progressPercent(progress)
                .startedAt(step.startedAt())
                .finishedAt(step.finishedAt())
                .durationMs(step.durationMs())
                .counters(counters)
                .active(active)
                .blocked(isFailedStatus(status) || hasText(step.errorMessage()))
                .build();
    }

    private List<RunMonitoringResponse.PipelineStepDto> traceSteps(
            RunInspectorResponse inspector,
            ProgressSignals progressSignals
    ) {
        List<RunInspectorResponse.TraceEventDto> events = inspector == null || inspector.traceEvents() == null
                ? List.of()
                : inspector.traceEvents();
        return events.stream()
                .sorted(Comparator.comparing(event -> firstTime(event.startedAt(), event.completedAt(), OffsetDateTime.MIN)))
                .limit(7)
                .map(event -> {
                    int order = events.indexOf(event) + 1;
                    String status = normalizeStatus(event.status());
                    boolean active = isStepActive(status);
                    return RunMonitoringResponse.PipelineStepDto.builder()
                            .id(event.id() == null ? "trace-" + order : event.id().toString())
                            .order(order)
                            .title(firstNonBlank(event.name(), event.eventType(), "Шаг " + order))
                            .description(event.eventType())
                            .status(status)
                            .statusLabel(statusLabel(status))
                            .tone(toneForStatus(status))
                            .details(stepDetails(event.eventType(), status, event.durationMs(), active ? mergeProgressCounters(List.of(), progressSignals) : List.of()))
                            .progressPercent(active && progressSignals.percent() != null ? progressSignals.percent() : progressFromStatus(status))
                            .startedAt(event.startedAt())
                            .finishedAt(event.completedAt())
                            .durationMs(event.durationMs())
                            .counters(active ? mergeProgressCounters(List.of(), progressSignals) : List.of())
                            .active(active)
                            .blocked(isFailedStatus(status))
                            .build();
                })
                .toList();
    }

    private RunMonitoringResponse.CurrentTaskDto currentTask(
            List<RunMonitoringResponse.PipelineStepDto> steps,
            ProgressSignals progressSignals,
            String runStatus
    ) {
        Optional<RunMonitoringResponse.PipelineStepDto> activeStep = steps.stream()
                .filter(RunMonitoringResponse.PipelineStepDto::active)
                .findFirst();
        if (activeStep.isPresent()) {
            RunMonitoringResponse.PipelineStepDto step = activeStep.get();
            return RunMonitoringResponse.CurrentTaskDto.builder()
                    .stepId(step.id())
                    .title(step.title())
                    .description(firstNonBlank(
                            step.description(),
                            progressSignals.processedItems() == null || progressSignals.totalItems() == null
                                    ? "Выполняется текущий шаг."
                                    : "Обработка пакета " + progressSignals.processedItems() + " из " + progressSignals.totalItems()
                    ))
                    .progressPercent(step.progressPercent())
                    .processedItems(progressSignals.processedItems())
                    .totalItems(progressSignals.totalItems())
                    .estimatedRemainingMs(progressSignals.estimatedRemainingMs())
                    .visible(true)
                    .build();
        }
        if (isReviewStatus(runStatus)) {
            return RunMonitoringResponse.CurrentTaskDto.builder()
                    .stepId("approval")
                    .title("Ожидание утверждения")
                    .description("Требуется ручное решение оператора.")
                    .progressPercent(100)
                    .visible(true)
                    .build();
        }
        if (isActiveStatus(runStatus) && (progressSignals.percent() != null
                || progressSignals.processedItems() != null
                || progressSignals.totalItems() != null)) {
            return RunMonitoringResponse.CurrentTaskDto.builder()
                    .stepId("runtime-progress")
                    .title("Прогон выполняется")
                    .description(progressSignals.processedItems() == null || progressSignals.totalItems() == null
                            ? "Получены сигналы выполнения прогресса без детализации шагов."
                            : "Обработка пакета " + progressSignals.processedItems() + " из " + progressSignals.totalItems())
                    .progressPercent(progressSignals.percent())
                    .processedItems(progressSignals.processedItems())
                    .totalItems(progressSignals.totalItems())
                    .estimatedRemainingMs(progressSignals.estimatedRemainingMs())
                    .visible(true)
                    .build();
        }
        return RunMonitoringResponse.CurrentTaskDto.builder()
                .visible(false)
                .progressPercent(overallProgress(steps))
                .build();
    }

    private RunMonitoringResponse.MetricRailDto metricRail(
            AgentEvaluationPanelResponse panel,
            RunInspectorResponse inspector,
            ProgressSignals progressSignals,
            List<String> blockers
    ) {
        List<RunMonitoringResponse.MetricTileDto> tiles = new ArrayList<>();
        tiles.add(metricTile(
                "confidence",
                "Уверенность",
                confidenceValue(panel, inspector),
                null,
                deltaFor(panel, "confidence"),
                "к базовой линии",
                toneForDelta(deltaNumber(panel, "confidence"), true),
                "Доля уверенности итогового результата с учетом оценочной карты, сигналов качества и данных инспектора.",
                metricSourceLabel(panel, inspector, "confidence"),
                metricSourceObservedAt(panel, inspector, "confidence"),
                metricMissingReason(inspector, "confidence"),
                "Выше лучше",
                sparklineFor(panel, "confidence")
        ));
        tiles.add(metricTile(
                "latency_p95",
                "Задержка p95",
                latencyValue(panel, inspector),
                null,
                deltaFor(panel, "latency"),
                "к базовой линии",
                toneForDelta(deltaNumber(panel, "latency"), false),
                "95-й перцентиль задержки или фактическая длительность прогона, если p95 недоступен.",
                metricSourceLabel(panel, inspector, "latency"),
                metricSourceObservedAt(panel, inspector, "latency", "p95"),
                metricMissingReason(inspector, "latency", "p95"),
                "Ниже лучше",
                sparklineFor(panel, "latency")
        ));
        tiles.add(metricTile(
                "format_errors",
                "Ошибки формата",
                progressSignals.formatErrors() == null ? formatErrorValue(panel) : String.valueOf(progressSignals.formatErrors()),
                null,
                deltaFor(panel, "format"),
                "к базовой линии",
                toneForDelta(deltaNumber(panel, "format"), false),
                "Количество ошибок формата из сигналов выполнения или проверок качества.",
                metricSourceLabel(panel, inspector, "format"),
                metricSourceObservedAt(panel, inspector, "format"),
                metricMissingReason(inspector, "format"),
                "Ниже лучше",
                sparklineFor(panel, "format")
        ));
        tiles.add(metricTile(
                "hallucination_risk",
                "Риск галлюцинаций",
                hallucinationValue(panel, inspector),
                null,
                deltaFor(panel, "hallucination"),
                "к базовой линии",
                toneForDelta(deltaNumber(panel, "hallucination"), false),
                "Оценка риска галлюцинаций из панели качества или влияния метрик инспектора.",
                metricSourceLabel(panel, inspector, "hallucination"),
                metricSourceObservedAt(panel, inspector, "hallucination"),
                metricMissingReason(inspector, "hallucination"),
                "Ниже лучше",
                sparklineFor(panel, "hallucination")
        ));
        return RunMonitoringResponse.MetricRailDto.builder()
                .tiles(tiles)
                .baselineComparison(baselineComparison(panel, progressSignals))
                .blockers(blockers)
                .build();
    }

    private RunMonitoringResponse.ActionPanelDto actions(
            String status,
            boolean active,
            List<String> blockers,
            List<RunMonitoringResponse.ArtifactLinkDto> artifacts
    ) {
        boolean failed = isFailedStatus(status);
        boolean review = isReviewStatus(status);
        boolean paused = "paused".equals(normalizeStatus(status));
        boolean terminal = !active;
        boolean hasBlockers = blockers != null && !blockers.isEmpty();
        return RunMonitoringResponse.ActionPanelDto.builder()
                .pause(action("pause", "Пауза", "Pause", true, active && !paused,
                        paused ? "Прогон уже находится на паузе."
                                : active ? null : "Пауза доступна только для активного прогона.",
                        "info"))
                .resume(action("resume", "Возобновить", "Play", true, paused,
                        paused ? null : "Возобновление доступно только для прогона на паузе.",
                        "info"))
                .cancel(action("cancel", "Отменить", "CircleX", true, active,
                        active ? null : "Отмена доступна только для активного прогона.",
                        "danger"))
                .retry(action("retry", "Повторить", "RotateCcw", true, failed,
                        failed ? null : "Повтор доступен только для ошибочного прогона.", "neutral"))
                .approve(action("approve", "Утвердить", "Check", true, terminal && !failed && !hasBlockers,
                        active ? "Дождитесь завершения прогона."
                                : failed ? "Нельзя утвердить ошибочный прогон."
                                : hasBlockers ? "Есть блокирующие проверки."
                                : null,
                        "success"))
                .reject(action("reject", "Отклонить", "X", true, terminal && (failed || review || hasBlockers || isCompletedStatus(status)),
                        active ? "Дождитесь завершения прогона." : null, "danger"))
                .scenarioDraft(action("scenarioDraft", "Создать сценарий", "FilePlus2", true, terminal,
                        active ? "Дождитесь завершения прогона." : null, "info"))
                .artifacts(action("artifacts", "Открыть артефакты", "FolderOpen", true, artifacts != null && !artifacts.isEmpty(),
                        artifacts == null || artifacts.isEmpty() ? "Артефакты для прогона не найдены." : null, "neutral"))
                .build();
    }

    private List<RunMonitoringResponse.ArtifactLinkDto> artifacts(
            RunInspectorResponse inspector,
            AgentEvaluationPanelResponse panel
    ) {
        Map<String, RunMonitoringResponse.ArtifactLinkDto> links = new LinkedHashMap<>();
        if (inspector != null && inspector.evidence() != null) {
            for (RunInspectorResponse.EvidenceDto item : inspector.evidence()) {
                String id = item.id() == null ? firstNonBlank(item.uri(), item.name(), "inspector-artifact-" + links.size()) : item.id().toString();
                links.putIfAbsent(id, RunMonitoringResponse.ArtifactLinkDto.builder()
                        .id(id)
                        .name(firstNonBlank(item.name(), item.uri(), "артефакт"))
                        .artifactType(item.artifactType())
                        .uri(item.uri())
                        .source("inspector")
                        .createdAt(item.createdAt())
                        .build());
            }
        }
        if (panel != null && panel.artifacts() != null) {
            for (AgentEvaluationPanelResponse.ArtifactDto item : panel.artifacts()) {
                String id = item.id() == null ? firstNonBlank(item.uri(), item.name(), "panel-artifact-" + links.size()) : item.id().toString();
                links.putIfAbsent(id, RunMonitoringResponse.ArtifactLinkDto.builder()
                        .id(id)
                        .name(firstNonBlank(item.name(), item.uri(), "артефакт"))
                        .artifactType(item.artifactType())
                        .uri(item.uri())
                        .source(firstNonBlank(item.source(), "evaluation_panel"))
                        .createdAt(item.createdAt())
                        .build());
            }
        }
        return List.copyOf(links.values());
    }

    private String metadataValue(
            RunInspectorResponse inspector,
            AgentEvaluationPanelResponse panel,
            String... keys
    ) {
        AgentEvaluationPanelResponse.DataTabsDto dataTabs = panel == null ? null : panel.dataTabs();
        String direct = firstNonBlank(
                signalValueByCode(inspector == null ? null : inspector.rawSignals(), keys),
                signalValueByCode(inspector == null ? null : inspector.derivedSignals(), keys),
                extractedSignalValueByCode(inspector == null ? null : inspector.extractedSignals(), keys),
                signalValueByCode(dataTabs == null ? null : dataTabs.rawSignals(), keys),
                signalValueByCode(dataTabs == null ? null : dataTabs.derivedSignals(), keys),
                extractedSignalValueByCode(dataTabs == null ? null : dataTabs.extractedSignals(), keys)
        );
        if (hasText(direct)) {
            return direct;
        }

        List<Map<String, Object>> maps = new ArrayList<>();
        if (inspector != null) {
            addSignalMetadata(maps, inspector.rawSignals());
            addSignalMetadata(maps, inspector.derivedSignals());
            addTraceMetadata(maps, inspector.traceEvents());
            addToolCallMetadata(maps, inspector.toolCalls());
            addEvidenceMetadata(maps, inspector.evidence());
            addMetricMetadata(maps, inspector.metricsImpact());
            addExtractedSignalMetadata(maps, inspector.extractedSignals());
            if (inspector.selectedContext() != null) {
                addSignalMetadata(maps, inspector.selectedContext().signal() == null
                        ? List.of()
                        : List.of(inspector.selectedContext().signal()));
                addMetricMetadata(maps, inspector.selectedContext().metric() == null
                        ? List.of()
                        : List.of(inspector.selectedContext().metric()));
                addTraceMetadata(maps, inspector.selectedContext().traceEvents());
                addEvidenceMetadata(maps, inspector.selectedContext().evidence());
            }
        }
        if (panel != null) {
            if (panel.dataTabs() != null) {
                addMap(maps, panel.dataTabs().input());
                addMap(maps, panel.dataTabs().output());
                addSignalMetadata(maps, panel.dataTabs().rawSignals());
                addSignalMetadata(maps, panel.dataTabs().derivedSignals());
                addMetricMetadata(maps, panel.dataTabs().metricsImpact());
                addExtractedSignalMetadata(maps, panel.dataTabs().extractedSignals());
                if (panel.dataTabs().selectedContext() != null) {
                    addSignalMetadata(maps, panel.dataTabs().selectedContext().signal() == null
                            ? List.of()
                            : List.of(panel.dataTabs().selectedContext().signal()));
                    addMetricMetadata(maps, panel.dataTabs().selectedContext().metric() == null
                            ? List.of()
                            : List.of(panel.dataTabs().selectedContext().metric()));
                    addTraceMetadata(maps, panel.dataTabs().selectedContext().traceEvents());
                    addEvidenceMetadata(maps, panel.dataTabs().selectedContext().evidence());
                }
            }
            if (panel.trace() != null) {
                addPanelTraceMetadata(maps, panel.trace().timeline());
                addPanelToolCallMetadata(maps, panel.trace().toolCalls());
            }
            addPanelArtifactMetadata(maps, panel.artifacts());
        }

        return maps.stream()
                .map(map -> valueFromMap(map, 0, keys))
                .filter(this::hasText)
                .findFirst()
                .orElse(null);
    }

    private String signalValueByCode(List<RunInspectorResponse.SignalValueDto> signals, String... keys) {
        if (signals == null) {
            return null;
        }
        return signals.stream()
                .filter(signal -> signal != null && metadataKeyMatches(signal.code(), keys))
                .map(signal -> textValue(signal.value()))
                .filter(this::hasText)
                .findFirst()
                .orElse(null);
    }

    private String extractedSignalValueByCode(List<RunInspectorResponse.ExtractedSignalRowDto> signals, String... keys) {
        if (signals == null) {
            return null;
        }
        return signals.stream()
                .filter(signal -> signal != null && metadataKeyMatches(signal.signalCode(), keys))
                .map(signal -> firstNonBlank(
                        textValue(signal.rawValue()),
                        signal.rawValuePreview(),
                        valueFromMap(signal.payload(), 0, keys),
                        valueFromMap(signal.provenance(), 0, keys)
                ))
                .filter(this::hasText)
                .findFirst()
                .orElse(null);
    }

    private void addSignalMetadata(List<Map<String, Object>> maps, List<RunInspectorResponse.SignalValueDto> signals) {
        if (signals == null) {
            return;
        }
        for (RunInspectorResponse.SignalValueDto signal : signals) {
            if (signal == null) {
                continue;
            }
            addMap(maps, signal.provenance());
            Map<String, Object> valueMap = new LinkedHashMap<>();
            valueMap.put("code", signal.code());
            valueMap.put("value", signal.value());
            valueMap.put("source", signal.source());
            addMap(maps, valueMap);
        }
    }

    private void addTraceMetadata(List<Map<String, Object>> maps, List<RunInspectorResponse.TraceEventDto> events) {
        if (events == null) {
            return;
        }
        events.stream()
                .map(RunInspectorResponse.TraceEventDto::payload)
                .forEach(payload -> addMap(maps, payload));
    }

    private void addToolCallMetadata(List<Map<String, Object>> maps, List<RunInspectorResponse.ToolCallDto> calls) {
        if (calls == null) {
            return;
        }
        calls.stream()
                .map(RunInspectorResponse.ToolCallDto::payload)
                .forEach(payload -> addMap(maps, payload));
    }

    private void addEvidenceMetadata(List<Map<String, Object>> maps, List<RunInspectorResponse.EvidenceDto> evidence) {
        if (evidence == null) {
            return;
        }
        evidence.stream()
                .map(RunInspectorResponse.EvidenceDto::metadata)
                .forEach(metadata -> addMap(maps, metadata));
    }

    private void addMetricMetadata(List<Map<String, Object>> maps, List<RunInspectorResponse.MetricImpactDto> metrics) {
        if (metrics == null) {
            return;
        }
        metrics.stream()
                .map(RunInspectorResponse.MetricImpactDto::provenance)
                .forEach(provenance -> addMap(maps, provenance));
    }

    private void addExtractedSignalMetadata(List<Map<String, Object>> maps, List<RunInspectorResponse.ExtractedSignalRowDto> signals) {
        if (signals == null) {
            return;
        }
        for (RunInspectorResponse.ExtractedSignalRowDto signal : signals) {
            if (signal == null) {
                continue;
            }
            addMap(maps, signal.payload());
            addMap(maps, signal.provenance());
        }
    }

    private void addPanelTraceMetadata(List<Map<String, Object>> maps, List<AgentEvaluationPanelResponse.TraceTimelineRowDto> events) {
        if (events == null) {
            return;
        }
        events.stream()
                .map(AgentEvaluationPanelResponse.TraceTimelineRowDto::payload)
                .forEach(payload -> addMap(maps, payload));
    }

    private void addPanelToolCallMetadata(List<Map<String, Object>> maps, List<AgentEvaluationPanelResponse.ToolCallRowDto> calls) {
        if (calls == null) {
            return;
        }
        calls.stream()
                .map(AgentEvaluationPanelResponse.ToolCallRowDto::payload)
                .forEach(payload -> addMap(maps, payload));
    }

    private void addPanelArtifactMetadata(List<Map<String, Object>> maps, List<AgentEvaluationPanelResponse.ArtifactDto> artifacts) {
        if (artifacts == null) {
            return;
        }
        artifacts.stream()
                .map(AgentEvaluationPanelResponse.ArtifactDto::metadata)
                .forEach(metadata -> addMap(maps, metadata));
    }

    private void addMap(List<Map<String, Object>> maps, Map<String, Object> values) {
        if (values != null && !values.isEmpty()) {
            maps.add(values);
        }
    }

    private String valueFromMap(Map<String, Object> values, int depth, String... keys) {
        if (values == null || values.isEmpty() || depth > 2) {
            return null;
        }
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            if (metadataKeyMatches(entry.getKey(), keys)) {
                String text = textValue(entry.getValue());
                if (hasText(text)) {
                    return text;
                }
            }
        }
        for (Object value : values.values()) {
            String nested = nestedMetadataValue(value, depth + 1, keys);
            if (hasText(nested)) {
                return nested;
            }
        }
        return null;
    }

    private String nestedMetadataValue(Object value, int depth, String... keys) {
        if (value instanceof Map<?, ?> map) {
            return valueFromMap(stringObjectMap(map), depth, keys);
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                String nested = nestedMetadataValue(item, depth, keys);
                if (hasText(nested)) {
                    return nested;
                }
            }
        }
        return null;
    }

    private Map<String, Object> stringObjectMap(Map<?, ?> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key != null) {
                result.put(key.toString(), value);
            }
        });
        return result;
    }

    private String textValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            return firstNonBlank(
                    textValue(map.get("label")),
                    textValue(map.get("name")),
                    textValue(map.get("title")),
                    textValue(map.get("id")),
                    textValue(map.get("value")),
                    textValue(map.get("code"))
            );
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                String text = textValue(item);
                if (hasText(text)) {
                    return text;
                }
            }
            return null;
        }
        String text = value.toString().trim();
        return isMetadataBlank(text) ? null : text;
    }

    private boolean isMetadataBlank(String value) {
        String normalized = normalize(value);
        return normalized.isBlank()
                || "-".equals(normalized)
                || "n_a".equals(normalized)
                || "na".equals(normalized)
                || "null".equals(normalized)
                || "unknown".equals(normalized)
                || "неизвестно".equals(normalized)
                || "н_д".equals(normalized);
    }

    private boolean metadataKeyMatches(String actual, String... expected) {
        String actualKey = canonicalKey(actual);
        if (actualKey.isBlank() || expected == null) {
            return false;
        }
        for (String key : expected) {
            String expectedKey = canonicalKey(key);
            if (!expectedKey.isBlank() && (actualKey.equals(expectedKey) || (expectedKey.length() >= 8 && actualKey.contains(expectedKey)))) {
                return true;
            }
        }
        return false;
    }

    private String canonicalKey(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("[^\\p{IsAlphabetic}\\p{IsDigit}]", "");
    }

    private ProgressSignals extractProgressSignals(RunInspectorResponse inspector) {
        List<RunInspectorResponse.SignalValueDto> signals = Stream.concat(
                        inspector == null || inspector.rawSignals() == null ? Stream.empty() : inspector.rawSignals().stream(),
                        inspector == null || inspector.derivedSignals() == null ? Stream.empty() : inspector.derivedSignals().stream()
                )
                .toList();
        Long processed = longSignal(signals, RunMonitoringSignalCodes.PROCESSED_ITEMS_ALIASES);
        Long total = longSignal(signals, RunMonitoringSignalCodes.TOTAL_ITEMS_ALIASES);
        Integer percent = intSignal(signals, RunMonitoringSignalCodes.CURRENT_STEP_PERCENT_ALIASES);
        if (percent == null && processed != null && total != null && total > 0) {
            percent = clampPercent(BigDecimal.valueOf(processed)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(total), 0, RoundingMode.HALF_UP)
                    .intValue());
        }
        return new ProgressSignals(
                processed,
                total,
                longSignal(signals, RunMonitoringSignalCodes.ESTIMATED_REMAINING_MS_ALIASES),
                percent == null ? null : clampPercent(percent),
                longSignal(signals, RunMonitoringSignalCodes.FORMAT_ERROR_COUNT_ALIASES),
                longSignal(signals, RunMonitoringSignalCodes.FORMAT_WARNING_COUNT_ALIASES),
                decimalSignal(signals, RunMonitoringSignalCodes.MATCHING_QUALITY_SCORE_ALIASES),
                decimalSignal(signals, RunMonitoringSignalCodes.MATCHING_QUALITY_DELTA_PERCENT_ALIASES)
        );
    }

    private List<RunMonitoringResponse.CounterDto> countersFromMetrics(Map<String, Object> metrics) {
        if (metrics == null || metrics.isEmpty()) {
            return List.of();
        }
        List<RunMonitoringResponse.CounterDto> counters = new ArrayList<>();
        addMetricCounter(counters, metrics, RunMonitoringSignalCodes.PROCESSED_ITEMS, "Обработано");
        addMetricCounter(counters, metrics, RunMonitoringSignalCodes.TOTAL_ITEMS, "Всего");
        addMetricCounter(counters, metrics, "errors", "Ошибки");
        addMetricCounter(counters, metrics, "warnings", "Предупреждения");
        return counters;
    }

    private List<RunMonitoringResponse.CounterDto> mergeProgressCounters(
            List<RunMonitoringResponse.CounterDto> counters,
            ProgressSignals progressSignals
    ) {
        List<RunMonitoringResponse.CounterDto> result = new ArrayList<>(counters == null ? List.of() : counters);
        if (progressSignals.processedItems() != null && progressSignals.totalItems() != null) {
            result.add(counter("items", "Пакет", progressSignals.processedItems() + " / " + progressSignals.totalItems(), "info"));
        }
        if (progressSignals.formatErrors() != null) {
            result.add(counter("format_errors", "Ошибки", String.valueOf(progressSignals.formatErrors()), progressSignals.formatErrors() > 0 ? "danger" : "success"));
        }
        if (progressSignals.formatWarnings() != null) {
            result.add(counter("format_warnings", "Предупреждения", String.valueOf(progressSignals.formatWarnings()), progressSignals.formatWarnings() > 0 ? "warning" : "success"));
        }
        return result.stream()
                .limit(4)
                .toList();
    }

    private List<RunMonitoringResponse.TimelineSegmentDto> segments(
            List<RunMonitoringResponse.PipelineStepDto> steps,
            RunMonitoringResponse.HeaderDto header
    ) {
        return steps.stream()
                .map(step -> RunMonitoringResponse.TimelineSegmentDto.builder()
                        .id("segment-" + step.id())
                        .stepId(step.id())
                        .startedAt(step.startedAt() == null ? header.startedAt() : step.startedAt())
                        .finishedAt(step.finishedAt())
                        .tone(step.tone())
                        .progressPercent(step.progressPercent())
                        .build())
                .toList();
    }

    private List<RunMonitoringResponse.TimelineTickDto> ticks(
            List<RunMonitoringResponse.PipelineStepDto> steps,
            RunMonitoringResponse.HeaderDto header
    ) {
        OffsetDateTime start = steps.stream()
                .map(RunMonitoringResponse.PipelineStepDto::startedAt)
                .filter(time -> time != null)
                .min(OffsetDateTime::compareTo)
                .orElse(header.startedAt());
        if (start == null) {
            start = OffsetDateTime.now(ZoneOffset.UTC);
        }
        OffsetDateTime end = steps.stream()
                .flatMap(step -> Stream.of(step.finishedAt(), step.startedAt()))
                .filter(time -> time != null)
                .max(OffsetDateTime::compareTo)
                .orElse(OffsetDateTime.now(ZoneOffset.UTC));
        long seconds = Math.max(60, Duration.between(start, end).getSeconds());
        List<RunMonitoringResponse.TimelineTickDto> ticks = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            OffsetDateTime tick = start.plusSeconds(seconds * i / 5);
            ticks.add(RunMonitoringResponse.TimelineTickDto.builder()
                    .timestamp(tick)
                    .label(timeLabel(tick))
                    .build());
        }
        return ticks;
    }

    private List<RunMonitoringResponse.PipelineEdgeDto> edges(List<RunMonitoringResponse.PipelineStepDto> steps) {
        List<RunMonitoringResponse.PipelineEdgeDto> edges = new ArrayList<>();
        for (int i = 1; i < steps.size(); i++) {
            RunMonitoringResponse.PipelineStepDto previous = steps.get(i - 1);
            RunMonitoringResponse.PipelineStepDto current = steps.get(i);
            edges.add(RunMonitoringResponse.PipelineEdgeDto.builder()
                    .id(previous.id() + "-" + current.id())
                    .sourceStepId(previous.id())
                    .targetStepId(current.id())
                    .tone(previous.blocked() ? "danger" : "neutral")
                    .build());
        }
        return edges;
    }

    private List<String> blockers(AgentEvaluationPanelResponse panel, RunInspectorResponse inspector) {
        List<String> blockers = new ArrayList<>();
        if (panel != null && panel.verdictRail() != null && panel.verdictRail().blockers() != null) {
            blockers.addAll(panel.verdictRail().blockers());
        }
        if (panel != null && panel.qualityChecks() != null) {
            panel.qualityChecks().stream()
                    .filter(AgentEvaluationPanelResponse.QualityCheckRowDto::blocking)
                    .map(AgentEvaluationPanelResponse.QualityCheckRowDto::name)
                    .filter(this::hasText)
                    .forEach(blockers::add);
        }
        if (inspector != null && inspector.triggeredChecks() != null) {
            inspector.triggeredChecks().stream()
                    .filter(check -> "blocking".equalsIgnoreCase(check.severity()) || "failed".equalsIgnoreCase(check.status()))
                    .map(RunInspectorResponse.TriggeredCheckDto::name)
                    .filter(this::hasText)
                    .forEach(blockers::add);
        }
        return blockers.stream().distinct().toList();
    }

    private List<String> pageWarnings(
            AgentEvaluationPanelResponse panel,
            RunInspectorResponse inspector,
            List<ScenarioBuilderPipelineStepResponse> scenarioSteps
    ) {
        List<String> warnings = new ArrayList<>();
        if (panel == null) {
            warnings.add("Панель оценки недоступна, часть метрик показана из инспектора.");
        }
        if ((scenarioSteps == null || scenarioSteps.isEmpty()) && (inspector == null || inspector.traceEvents() == null || inspector.traceEvents().isEmpty())) {
            warnings.add("Сценарные шаги и события трассировки не найдены; показано фактическое состояние прогона без синтетической цепочки.");
        }
        if (panel != null && (panel.baselineComparison() == null || panel.baselineComparison().isEmpty())) {
            warnings.add("Сравнение с базовой линией отсутствует; дельты показаны только там, где есть фактическая история или сигналы выполнения.");
        }
        if (inspector != null && (inspector.metricsImpact() == null || inspector.metricsImpact().isEmpty())
                && (panel == null || panel.qualityChecks() == null || panel.qualityChecks().isEmpty())) {
            warnings.add("Влияние метрик и проверки качества не найдены; часть метрик помечена как н/д с явной причиной.");
        }
        if (inspector != null && (inspector.evidence() == null || inspector.evidence().isEmpty())
                && (panel == null || panel.artifacts() == null || panel.artifacts().isEmpty())) {
            warnings.add("Артефакты доказательств для прогона не найдены; действия с артефактами отключены.");
        }
        warnings.addAll(traceIntegrityWarnings(inspector));
        return warnings;
    }

    private List<String> traceIntegrityWarnings(RunInspectorResponse inspector) {
        if (inspector == null || inspector.traceEvents() == null || inspector.traceEvents().isEmpty()) {
            return List.of();
        }
        List<String> warnings = new ArrayList<>();
        long withoutTraceId = inspector.traceEvents().stream().filter(event -> !hasText(event.traceId())).count();
        long withoutSpanId = inspector.traceEvents().stream().filter(event -> !hasText(event.spanId())).count();
        long withoutStartedAt = inspector.traceEvents().stream().filter(event -> event.startedAt() == null).count();
        long childWithoutTrace = inspector.traceEvents().stream()
                .filter(event -> hasText(event.parentSpanId()) && !hasText(event.traceId()))
                .count();
        if (withoutTraceId > 0) {
            warnings.add("Трассировка содержит события без traceId: " + withoutTraceId + ".");
        }
        if (withoutSpanId > 0) {
            warnings.add("Трассировка содержит события без spanId: " + withoutSpanId + ".");
        }
        if (withoutStartedAt > 0) {
            warnings.add("Трассировка содержит события без времени старта: " + withoutStartedAt + ".");
        }
        if (childWithoutTrace > 0) {
            warnings.add("Найдены дочерние span-события без traceId: " + childWithoutTrace + ".");
        }
        return warnings.stream().limit(4).toList();
    }

    private List<RunMonitoringResponse.DecisionHistoryDto> decisionHistory(RunInspectorResponse inspector) {
        List<RunInspectorResponse.SignalValueDto> reviewerSignals = allSignals(inspector).stream()
                .filter(signal -> signal != null && normalize(signal.code()).startsWith("reviewer_"))
                .sorted(Comparator.comparing(signal -> firstTime(signal.observedAt(), OffsetDateTime.MIN), Comparator.reverseOrder()))
                .toList();
        if (reviewerSignals.isEmpty()) {
            return List.of();
        }
        List<RunInspectorResponse.SignalValueDto> decisionSignals = reviewerSignals.stream()
                .filter(signal -> "reviewer_decision".equals(normalize(signal.code())))
                .toList();
        if (decisionSignals.isEmpty()) {
            return List.of(decisionHistoryItem(null, reviewerSignals));
        }
        return decisionSignals.stream()
                .map(signal -> decisionHistoryItem(signal, reviewerSignals))
                .limit(5)
                .toList();
    }

    private RunMonitoringResponse.DecisionHistoryDto decisionHistoryItem(
            RunInspectorResponse.SignalValueDto decisionSignal,
            List<RunInspectorResponse.SignalValueDto> reviewerSignals
    ) {
        RunInspectorResponse.SignalValueDto source = decisionSignal == null ? reviewerSignals.get(0) : decisionSignal;
        Map<String, Object> decisionValue = source.value() instanceof Map<?, ?> map ? stringObjectMap(map) : Map.of();
        OffsetDateTime reviewedAt = firstTime(
                parseTime(valueFromMap(decisionValue, 0, "reviewedAt", "reviewed_at")),
                source.observedAt(),
                latestSignalTime(reviewerSignals)
        );
        String decision = firstNonBlank(
                valueFromMap(decisionValue, 0, "decision", "value"),
                textValue(source.value()),
                signalText(reviewerSignals, "reviewer_decision")
        );
        String reviewerId = firstNonBlank(
                valueFromMap(decisionValue, 0, "reviewerId", "reviewer_id"),
                signalText(reviewerSignals, "reviewer_id"),
                valueFromMap(source.provenance(), 0, "reviewerId", "createdBy", "actor")
        );
        String comment = signalText(reviewerSignals, "reviewer_comment");
        BigDecimal score = firstNumber(
                source.numericValue(),
                signalNumber(reviewerSignals, "reviewer_score")
        );
        return RunMonitoringResponse.DecisionHistoryDto.builder()
                .decision(normalizeDecisionLabelCode(decision))
                .decisionLabel(decisionLabel(decision))
                .reviewerId(firstNonBlank(reviewerId, "н/д"))
                .reviewedAt(reviewedAt)
                .comment(comment)
                .score(score)
                .tone(toneForDecision(decision))
                .build();
    }

    private List<RunMonitoringResponse.RunComparisonDto> runComparison(
            AgentEvaluationPanelResponse panel,
            RunInspectorResponse inspector
    ) {
        if (panel == null || panel.baselineComparison() == null || panel.baselineComparison().isEmpty()) {
            return previousSuccessfulRunComparison(panel, inspector);
        }
        return panel.baselineComparison().stream()
                .limit(6)
                .map(row -> RunMonitoringResponse.RunComparisonDto.builder()
                        .key(firstNonBlank(row.metricKey(), normalize(row.label())))
                        .label(metricDisplayLabel(row.label(), row.metricKey()))
                        .currentValue(formatDecimal(row.currentValue(), 3))
                        .baselineValue(formatDecimal(row.baselineValue(), 3))
                        .delta(row.percentDelta() == null ? formatDecimal(row.absoluteDelta(), 3) : signedPercent(row.percentDelta()))
                        .tone(toneForDelta(row.percentDelta() == null ? row.absoluteDelta() : row.percentDelta(), true))
                        .sourceLabel(sourceDisplayLabel(firstNonBlank(row.source(), "базовая линия")))
                        .build())
                .toList();
    }

    private List<RunMonitoringResponse.RunComparisonDto> previousSuccessfulRunComparison(
            AgentEvaluationPanelResponse panel,
            RunInspectorResponse inspector
    ) {
        if (panel == null || panel.runHistory() == null || panel.runHistory().isEmpty()) {
            return List.of();
        }
        UUID currentRunId = inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().runId();
        BigDecimal currentScore = firstNumber(
                inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().totalScore(),
                inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().adjustedScore(),
                inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().confidence()
        );
        AgentEvaluationPanelResponse.RunHistoryRowDto previous = panel.runHistory().stream()
                .filter(row -> row != null && (currentRunId == null || !currentRunId.equals(row.runId())))
                .filter(row -> isCompletedStatus(row.status()) || containsAny(row.verdict(), "success", "pass", "approved"))
                .filter(row -> row.totalScore() != null)
                .findFirst()
                .orElse(null);
        if (previous == null || currentScore == null) {
            return List.of();
        }
        BigDecimal delta = currentScore.subtract(previous.totalScore()).stripTrailingZeros();
        return List.of(RunMonitoringResponse.RunComparisonDto.builder()
                .key("previous_successful_score")
                .label("Итоговый балл")
                .currentValue(formatDecimal(currentScore, 3))
                .baselineValue(formatDecimal(previous.totalScore(), 3))
                .delta(formatDecimal(delta, 3))
                .tone(toneForDelta(delta, true))
                .sourceLabel("предыдущий успешный прогон " + previous.runId())
                .build());
    }

    private RunMonitoringResponse.DiagnosticsDto diagnostics(
            String status,
            List<String> blockers,
            List<RunMonitoringResponse.EventItemDto> events,
            List<RunMonitoringResponse.PipelineStepDto> steps,
            AgentEvaluationPanelResponse panel,
            RunMonitoringResponse.PipelineComparisonDto pipelineComparison
    ) {
        long failedEvents = events == null ? 0 : events.stream()
                .filter(event -> "danger".equals(event.tone()) || isFailedStatus(event.severity()))
                .count();
        long warningEvents = events == null ? 0 : events.stream()
                .filter(event -> "warning".equals(event.tone()) || "warning".equals(normalizeStatus(event.severity())))
                .count();
        long blockedSteps = steps == null ? 0 : steps.stream()
                .filter(RunMonitoringResponse.PipelineStepDto::blocked)
                .count();
        long failedQualityChecks = failedQualityChecks(panel);
        boolean hasBlockers = blockers != null && !blockers.isEmpty();
        boolean attention = hasBlockers || failedEvents > 0 || blockedSteps > 0 || failedQualityChecks > 0 || isFailedStatus(status);

        List<RunMonitoringResponse.DiagnosticItemDto> findings = new ArrayList<>();
        findings.add(diagnosticItem("status", "Статус прогона", statusLabel(status), toneForStatus(status), "run"));
        findings.add(diagnosticItem("blockers", "Блокирующие проверки", String.valueOf(blockers == null ? 0 : blockers.size()), hasBlockers ? "danger" : "success", "quality"));
        findings.add(diagnosticItem("failed_events", "События с ошибкой", String.valueOf(failedEvents), failedEvents > 0 ? "danger" : "success", "runtime"));
        findings.add(diagnosticItem("warning_events", "Предупреждения", String.valueOf(warningEvents), warningEvents > 0 ? "warning" : "success", "runtime"));
        findings.add(diagnosticItem("blocked_steps", "Заблокированные шаги", String.valueOf(blockedSteps), blockedSteps > 0 ? "danger" : "success", "pipeline"));
        findings.add(diagnosticItem("failed_quality_checks", "Проваленные quality-checks", String.valueOf(failedQualityChecks), failedQualityChecks > 0 ? "danger" : "success", "evaluation"));
        if (pipelineComparison != null) {
            findings.add(diagnosticItem(
                    "pipeline_completeness",
                    "Выполнение плана",
                    (pipelineComparison.completenessPercent() == null ? 0 : pipelineComparison.completenessPercent()) + "%",
                    firstNonBlank(pipelineComparison.tone(), "neutral"),
                    "plan_fact"
            ));
        }

        List<String> recommendations = new ArrayList<>();
        String summary;
        if (hasBlockers) {
            summary = "Есть блокирующие проверки: " + String.join("; ", blockers.stream().limit(3).toList()) + ".";
            recommendations.add("Откройте артефакты и проверьте доказательства по блокирующим проверкам.");
        } else if (failedEvents > 0) {
            RunMonitoringResponse.EventItemDto latestFailure = events.stream()
                    .filter(event -> "danger".equals(event.tone()) || isFailedStatus(event.severity()))
                    .reduce((first, second) -> second)
                    .orElse(null);
            summary = "В runtime-журнале есть ошибка" + (latestFailure == null ? "." : ": " + latestFailure.title() + ".");
            recommendations.add("Перейдите к событию ошибки в журнале и проверьте payload/traceId.");
        } else if (blockedSteps > 0) {
            summary = "Один или несколько шагов пайплайна заблокированы.";
            recommendations.add("Откройте детали заблокированного шага и сравните фактический статус с планом.");
        } else if (failedQualityChecks > 0) {
            summary = "Проверки качества вернули отрицательный результат.";
            recommendations.add("Сверьте failed quality-checks с метриками и baseline-сравнением.");
        } else if (pipelineComparison != null && (pipelineComparison.missingSteps() > 0 || pipelineComparison.unexpectedSteps() > 0)) {
            summary = "План и фактическая трасса отличаются по составу шагов.";
            recommendations.add("Проверьте, что сценарный план и runtime-трасса используют одинаковые step keys.");
        } else {
            summary = "Критических отклонений в доступных runtime-данных не найдено.";
            recommendations.add(isActiveStatus(status)
                    ? "Продолжайте мониторинг до терминального статуса прогона."
                    : "Зафиксируйте итоговое решение оператора при необходимости.");
        }
        if (warningEvents > 0 && recommendations.size() < 3) {
            recommendations.add("Просмотрите предупреждения в журнале событий перед утверждением результата.");
        }

        return RunMonitoringResponse.DiagnosticsDto.builder()
                .status(attention ? "attention" : isActiveStatus(status) ? "monitoring" : "ok")
                .title(attention ? "Диагностика сбоя" : "Диагностика прогона")
                .summary(summary)
                .tone(attention ? "danger" : isActiveStatus(status) ? "info" : "success")
                .findings(findings)
                .recommendedActions(recommendations.stream().limit(3).toList())
                .build();
    }

    private RunMonitoringResponse.PipelineComparisonDto pipelineComparison(
            List<ScenarioBuilderPipelineStepResponse> scenarioSteps,
            List<RunMonitoringResponse.PipelineStepDto> steps,
            RunInspectorResponse inspector
    ) {
        int planned = scenarioSteps == null || scenarioSteps.isEmpty()
                ? (steps == null ? 0 : steps.size())
                : scenarioSteps.size();
        int rendered = steps == null ? 0 : steps.size();
        int traceEvents = inspector == null || inspector.traceEvents() == null ? 0 : inspector.traceEvents().size();
        int observed = Math.max(rendered, traceEvents);
        int completed = steps == null ? 0 : (int) steps.stream().filter(step -> isCompletedStatus(step.status())).count();
        int active = steps == null ? 0 : (int) steps.stream().filter(RunMonitoringResponse.PipelineStepDto::active).count();
        int blocked = steps == null ? 0 : (int) steps.stream().filter(RunMonitoringResponse.PipelineStepDto::blocked).count();
        int missing = planned == 0 ? 0 : Math.max(0, planned - rendered);
        int unexpected = scenarioSteps == null || scenarioSteps.isEmpty() ? 0 : Math.max(0, traceEvents - planned);
        int denominator = Math.max(1, planned);
        int completeness = clampPercent(BigDecimal.valueOf(completed)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 0, RoundingMode.HALF_UP)
                .intValue());
        String tone = blocked > 0 || missing > 0 ? "danger" : active > 0 ? "info" : completeness == 100 ? "success" : "warning";
        List<RunMonitoringResponse.PipelineComparisonItemDto> items = steps == null
                ? List.of()
                : steps.stream()
                .limit(8)
                .map(step -> pipelineComparisonItem(step, scenarioSteps != null && !scenarioSteps.isEmpty()))
                .toList();

        return RunMonitoringResponse.PipelineComparisonDto.builder()
                .plannedSteps(planned)
                .observedSteps(observed)
                .completedSteps(completed)
                .activeSteps(active)
                .blockedSteps(blocked)
                .missingSteps(missing)
                .unexpectedSteps(unexpected)
                .completenessPercent(completeness)
                .tone(tone)
                .items(items)
                .build();
    }

    private RunMonitoringResponse.PipelineComparisonItemDto pipelineComparisonItem(
            RunMonitoringResponse.PipelineStepDto step,
            boolean hasScenarioPlan
    ) {
        String deltaLabel;
        String tone;
        if (step.blocked()) {
            deltaLabel = "Отклонение";
            tone = "danger";
        } else if (step.active()) {
            deltaLabel = "Выполняется";
            tone = "info";
        } else if (isCompletedStatus(step.status())) {
            deltaLabel = "По плану";
            tone = "success";
        } else if ((step.progressPercent() == null ? 0 : step.progressPercent()) > 0) {
            deltaLabel = "Частично";
            tone = "warning";
        } else {
            deltaLabel = "Ожидает";
            tone = "neutral";
        }
        return RunMonitoringResponse.PipelineComparisonItemDto.builder()
                .key(step.id())
                .label(step.title())
                .plannedStatus(hasScenarioPlan ? "Запланирован" : "План не задан")
                .actualStatus(step.statusLabel())
                .deltaLabel(deltaLabel)
                .tone(tone)
                .build();
    }

    private long failedQualityChecks(AgentEvaluationPanelResponse panel) {
        if (panel == null || panel.qualityChecks() == null) {
            return 0;
        }
        return panel.qualityChecks().stream()
                .filter(check -> isFailedStatus(check.status()) || "error".equalsIgnoreCase(check.severity()) || check.blocking())
                .count();
    }

    private RunMonitoringResponse.DiagnosticItemDto diagnosticItem(
            String key,
            String label,
            String value,
            String tone,
            String sourceLabel
    ) {
        return RunMonitoringResponse.DiagnosticItemDto.builder()
                .key(key)
                .label(label)
                .value(firstNonBlank(value, "н/д"))
                .tone(firstNonBlank(tone, "neutral"))
                .sourceLabel(sourceLabel)
                .build();
    }

    private List<RunMonitoringResponse.StepDetailDto> stepDetails(
            String description,
            String status,
            Long durationMs,
            List<RunMonitoringResponse.CounterDto> counters
    ) {
        List<RunMonitoringResponse.StepDetailDto> details = new ArrayList<>();
        if (hasText(description)) {
            details.add(stepDetail("Описание", description, "neutral"));
        }
        details.add(stepDetail("Статус", statusLabel(status), toneForStatus(status)));
        if (durationMs != null) {
            details.add(stepDetail("Длительность", formatDuration(durationMs), "neutral"));
        }
        if (counters != null) {
            counters.stream()
                    .limit(4)
                    .forEach(counter -> details.add(stepDetail(counter.label(), counter.value(), counter.tone())));
        }
        return details;
    }

    private RunMonitoringResponse.StepDetailDto stepDetail(String label, String value, String tone) {
        return RunMonitoringResponse.StepDetailDto.builder()
                .label(label)
                .value(firstNonBlank(value, "н/д"))
                .tone(firstNonBlank(tone, "neutral"))
                .build();
    }

    private String metricDisplayLabel(String label, String key) {
        String normalized = normalize(firstNonBlank(label, key));
        return switch (normalized) {
            case "matching_quality", "quality_match", "requirement_matching_quality" -> "Качество сопоставления";
            case "confidence", "confidence_score" -> "Уверенность";
            case "latency", "latency_p95", "p95_latency" -> "Задержка p95";
            case "format", "format_errors", "format_error_count" -> "Ошибки формата";
            case "hallucination", "hallucination_risk" -> "Риск галлюцинаций";
            case "total_score", "overall_score", "score" -> "Итоговый балл";
            default -> firstNonBlank(label, key, "Метрика");
        };
    }

    private String sourceDisplayLabel(String source) {
        String normalized = normalize(source);
        return switch (normalized) {
            case "baseline" -> "базовая линия";
            case "inspector", "run_inspector" -> "инспектор прогона";
            case "runtime", "runtime_signal", "runtime_signals" -> "сигналы выполнения";
            case "runtime_metric" -> "метрика выполнения";
            case "evaluation_panel", "panel" -> "панель оценки";
            case "metric_impact" -> "влияние метрик";
            case "scorecard" -> "оценочная карта";
            default -> firstNonBlank(source, "н/д");
        };
    }

    private String metricSourceLabel(AgentEvaluationPanelResponse panel, RunInspectorResponse inspector, String... needles) {
        AgentEvaluationPanelResponse.KpiDto kpi = findKpi(panel, needles);
        if (kpi != null && hasText(kpi.source())) {
            return sourceDisplayLabel(kpi.source());
        }
        RunInspectorResponse.MetricImpactDto metric = findMetric(inspector, needles);
        if (metric != null && metric.provenance() != null) {
            return sourceDisplayLabel(firstNonBlank(valueFromMap(metric.provenance(), 0, "source", "collector", "metricSource"), "inspector"));
        }
        return panel == null ? "инспектор прогона" : "панель оценки";
    }

    private OffsetDateTime metricSourceObservedAt(AgentEvaluationPanelResponse panel, RunInspectorResponse inspector, String... needles) {
        OffsetDateTime signalTime = latestSignalTime(allSignals(inspector).stream()
                .filter(signal -> containsAny(signal.code(), needles) || containsAny(signal.displayName(), needles))
                .toList());
        if (signalTime != null) {
            return signalTime;
        }
        RunInspectorResponse.MetricImpactDto metric = findMetric(inspector, needles);
        OffsetDateTime metricTime = metric == null ? null : parseTime(valueFromMap(metric.provenance(), 0,
                "observedAt", "observed_at", "calculatedAt", "calculated_at"));
        if (metricTime != null) {
            return metricTime;
        }
        return firstTime(
                panel == null || panel.pageMeta() == null ? null : panel.pageMeta().generatedAt(),
                inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().calculatedAt(),
                inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().startedAt()
        );
    }

    private String metricMissingReason(RunInspectorResponse inspector, String... needles) {
        RunInspectorResponse.MetricImpactDto metric = findMetric(inspector, needles);
        if (metric != null && hasText(metric.missingDataReason())) {
            return metric.missingDataReason();
        }
        boolean hasRelatedSignals = allSignals(inspector).stream()
                .anyMatch(signal -> containsAny(signal.code(), needles) || containsAny(signal.displayName(), needles));
        if (metric == null && !hasRelatedSignals) {
            return "Связанные сигналы или влияние метрик для метрики не найдены.";
        }
        return null;
    }

    private String eventCategory(RunInspectorResponse.TraceEventDto event, String status) {
        String raw = normalize(firstNonBlank(event.eventType(), event.name(), status));
        if (isFailedStatus(status) || raw.contains("error")) {
            return "error";
        }
        if (raw.contains("warn") || raw.contains("regression")) {
            return "warning";
        }
        if (raw.contains("decision") || raw.contains("review") || raw.contains("approval")) {
            return "decision";
        }
        if (raw.contains("tool") || raw.contains("function")) {
            return "tool";
        }
        if (raw.contains("score") || raw.contains("metric") || raw.contains("quality") || raw.contains("eval")
                || raw.contains("gate") || raw.contains("policy")) {
            return "quality";
        }
        if (raw.contains("input") || raw.contains("prompt") || raw.contains("request")) {
            return "input";
        }
        if (raw.contains("output") || raw.contains("response") || raw.contains("completion")) {
            return "output";
        }
        if (raw.contains("agent") || raw.contains("llm") || raw.contains("model")) {
            return "agent";
        }
        if (raw.contains("progress")) {
            return "runtime";
        }
        return isCompletedStatus(status) ? "success" : "info";
    }

    private List<RunInspectorResponse.SignalValueDto> allSignals(RunInspectorResponse inspector) {
        return Stream.concat(
                        inspector == null || inspector.rawSignals() == null ? Stream.empty() : inspector.rawSignals().stream(),
                        inspector == null || inspector.derivedSignals() == null ? Stream.empty() : inspector.derivedSignals().stream()
                )
                .toList();
    }

    private String signalText(List<RunInspectorResponse.SignalValueDto> signals, String code) {
        if (signals == null) {
            return null;
        }
        return signals.stream()
                .filter(signal -> code.equals(normalize(signal.code())))
                .map(signal -> firstNonBlank(textValue(signal.value()), valueFromMap(signal.provenance(), 0, code)))
                .filter(this::hasText)
                .findFirst()
                .orElse(null);
    }

    private BigDecimal signalNumber(List<RunInspectorResponse.SignalValueDto> signals, String code) {
        if (signals == null) {
            return null;
        }
        return signals.stream()
                .filter(signal -> code.equals(normalize(signal.code())))
                .map(signal -> firstNumber(signal.numericValue(), number(signal.value())))
                .filter(value -> value != null)
                .findFirst()
                .orElse(null);
    }

    private OffsetDateTime latestSignalTime(List<RunInspectorResponse.SignalValueDto> signals) {
        if (signals == null) {
            return null;
        }
        return signals.stream()
                .map(RunInspectorResponse.SignalValueDto::observedAt)
                .filter(value -> value != null)
                .max(Comparator.naturalOrder())
                .orElse(null);
    }

    private OffsetDateTime parseTime(String value) {
        if (!hasText(value)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String normalizeDecisionLabelCode(String decision) {
        return switch (normalize(decision)) {
            case "approve", "approved", "accept", "accepted" -> "accepted";
            case "reject", "rejected", "decline", "declined" -> "rejected";
            case "needs_changes", "needschanges", "changes" -> "needs_changes";
            case "override", "overridden" -> "overridden";
            default -> "unknown";
        };
    }

    private String decisionLabel(String decision) {
        return switch (normalizeDecisionLabelCode(decision)) {
            case "accepted" -> "Утверждено";
            case "rejected" -> "Отклонено";
            case "needs_changes" -> "Нужны правки";
            case "overridden" -> "Переопределено";
            default -> "Решение не определено";
        };
    }

    private String toneForDecision(String decision) {
        return switch (normalizeDecisionLabelCode(decision)) {
            case "accepted" -> "success";
            case "rejected" -> "danger";
            case "needs_changes", "overridden" -> "warning";
            default -> "neutral";
        };
    }

    private BigDecimal firstNumber(BigDecimal... values) {
        if (values == null) {
            return null;
        }
        for (BigDecimal value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private RunMonitoringDecisionResponse toDecisionResponse(
            SignalCoverageMatrixResponse.ReviewerInputResponse response,
            String status
    ) {
        return RunMonitoringDecisionResponse.builder()
                .runId(response.runId())
                .decision(response.decision())
                .score(response.score())
                .reviewerId(response.reviewerId())
                .reviewedAt(response.reviewedAt())
                .qualityStatus(response.qualityStatus())
                .recordedSignals(response.recordedSignals())
                .recordedAt(response.recordedAt())
                .status(status)
                .build();
    }

    private String normalizeDecision(String decision) {
        String normalized = normalize(decision);
        return switch (normalized) {
            case "approve", "approved", "accept", "accepted" -> "accepted";
            case "reject", "rejected", "decline", "declined" -> "rejected";
            case "needs_changes", "needschanges", "changes" -> "needs_changes";
            case "override", "overridden" -> "overridden";
            default -> throw new IllegalArgumentException("Неподдерживаемое решение мониторинга: " + decision);
        };
    }

    private String normalizeAction(String action) {
        String normalized = normalize(action);
        return switch (normalized) {
            case "pause", "paused" -> "pause";
            case "resume", "resumed", "continue", "unpause" -> "resume";
            case "cancel", "cancelled", "canceled", "stop" -> "cancel";
            case "retry", "rerun", "repeat" -> "retry";
            case "approve", "approved", "accept", "accepted" -> "approve";
            case "reject", "rejected", "decline", "declined" -> "reject";
            default -> throw new IllegalArgumentException("Неподдерживаемое действие мониторинга: " + action);
        };
    }

    private RunMonitoringResponse.MetaItemDto meta(String key, String label, String value, String secondary, String tone) {
        return RunMonitoringResponse.MetaItemDto.builder()
                .key(key)
                .label(label)
                .value(firstNonBlank(value, "-"))
                .secondary(secondary)
                .tone(firstNonBlank(tone, "neutral"))
                .build();
    }

    private RunMonitoringRecentRunsResponse.RecentRunDto recentRun(AgentRunReadModel run) {
        String status = normalizeStatus(run.status());
        return RunMonitoringRecentRunsResponse.RecentRunDto.builder()
                .runId(run.id())
                .title(firstNonBlank(run.agentName(), "AgentOps-прогон"))
                .agentName(firstNonBlank(run.agentName(), "н/д"))
                .modelName(firstNonBlank(run.modelName(), "н/д"))
                .status(status)
                .statusLabel(statusLabel(status))
                .tone(toneForStatus(status))
                .active(isActiveStatus(status))
                .startedAt(run.startedAt())
                .durationMs(run.durationMs())
                .verdict(run.verdict())
                .costUsd(run.costUsd() == null ? null : BigDecimal.valueOf(run.costUsd()))
                .totalTokens(run.totalTokens())
                .monitoringPath(run.id() == null ? null : "/agentops/runs/" + run.id() + "/monitoring")
                .build();
    }

    private RunMonitoringResponse.CounterDto counter(String key, String label, String value, String tone) {
        return RunMonitoringResponse.CounterDto.builder()
                .key(key)
                .label(label)
                .value(value)
                .tone(tone)
                .build();
    }

    private RunMonitoringResponse.MetricTileDto metricTile(
            String key,
            String title,
            String value,
            String unit,
            String delta,
            String deltaLabel,
            String tone,
            String description,
            String sourceLabel,
            OffsetDateTime sourceObservedAt,
            String missingReason,
            String directionLabel,
            List<BigDecimal> sparkline
    ) {
        return RunMonitoringResponse.MetricTileDto.builder()
                .key(key)
                .title(title)
                .value(firstNonBlank(value, "н/д"))
                .unit(unit)
                .delta(delta)
                .deltaLabel(deltaLabel)
                .tone(firstNonBlank(tone, "neutral"))
                .description(description)
                .sourceLabel(sourceLabel)
                .sourceObservedAt(sourceObservedAt)
                .missingReason(missingReason)
                .directionLabel(directionLabel)
                .sparkline(sparkline)
                .build();
    }

    private RunMonitoringResponse.ActionButtonDto action(
            String key,
            String label,
            String icon,
            boolean visible,
            boolean enabled,
            String disabledReason,
            String tone
    ) {
        return RunMonitoringResponse.ActionButtonDto.builder()
                .key(key)
                .label(label)
                .icon(icon)
                .visible(visible)
                .enabled(enabled)
                .disabledReason(enabled ? null : disabledReason)
                .tone(tone)
                .requiresComment("reject".equals(key))
                .confirmationLabel(confirmationLabel(key))
                .build();
    }

    private String confirmationLabel(String key) {
        return switch (key) {
            case "pause" -> "Поставить на паузу";
            case "retry" -> "Запустить повтор";
            case "approve" -> "Утвердить прогон";
            case "reject" -> "Отклонить прогон";
            case "scenarioDraft" -> "Создать сценарий";
            case "artifacts" -> "Открыть артефакты";
            default -> null;
        };
    }

    private RunMonitoringResponse.BaselineComparisonDto baselineComparison(
            AgentEvaluationPanelResponse panel,
            ProgressSignals progressSignals
    ) {
        AgentEvaluationPanelResponse.BaselineComparisonRowDto row = panel == null || panel.baselineComparison() == null
                ? null
                : panel.baselineComparison().stream()
                .max(Comparator.comparing(item -> item.percentDelta() == null ? BigDecimal.ZERO : item.percentDelta().abs()))
                .orElse(null);
        BigDecimal delta = row == null ? progressSignals.matchingQualityDeltaPercent() : row.percentDelta();
        String label = row == null ? "Качество сопоставления" : metricDisplayLabel(row.label(), row.metricKey());
        String value = delta == null ? "н/д" : signedPercent(delta);
        return RunMonitoringResponse.BaselineComparisonDto.builder()
                .title("Сравнение с базовой линией")
                .value(value)
                .label(label)
                .delta(value)
                .tone(toneForDelta(delta, true))
                .sparkline(sparklineValues(row))
                .footer(row == null || row.baselineValue() == null ? "базовая линия: н/д" : "базовая линия: " + formatDecimal(row.baselineValue(), 3))
                .explanation(row == null
                        ? "Базовая линия не найдена; используется сигнал выполнения об отклонении, если он доступен."
                        : "Сравнение построено по строке базовой линии `" + firstNonBlank(row.metricKey(), row.label()) + "`.")
                .build();
    }

    private Integer progressFromStep(Map<String, Object> metrics, String status) {
        BigDecimal progress = number(firstObject(metrics, "progressPercent", "progress_percent", RunMonitoringSignalCodes.CURRENT_STEP_PERCENT, "progress"));
        if (progress != null) {
            return clampPercent(progress.setScale(0, RoundingMode.HALF_UP).intValue());
        }
        return progressFromStatus(status);
    }

    private Integer progressFromStatus(String status) {
        if (isCompletedStatus(status)) {
            return 100;
        }
        if (isFailedStatus(status)) {
            return 100;
        }
        if (isStepActive(status)) {
            return 50;
        }
        return 0;
    }

    private Integer overallProgress(List<RunMonitoringResponse.PipelineStepDto> steps) {
        if (steps == null || steps.isEmpty()) {
            return 0;
        }
        BigDecimal total = BigDecimal.ZERO;
        for (RunMonitoringResponse.PipelineStepDto step : steps) {
            total = total.add(BigDecimal.valueOf(step.progressPercent() == null ? 0 : step.progressPercent()));
        }
        return clampPercent(total.divide(BigDecimal.valueOf(steps.size()), 0, RoundingMode.HALF_UP).intValue());
    }

    private String confidenceValue(AgentEvaluationPanelResponse panel, RunInspectorResponse inspector) {
        AgentEvaluationPanelResponse.KpiDto kpi = findKpi(panel, "confidence");
        if (kpi != null) {
            return firstNonBlank(kpi.formattedValue(), formatDecimal(kpi.value(), 3));
        }
        BigDecimal confidence = inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().confidence();
        return confidence == null ? "н/д" : formatDecimal(confidence, 3);
    }

    private String latencyValue(AgentEvaluationPanelResponse panel, RunInspectorResponse inspector) {
        AgentEvaluationPanelResponse.KpiDto kpi = findKpi(panel, "latency", "p95");
        if (kpi != null) {
            return firstNonBlank(kpi.formattedValue(), formatDecimal(kpi.value(), 2) + firstNonBlank(kpi.unit(), ""));
        }
        Long duration = inspector == null || inspector.runHeader() == null ? null : inspector.runHeader().durationMs();
        return duration == null ? "н/д" : formatDecimal(BigDecimal.valueOf(duration).divide(BigDecimal.valueOf(1000), 2, RoundingMode.HALF_UP), 2) + "с";
    }

    private String hallucinationValue(AgentEvaluationPanelResponse panel, RunInspectorResponse inspector) {
        AgentEvaluationPanelResponse.KpiDto kpi = findKpi(panel, "hallucination");
        if (kpi != null) {
            return firstNonBlank(kpi.formattedValue(), formatDecimal(kpi.value(), 2));
        }
        RunInspectorResponse.MetricImpactDto metric = findMetric(inspector, "hallucination");
        return metric == null || metric.rawValue() == null ? "н/д" : formatDecimal(metric.rawValue(), 2);
    }

    private String formatErrorValue(AgentEvaluationPanelResponse panel) {
        if (panel == null || panel.qualityChecks() == null) {
            return "н/д";
        }
        long count = panel.qualityChecks().stream()
                .filter(check -> containsAny(check.code(), "format") || containsAny(check.name(), "format", "формат"))
                .filter(check -> isFailedStatus(check.status()) || "error".equalsIgnoreCase(check.severity()))
                .count();
        return String.valueOf(count);
    }

    private String deltaFor(AgentEvaluationPanelResponse panel, String... needles) {
        BigDecimal delta = deltaNumber(panel, needles);
        return delta == null ? null : signedPercent(delta);
    }

    private BigDecimal deltaNumber(AgentEvaluationPanelResponse panel, String... needles) {
        AgentEvaluationPanelResponse.BaselineComparisonRowDto row = findBaselineRow(panel, needles);
        return row == null ? null : row.percentDelta();
    }

    private List<BigDecimal> sparklineFor(AgentEvaluationPanelResponse panel, String... needles) {
        AgentEvaluationPanelResponse.BaselineComparisonRowDto row = findBaselineRow(panel, needles);
        return sparklineValues(row);
    }

    private List<BigDecimal> sparklineValues(AgentEvaluationPanelResponse.BaselineComparisonRowDto row) {
        if (row == null || row.baselineValue() == null || row.currentValue() == null) {
            return List.of();
        }
        return List.of(row.baselineValue(), row.currentValue());
    }

    private AgentEvaluationPanelResponse.KpiDto findKpi(AgentEvaluationPanelResponse panel, String... needles) {
        if (panel == null || panel.kpis() == null) {
            return null;
        }
        return panel.kpis().stream()
                .filter(kpi -> containsAny(kpi.key(), needles) || containsAny(kpi.title(), needles))
                .findFirst()
                .orElse(null);
    }

    private RunInspectorResponse.MetricImpactDto findMetric(RunInspectorResponse inspector, String... needles) {
        if (inspector == null || inspector.metricsImpact() == null) {
            return null;
        }
        return inspector.metricsImpact().stream()
                .filter(metric -> containsAny(metric.metricCode(), needles) || containsAny(metric.metricName(), needles))
                .findFirst()
                .orElse(null);
    }

    private AgentEvaluationPanelResponse.BaselineComparisonRowDto findBaselineRow(AgentEvaluationPanelResponse panel, String... needles) {
        if (panel == null || panel.baselineComparison() == null) {
            return null;
        }
        return panel.baselineComparison().stream()
                .filter(row -> containsAny(row.metricKey(), needles) || containsAny(row.label(), needles))
                .findFirst()
                .orElse(null);
    }

    private Long longSignal(List<RunInspectorResponse.SignalValueDto> signals, String... codes) {
        BigDecimal number = decimalSignal(signals, codes);
        return number == null ? null : number.longValue();
    }

    private Integer intSignal(List<RunInspectorResponse.SignalValueDto> signals, String... codes) {
        BigDecimal number = decimalSignal(signals, codes);
        return number == null ? null : number.intValue();
    }

    private BigDecimal decimalSignal(List<RunInspectorResponse.SignalValueDto> signals, String... codes) {
        if (signals == null) {
            return null;
        }
        return signals.stream()
                .filter(signal -> containsAny(signal.code(), codes))
                .sorted(Comparator.comparing(
                        RunInspectorResponse.SignalValueDto::observedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .map(signal -> signal.numericValue() == null ? number(signal.value()) : signal.numericValue())
                .filter(value -> value != null)
                .findFirst()
                .orElse(null);
    }

    private void addMetricCounter(List<RunMonitoringResponse.CounterDto> counters, Map<String, Object> metrics, String key, String label) {
        Object value = metrics.get(key);
        if (value != null) {
            counters.add(counter(key, label, compact(value), "neutral"));
        }
    }

    private Object firstObject(Map<String, Object> values, String... keys) {
        if (values == null) {
            return null;
        }
        for (String key : keys) {
            if (values.containsKey(key) && values.get(key) != null) {
                return values.get(key);
            }
        }
        return null;
    }

    private BigDecimal number(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof Map<?, ?> map && map.containsKey("value")) {
            return number(map.get("value"));
        }
        try {
            return new BigDecimal(value.toString().trim());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private int clampPercent(int value) {
        return Math.max(0, Math.min(100, value));
    }

    private boolean isActiveStatus(String status) {
        String value = normalize(status);
        return value.contains("running") || value.contains("progress") || value.contains("processing")
                || value.contains("pending") || value.contains("queued") || value.contains("paused")
                || value.contains("retry_requested");
    }

    private boolean isStepActive(String status) {
        String value = normalize(status);
        return value.contains("running") || value.contains("progress") || value.contains("processing");
    }

    private boolean isCompletedStatus(String status) {
        String value = normalize(status);
        return value.contains("completed") || value.contains("success") || value.contains("passed") || value.equals("pass");
    }

    private boolean isFailedStatus(String status) {
        String value = normalize(status);
        return value.contains("failed") || value.contains("error") || value.contains("cancel") || value.contains("rejected")
                || value.contains("blocked") || value.contains("violation");
    }

    private boolean isReviewStatus(String status) {
        String value = normalize(status);
        return value.contains("review") || value.contains("approval") || value.contains("waiting")
                || value.contains("needs_review") || value.contains("degraded");
    }

    private String normalizeStatus(String status) {
        String value = normalize(status);
        if (value.isBlank()) {
            return "unknown";
        }
        if (value.contains("blocked") || value.contains("violation")) {
            return "blocked";
        }
        if (value.contains("degraded")) {
            return "degraded";
        }
        if (value.contains("needs_review")) {
            return "review_required";
        }
        if (value.contains("needs_changes")) {
            return "needs_changes";
        }
        if (value.contains("retry_requested")) {
            return "retry_requested";
        }
        if (value.contains("approved") || value.contains("accepted")) {
            return "approved";
        }
        if (value.contains("rejected")) {
            return "rejected";
        }
        if (value.contains("overridden")) {
            return "overridden";
        }
        if (value.contains("paused")) {
            return "paused";
        }
        if (value.contains("success") || value.contains("completed") || value.equals("pass") || value.equals("passed")) {
            return "completed";
        }
        if (value.contains("fail") || value.contains("error")) {
            return "failed";
        }
        if (value.contains("cancel")) {
            return "cancelled";
        }
        if (value.contains("review") || value.contains("approval")) {
            return "review_required";
        }
        if (value.contains("queued")) {
            return "queued";
        }
        if (value.contains("pending") || value.contains("waiting")) {
            return "pending";
        }
        if (value.contains("running") || value.contains("progress") || value.contains("processing")) {
            return "running";
        }
        return value;
    }

    private String statusLabel(String status) {
        return switch (normalizeStatus(status)) {
            case "completed" -> "Завершено";
            case "failed" -> "Ошибка";
            case "blocked" -> "Заблокировано";
            case "degraded" -> "Деградация качества";
            case "cancelled" -> "Отменено";
            case "approved" -> "Утверждено";
            case "rejected" -> "Отклонено";
            case "needs_changes" -> "Нужны правки";
            case "overridden" -> "Переопределено";
            case "paused" -> "На паузе";
            case "retry_requested" -> "Повтор запрошен";
            case "review_required" -> "Требуется решение";
            case "queued" -> "В очереди";
            case "pending" -> "Ожидание";
            case "running" -> "Прогон выполняется";
            default -> "Статус неизвестен";
        };
    }

    private String toneForStatus(String status) {
        String value = normalizeStatus(status);
        if ("completed".equals(value) || "approved".equals(value)) {
            return "success";
        }
        if ("failed".equals(value) || "cancelled".equals(value) || "blocked".equals(value) || "rejected".equals(value)) {
            return "danger";
        }
        if ("review_required".equals(value) || "pending".equals(value) || "queued".equals(value) || "degraded".equals(value)
                || "needs_changes".equals(value) || "overridden".equals(value) || "paused".equals(value)) {
            return "warning";
        }
        if ("running".equals(value) || "retry_requested".equals(value)) {
            return "info";
        }
        return "neutral";
    }

    private String toneForDelta(BigDecimal delta, boolean higherIsBetter) {
        if (delta == null || delta.compareTo(BigDecimal.ZERO) == 0) {
            return "neutral";
        }
        int sign = delta.compareTo(BigDecimal.ZERO);
        boolean good = higherIsBetter ? sign > 0 : sign < 0;
        return good ? "success" : "danger";
    }

    private String iconForTone(String tone) {
        return switch (firstNonBlank(tone, "neutral")) {
            case "success" -> "CheckCircle2";
            case "danger" -> "CircleX";
            case "warning" -> "TriangleAlert";
            case "info" -> "Info";
            default -> "Circle";
        };
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }

    private boolean containsAny(String value, String... needles) {
        if (value == null || needles == null) {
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

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private OffsetDateTime firstTime(OffsetDateTime... values) {
        if (values == null) {
            return null;
        }
        for (OffsetDateTime value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private Long firstLong(Long... values) {
        if (values == null) {
            return null;
        }
        for (Long value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private Integer firstInt(Integer... values) {
        if (values == null) {
            return null;
        }
        for (Integer value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String timeLabel(OffsetDateTime timestamp) {
        return timestamp == null ? "-" : timestamp.format(TIME_FORMATTER);
    }

    private String formatDuration(Long durationMs) {
        if (durationMs == null || durationMs < 0) {
            return "-";
        }
        long totalSeconds = durationMs / 1000;
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        return String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    private String formatNumber(long value) {
        return String.format(Locale.ROOT, "%,d", value).replace(',', ' ');
    }

    private String formatDecimal(BigDecimal value, int scale) {
        if (value == null) {
            return null;
        }
        return value.setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private String signedPercent(BigDecimal value) {
        if (value == null) {
            return null;
        }
        String sign = value.compareTo(BigDecimal.ZERO) > 0 ? "+" : "";
        return sign + formatDecimal(value, 1) + "%";
    }

    private RunMonitoringResponse cachedSnapshot(SnapshotCacheKey key) {
        SnapshotCacheEntry entry = snapshotCache.get(key);
        if (entry == null) {
            return null;
        }
        boolean fresh = Duration.between(entry.cachedAt(), OffsetDateTime.now(ZoneOffset.UTC)).compareTo(SNAPSHOT_CACHE_TTL) <= 0;
        if (fresh) {
            return entry.snapshot();
        }
        snapshotCache.remove(key);
        return null;
    }

    private void evictCachedSnapshots(UUID runId) {
        if (runId == null) {
            return;
        }
        snapshotCache.keySet().removeIf(key -> runId.equals(key.runId()));
    }

    private String tokensSecondary(RunInspectorResponse.RunHeaderDto header) {
        if (header == null) {
            return null;
        }
        if (header.inputTokens() == null && header.outputTokens() == null) {
            return null;
        }
        return "вход " + (header.inputTokens() == null ? "н/д" : formatNumber(header.inputTokens()))
                + " / выход " + (header.outputTokens() == null ? "н/д" : formatNumber(header.outputTokens()));
    }

    private String compact(Object value) {
        if (value == null) {
            return "-";
        }
        String text = value.toString();
        return text.length() <= 64 ? text : text.substring(0, 61) + "...";
    }

    private String eventKey(RunInspectorResponse.TraceEventDto event) {
        return normalize(firstNonBlank(event.eventType(), event.name(), "event"))
                + "-"
                + (event.offsetMs() == null ? "0" : event.offsetMs());
    }

    private record ProgressSignals(
            Long processedItems,
            Long totalItems,
            Long estimatedRemainingMs,
            Integer percent,
            Long formatErrors,
            Long formatWarnings,
            BigDecimal matchingQualityScore,
            BigDecimal matchingQualityDeltaPercent
    ) {
    }

    private record SnapshotCacheKey(
            UUID runId,
            UUID modelVersionId,
            UUID projectId
    ) {
    }

    private record SnapshotCacheEntry(
            RunMonitoringResponse snapshot,
            OffsetDateTime cachedAt
    ) {
    }
}
