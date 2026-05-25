package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.RunToScenarioDraftRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioBuilderDraftRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationPanelResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunToScenarioDraftResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderDraftResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsRunScenarioDraftService {

    private static final int MAX_TRACE_EVENTS_IN_DRAFT = 12;
    private static final int MAX_METRICS_IN_DRAFT = 12;

    private final RunInspectorService runInspectorService;
    private final AgentEvaluationPanelService evaluationPanelService;
    private final AgentOpsScenarioBuilderService scenarioBuilderService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<RunToScenarioDraftResponse> createDraft(UUID runId, RunToScenarioDraftRequest request) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId обязателен"));
        }
        RunToScenarioDraftRequest safeRequest = request == null
                ? RunToScenarioDraftRequest.builder().build()
                : request;
        Mono<RunInspectorResponse> inspectorMono = runInspectorService.getRunInspector(
                runId,
                null,
                safeRequest.projectId(),
                null,
                null,
                false
        );
        Mono<Optional<AgentEvaluationPanelResponse>> panelMono = evaluationPanelService.getPanel(
                        runId,
                        null,
                        safeRequest.projectId(),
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

        return Mono.zip(inspectorMono, panelMono)
                .flatMap(tuple -> {
                    RunInspectorResponse inspector = tuple.getT1();
                    AgentEvaluationPanelResponse panel = tuple.getT2().orElse(null);
                    RunInspectorResponse.RunHeaderDto header = inspector == null ? null : inspector.runHeader();
                    if (header == null) {
                        return Mono.error(new IllegalArgumentException("Прогон не найден или не содержит заголовок инспектора."));
                    }
                    return actorResolver.resolve(safeRequest.createdBy())
                            .flatMap(actor -> {
                                List<RunToScenarioDraftResponse.MetricSnapshotDto> failedMetrics = failedMetrics(inspector, panel);
                                ScenarioBuilderDraftRequest draftRequest = toDraftRequest(runId, safeRequest, inspector, panel, failedMetrics, actor);
                                return scenarioBuilderService.createDraft(draftRequest)
                                        .map(draft -> response(runId, inspector, draft, failedMetrics, promotionContext(runId, draft, inspector, failedMetrics)));
                            });
                });
    }

    private ScenarioBuilderDraftRequest toDraftRequest(
            UUID runId,
            RunToScenarioDraftRequest request,
            RunInspectorResponse inspector,
            AgentEvaluationPanelResponse panel,
            List<RunToScenarioDraftResponse.MetricSnapshotDto> failedMetrics,
            String actor
    ) {
        RunInspectorResponse.RunHeaderDto header = inspector.runHeader();
        UUID projectId = request.projectId() == null ? header.projectId() : request.projectId();
        String checkType = firstNonBlank(request.checkType(), "regression");
        BigDecimal qualityThreshold = request.qualityThreshold() == null
                ? defaultThreshold(checkType, header.totalScore(), header.adjustedScore())
                : request.qualityThreshold();
        return ScenarioBuilderDraftRequest.builder()
                .projectId(projectId)
                .packageCode(firstNonBlank(request.packageCode(), packageCode(header.scenario(), runId)))
                .name(firstNonBlank(request.name(), scenarioName(header, runId)))
                .goal(firstNonBlank(request.goal(), scenarioGoal(header, failedMetrics)))
                .agentId(header.agentName())
                .agentLevel(header.agentLevel())
                .promptVersionId(firstNonBlank(request.promptVersionId(), latestPromptVersion(inspector)))
                .modelId(firstNonBlank(request.modelId(), header.modelName(), latestModelName(inspector)))
                .checkType(checkType)
                .qualityThreshold(qualityThreshold)
                .successCriteria(successCriteria(runId, failedMetrics))
                .requireHumanApproval(request.requireHumanApproval() == null || request.requireHumanApproval())
                .saveArtifacts(true)
                .compareWithBaseline(Boolean.TRUE.equals(request.compareWithBaseline()) || request.baselineId() != null)
                .baselineId(request.baselineId())
                .testDataConfig(testDataConfig(runId, inspector, panel, request.labels()))
                .edgeCasesConfig(edgeCasesConfig(inspector))
                .negativeScenariosConfig(negativeScenariosConfig(inspector, failedMetrics))
                .traceCheckConfig(traceCheckConfig(inspector))
                .pipelineConfig(pipelineConfig(runId, header, failedMetrics, request.labels()))
                .createdBy(actor)
                .build();
    }

    private RunToScenarioDraftResponse response(
            UUID runId,
            RunInspectorResponse inspector,
            ScenarioBuilderDraftResponse draft,
            List<RunToScenarioDraftResponse.MetricSnapshotDto> failedMetrics,
            Map<String, Object> promotionContext
    ) {
        RunInspectorResponse.RunHeaderDto header = inspector.runHeader();
        return RunToScenarioDraftResponse.builder()
                .sourceRunId(runId)
                .scorecardId(header.scorecardId())
                .draft(draft)
                .sourceRun(RunToScenarioDraftResponse.SourceRunSnapshotDto.builder()
                        .runId(runId)
                        .projectId(header.projectId())
                        .agentName(header.agentName())
                        .agentLevel(header.agentLevel())
                        .status(firstNonBlank(header.operationalStatus(), header.status()))
                        .modelName(header.modelName())
                        .verdict(header.verdict())
                        .totalScore(firstNonNull(header.totalScore(), header.adjustedScore(), header.confidence()))
                        .durationMs(header.durationMs())
                        .totalTokens(header.totalTokens())
                        .costUsd(header.costUsd())
                        .startedAt(header.startedAt())
                        .build())
                .failedMetrics(failedMetrics)
                .traceEventCount(inspector.traceEvents() == null ? 0 : inspector.traceEvents().size())
                .promotionContext(promotionContext)
                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
    }

    private Map<String, Object> testDataConfig(
            UUID runId,
            RunInspectorResponse inspector,
            AgentEvaluationPanelResponse panel,
            Map<String, Object> labels
    ) {
        Map<String, Object> config = orderedMap();
        put(config, "source", "run_inspector");
        put(config, "sourceRunId", runId.toString());
        put(config, "scenario", inspector.runHeader().scenario());
        put(config, "input", panel == null || panel.dataTabs() == null ? null : panel.dataTabs().input());
        put(config, "output", panel == null || panel.dataTabs() == null ? null : panel.dataTabs().output());
        put(config, "labels", labels);
        put(config, "evidence", evidence(inspector));
        put(config, "signals", inspector.rawSignals() == null ? List.of() : inspector.rawSignals().stream()
                .limit(MAX_METRICS_IN_DRAFT)
                .map(signal -> mapOf(
                        "code", signal.code(),
                        "displayName", signal.displayName(),
                        "source", signal.source(),
                        "observedAt", signal.observedAt() == null ? null : signal.observedAt().toString(),
                        "value", signal.value()
                ))
                .toList());
        return config;
    }

    private Map<String, Object> edgeCasesConfig(RunInspectorResponse inspector) {
        Map<String, Object> config = orderedMap();
        put(config, "missingSignals", inspector.missingSignals() == null ? List.of() : inspector.missingSignals().stream()
                .limit(MAX_METRICS_IN_DRAFT)
                .map(signal -> mapOf(
                        "signalCode", signal.signalCode(),
                        "displayName", signal.displayName(),
                        "source", signal.source(),
                        "reason", signal.reason(),
                        "recommendation", signal.recommendation()
                ))
                .toList());
        put(config, "suspiciousValues", inspector.suspiciousValues() == null ? List.of() : inspector.suspiciousValues().stream()
                .limit(MAX_METRICS_IN_DRAFT)
                .map(value -> mapOf(
                        "signalCode", value.signalCode(),
                        "displayName", value.displayName(),
                        "severity", value.severity(),
                        "reason", value.reason()
                ))
                .toList());
        return config;
    }

    private Map<String, Object> negativeScenariosConfig(
            RunInspectorResponse inspector,
            List<RunToScenarioDraftResponse.MetricSnapshotDto> failedMetrics
    ) {
        Map<String, Object> config = orderedMap();
        put(config, "failedMetrics", failedMetrics.stream()
                .map(metric -> mapOf(
                        "code", metric.code(),
                        "status", metric.status(),
                        "score", metric.score(),
                        "hardGate", metric.hardGate(),
                        "reason", metric.reason()
                ))
                .toList());
        put(config, "anomalies", inspector.anomalies() == null ? List.of() : inspector.anomalies().stream()
                .limit(MAX_METRICS_IN_DRAFT)
                .map(anomaly -> mapOf(
                        "code", anomaly.code(),
                        "title", anomaly.title(),
                        "severity", anomaly.severity(),
                        "metricCode", anomaly.metricCode(),
                        "explanation", anomaly.explanation()
                ))
                .toList());
        put(config, "riskTags", riskTags(inspector, failedMetrics));
        return config;
    }

    private Map<String, Object> traceCheckConfig(RunInspectorResponse inspector) {
        Map<String, Object> config = orderedMap();
        List<RunInspectorResponse.TraceEventDto> events = inspector.traceEvents() == null ? List.of() : inspector.traceEvents();
        put(config, "eventCount", events.size());
        put(config, "eventTypes", eventTypes(events));
        put(config, "integrityWarnings", traceIntegrityWarnings(events));
        put(config, "sampleEvents", events.stream()
                .limit(MAX_TRACE_EVENTS_IN_DRAFT)
                .map(event -> mapOf(
                        "id", event.id() == null ? null : event.id().toString(),
                        "traceId", event.traceId(),
                        "spanId", event.spanId(),
                        "parentSpanId", event.parentSpanId(),
                        "eventType", event.eventType(),
                        "name", event.name(),
                        "status", event.status(),
                        "startedAt", event.startedAt() == null ? null : event.startedAt().toString(),
                        "durationMs", event.durationMs(),
                        "agentName", event.agentName(),
                        "toolName", event.toolName(),
                        "decisionReason", event.decisionReason()
                ))
                .toList());
        return config;
    }

    private Map<String, Object> pipelineConfig(
            UUID runId,
            RunInspectorResponse.RunHeaderDto header,
            List<RunToScenarioDraftResponse.MetricSnapshotDto> failedMetrics,
            Map<String, Object> labels
    ) {
        Map<String, Object> config = orderedMap();
        put(config, "source", "run_to_scenario");
        put(config, "sourceRunId", runId.toString());
        put(config, "sourceScorecardId", header.scorecardId() == null ? null : header.scorecardId().toString());
        put(config, "sourceStatus", firstNonBlank(header.operationalStatus(), header.status()));
        put(config, "sourceVerdict", header.verdict());
        put(config, "sourceStartedAt", header.startedAt() == null ? null : header.startedAt().toString());
        put(config, "failedMetricCodes", failedMetrics.stream().map(RunToScenarioDraftResponse.MetricSnapshotDto::code).toList());
        put(config, "riskTags", riskTags(null, failedMetrics));
        put(config, "labels", labels);
        return config;
    }

    private Map<String, Object> promotionContext(
            UUID runId,
            ScenarioBuilderDraftResponse draft,
            RunInspectorResponse inspector,
            List<RunToScenarioDraftResponse.MetricSnapshotDto> failedMetrics
    ) {
        Map<String, Object> context = orderedMap();
        put(context, "sourceRunId", runId.toString());
        put(context, "draftId", draft.draftId() == null ? null : draft.draftId().toString());
        put(context, "scenarioBuilderPath", draft.draftId() == null
                ? "/ai-agent-testing/scenarios/new"
                : "/ai-agent-testing/scenarios/new?draftId=" + draft.draftId() + "&sourceRunId=" + runId);
        put(context, "failedMetricCount", failedMetrics.size());
        put(context, "traceEventCount", inspector.traceEvents() == null ? 0 : inspector.traceEvents().size());
        put(context, "validationValid", draft.validation() == null || draft.validation().valid());
        return context;
    }

    private List<RunToScenarioDraftResponse.MetricSnapshotDto> failedMetrics(
            RunInspectorResponse inspector,
            AgentEvaluationPanelResponse panel
    ) {
        Map<String, RunToScenarioDraftResponse.MetricSnapshotDto> result = new LinkedHashMap<>();
        if (inspector != null && inspector.metricsImpact() != null) {
            inspector.metricsImpact().stream()
                    .filter(metric -> isProblemStatus(metric.status()) || hasText(metric.missingDataReason()))
                    .limit(MAX_METRICS_IN_DRAFT)
                    .forEach(metric -> result.putIfAbsent(firstNonBlank(metric.metricCode(), metric.metricName(), "metric"),
                            RunToScenarioDraftResponse.MetricSnapshotDto.builder()
                                    .code(firstNonBlank(metric.metricCode(), metric.metricName(), "metric"))
                                    .status(firstNonBlank(metric.status(), hasText(metric.missingDataReason()) ? "missing_data" : "failed"))
                                    .score(metric.normalizedScore())
                                    .hardGate(isHardGate(metric.provenance()) || isProblemStatus(metric.status()))
                                    .reason(firstNonBlank(metric.missingDataReason(), valueFromMap(metric.provenance(), "reason", "description")))
                                    .build()));
        }
        if (panel != null && panel.qualityChecks() != null) {
            panel.qualityChecks().stream()
                    .filter(check -> check.blocking() || isProblemStatus(check.status()))
                    .limit(MAX_METRICS_IN_DRAFT)
                    .forEach(check -> result.putIfAbsent(firstNonBlank(check.metricCode(), check.code(), check.name(), "quality_check"),
                            RunToScenarioDraftResponse.MetricSnapshotDto.builder()
                                    .code(firstNonBlank(check.metricCode(), check.code(), check.name(), "quality_check"))
                                    .status(firstNonBlank(check.status(), check.severity(), "failed"))
                                    .score(check.scoreImpact())
                                    .hardGate(check.blocking())
                                    .reason(firstNonBlank(check.description(), check.name()))
                                    .build()));
        }
        return List.copyOf(result.values());
    }

    private List<Map<String, Object>> evidence(RunInspectorResponse inspector) {
        if (inspector.evidence() == null) {
            return List.of();
        }
        return inspector.evidence().stream()
                .limit(MAX_METRICS_IN_DRAFT)
                .map(item -> mapOf(
                        "id", item.id() == null ? null : item.id().toString(),
                        "artifactType", item.artifactType(),
                        "name", item.name(),
                        "uri", item.uri(),
                        "contentHash", item.contentHash(),
                        "createdAt", item.createdAt() == null ? null : item.createdAt().toString(),
                        "metadata", item.metadata()
                ))
                .toList();
    }

    private List<String> riskTags(
            RunInspectorResponse inspector,
            List<RunToScenarioDraftResponse.MetricSnapshotDto> failedMetrics
    ) {
        Set<String> tags = new LinkedHashSet<>();
        failedMetrics.stream()
                .filter(RunToScenarioDraftResponse.MetricSnapshotDto::hardGate)
                .findFirst()
                .ifPresent(ignored -> tags.add("hard_gate"));
        failedMetrics.stream()
                .map(RunToScenarioDraftResponse.MetricSnapshotDto::code)
                .filter(this::hasText)
                .map(code -> "metric:" + normalize(code))
                .forEach(tags::add);
        if (inspector != null) {
            if (inspector.missingSignals() != null && !inspector.missingSignals().isEmpty()) {
                tags.add("missing_signals");
            }
            if (inspector.suspiciousValues() != null && !inspector.suspiciousValues().isEmpty()) {
                tags.add("suspicious_values");
            }
            if (inspector.anomalies() != null && !inspector.anomalies().isEmpty()) {
                tags.add("anomalies");
            }
            RunInspectorResponse.RunHeaderDto header = inspector.runHeader();
            if (header != null && hasText(header.verdict())) {
                tags.add("verdict:" + normalize(header.verdict()));
            }
        }
        return List.copyOf(tags);
    }

    private String scenarioName(RunInspectorResponse.RunHeaderDto header, UUID runId) {
        return "Регрессия из прогона " + shortId(runId) + " · " + firstNonBlank(header.scenario(), header.agentName(), "AgentOps");
    }

    private String scenarioGoal(
            RunInspectorResponse.RunHeaderDto header,
            List<RunToScenarioDraftResponse.MetricSnapshotDto> failedMetrics
    ) {
        String metricPart = failedMetrics.isEmpty()
                ? "сохранить фактическое поведение и ключевые сигналы прогона"
                : "воспроизвести и закрыть проблемы метрик: " + joinMetricCodes(failedMetrics);
        return trimTo(
                "Проверить регрессионный сценарий для агента "
                        + firstNonBlank(header.agentName(), "AgentOps")
                        + " на основе реального прогона. Цель: "
                        + metricPart
                        + ", используя трассировку, сигналы и scorecard без синтетических данных.",
                1_000
        );
    }

    private String successCriteria(UUID runId, List<RunToScenarioDraftResponse.MetricSnapshotDto> failedMetrics) {
        if (failedMetrics.isEmpty()) {
            return "Сценарий считается успешным, если повторный прогон " + runId
                    + " завершается без новых блокирующих проверок, а scorecard и трассировка содержат все обязательные события.";
        }
        return trimTo(
                "Сценарий считается успешным, если повторный прогон " + runId
                        + " не воспроизводит проблемы метрик "
                        + joinMetricCodes(failedMetrics)
                        + ", не создает новых hard gate нарушений и сохраняет целостную трассировку.",
                2_000
        );
    }

    private BigDecimal defaultThreshold(String checkType, BigDecimal totalScore, BigDecimal adjustedScore) {
        BigDecimal score = firstNonNull(totalScore, adjustedScore);
        if (score != null && score.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal asPercent = score.compareTo(BigDecimal.ONE) <= 0 ? score.multiply(BigDecimal.valueOf(100)) : score;
            return asPercent.max(BigDecimal.valueOf(70)).min(BigDecimal.valueOf(95));
        }
        return "regression".equalsIgnoreCase(checkType) ? BigDecimal.valueOf(92) : BigDecimal.valueOf(90);
    }

    private String latestPromptVersion(RunInspectorResponse inspector) {
        if (inspector.traceEvents() == null) {
            return null;
        }
        return inspector.traceEvents().stream()
                .filter(event -> hasText(event.promptVersionId()))
                .reduce((left, right) -> right)
                .map(RunInspectorResponse.TraceEventDto::promptVersionId)
                .orElse(null);
    }

    private String latestModelName(RunInspectorResponse inspector) {
        if (inspector.traceEvents() == null) {
            return null;
        }
        return inspector.traceEvents().stream()
                .filter(event -> hasText(event.modelName()))
                .reduce((left, right) -> right)
                .map(RunInspectorResponse.TraceEventDto::modelName)
                .orElse(null);
    }

    private List<String> eventTypes(List<RunInspectorResponse.TraceEventDto> events) {
        Set<String> types = new LinkedHashSet<>();
        for (RunInspectorResponse.TraceEventDto event : events) {
            String type = firstNonBlank(event.eventType(), event.name(), event.spanKind());
            if (hasText(type)) {
                types.add(type);
            }
        }
        return List.copyOf(types);
    }

    private List<String> traceIntegrityWarnings(List<RunInspectorResponse.TraceEventDto> events) {
        List<String> warnings = new ArrayList<>();
        long withoutTraceId = events.stream().filter(event -> !hasText(event.traceId())).count();
        long withoutSpanId = events.stream().filter(event -> !hasText(event.spanId())).count();
        long withoutStartedAt = events.stream().filter(event -> event.startedAt() == null).count();
        if (withoutTraceId > 0) {
            warnings.add("События без traceId: " + withoutTraceId);
        }
        if (withoutSpanId > 0) {
            warnings.add("События без spanId: " + withoutSpanId);
        }
        if (withoutStartedAt > 0) {
            warnings.add("События без startedAt: " + withoutStartedAt);
        }
        return warnings;
    }

    private String packageCode(String scenario, UUID runId) {
        String source = firstNonBlank(scenario, "run-" + shortId(runId));
        String normalized = source.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-zа-я0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        return normalized.isBlank() ? "run-" + shortId(runId) : normalized;
    }

    private String joinMetricCodes(List<RunToScenarioDraftResponse.MetricSnapshotDto> metrics) {
        return String.join(", ", metrics.stream()
                .map(RunToScenarioDraftResponse.MetricSnapshotDto::code)
                .filter(this::hasText)
                .limit(6)
                .toList());
    }

    private String shortId(UUID runId) {
        return runId.toString().substring(0, 8);
    }

    private boolean isProblemStatus(String status) {
        String value = normalize(status);
        return value.contains("fail") || value.contains("error") || value.contains("block")
                || value.contains("missing") || value.contains("violation") || value.contains("warn");
    }

    private boolean isHardGate(Map<String, Object> provenance) {
        String value = valueFromMap(provenance, "hardGate", "hard_gate", "gateType", "gate_type");
        return value != null && ("true".equalsIgnoreCase(value) || value.toLowerCase(Locale.ROOT).contains("hard"));
    }

    private String valueFromMap(Map<String, Object> map, String... keys) {
        if (map == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            Object value = map.get(key);
            if (value != null && hasText(value.toString())) {
                return value.toString();
            }
        }
        return null;
    }

    private Map<String, Object> mapOf(Object... values) {
        Map<String, Object> map = orderedMap();
        for (int index = 0; index + 1 < values.length; index += 2) {
            if (values[index] instanceof String key && values[index + 1] != null) {
                map.put(key, values[index + 1]);
            }
        }
        return map;
    }

    private Map<String, Object> orderedMap() {
        return new LinkedHashMap<>();
    }

    private void put(Map<String, Object> map, String key, Object value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    @SafeVarargs
    private final <T> T firstNonNull(T... values) {
        if (values == null) {
            return null;
        }
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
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

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }

    private String trimTo(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
