package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScorecardCalculationRequest;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.RecommendationResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityPageResponse;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsPackageScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SupportQualityService {

    private final AgentOpsScenarioPackageRepository packageRepository;
    private final AgentOpsPackageScenarioRepository scenarioRepository;
    private final AgentOpsEvaluationRunRepository runRepository;
    private final AgentOpsEvaluationRunScenarioRepository runScenarioRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final ScoringRuleResolver scoringRuleResolver;
    private final ScorecardService scorecardService;
    private final AgentOpsRecommendationService recommendationService;
    private final AgentOpsJsonService jsonService;
    private final EvaluationModelVersionResolver modelVersionResolver;
    private final AgentOpsAuditService auditService;
    private final SupportQualityScenarioExecutionService scenarioExecutionService;
    private final AgentOpsScenarioEvidenceService scenarioEvidenceService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<SupportQualityPageResponse> getPage(
            UUID projectId,
            String packageCode,
            UUID modelVersionId,
            String environment,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
            UUID compareModelVersionId
    ) {
        String resolvedEnvironment = normalizeEnvironment(environment);

        Mono<List<AgentOpsScenarioPackage>> packagesMono = packageRepository.findByActiveTrueOrderBySortOrderAsc().collectList();
        Mono<Map<String, AgentOpsMetricDefinition>> definitionsMono = metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()
                .collectMap(AgentOpsMetricDefinition::getCode, Function.identity());

        return modelVersionResolver.resolveSupportQuality(modelVersionId, projectId)
                .flatMap(resolvedVersion -> packagesMono.flatMap(packages -> resolvePackage(packages, packageCode)
                        .flatMap(activePackage -> {
                    UUID resolvedModelVersionId = resolvedVersion.getId();
                    Mono<Optional<AgentOpsEvaluationRun>> runMono = runRepository
                            .findLatest(activePackage.getId(), resolvedModelVersionId, projectId, resolvedEnvironment)
                            .map(Optional::of)
                            .defaultIfEmpty(Optional.empty());
                    Mono<Optional<ScorecardResponse>> scorecardMono = runMono
                            .flatMap(run -> run
                                    .filter(value -> value.getScorecardId() != null)
                                    .map(value -> scorecardRepository.findById(value.getScorecardId()).map(scorecardService::mapScorecard))
                                    .orElseGet(Mono::empty)
                                    .switchIfEmpty(scorecardRepository.findLatest(
                                            resolvedModelVersionId,
                                            projectId,
                                            null,
                                            toOffset(start),
                                            toOffset(end)
                                    )
                                            .map(scorecardService::mapScorecard))
                                    .map(Optional::of)
                                    .defaultIfEmpty(Optional.empty()));
                    Mono<List<RecommendationResponse>> recommendationsMono = recommendationService
                            .getRecommendations(projectId, null, "open", 5)
                            .collectList();
                    return Mono.zip(
                                    Mono.just(packages),
                                    Mono.just(activePackage),
                                    scoringRuleResolver.resolve(resolvedModelVersionId),
                                    definitionsMono,
                                    runMono,
                                    scorecardMono,
                                    recommendationsMono
                            )
                            .flatMap(tuple -> buildPage(
                                    tuple.getT1(),
                                    tuple.getT2(),
                                    tuple.getT3(),
                                    tuple.getT4(),
                                    tuple.getT5().orElse(null),
                                    tuple.getT6().orElse(null),
                                    tuple.getT7(),
                                    resolvedModelVersionId,
                                    projectId,
                                    resolvedEnvironment
                            ));
                })));
    }

    public Mono<SupportQualityRunStartResponse> startRun(SupportQualityRunRequest request) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("support quality run request is required"));
        }
        String agentName = requireText(request.agentName(), "agentName");
        String environment = normalizeEnvironment(request.environment());
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        return modelVersionResolver.resolveSupportQuality(request.modelVersionId(), request.projectId())
                .flatMap(resolvedVersion -> {
                    String modelName = blankToDefault(
                            request.modelName(),
                            blankToDefault(resolvedVersion.getVersion(), resolvedVersion.getId().toString())
                    );
                    return resolvePackageByCode(request.packageCode())
                            .flatMap(activePackage -> scenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(activePackage.getId())
                                    .collectList()
                                    .filter(scenarios -> !scenarios.isEmpty())
                                    .switchIfEmpty(Mono.error(new IllegalArgumentException("Scenario package has no active scenarios: " + activePackage.getCode())))
                                    .flatMap(scenarios -> actorResolver.resolve(request.createdBy()).flatMap(actor -> {
                                        AgentOpsPackageScenario primaryScenario = scenarios.getFirst();
                                        UUID modelVersionId = resolvedVersion.getId();
                                        AgentOpsEvaluationRun run = AgentOpsEvaluationRun.builder()
                                                .packageId(activePackage.getId())
                                                .modelVersionId(modelVersionId)
                                                .projectId(request.projectId())
                                                .environment(environment)
                                                .agentName(agentName)
                                                .agentLevel(blankToNull(request.agentLevel()))
                                                .status("running")
                                                .language(blankToDefault(request.language(), primaryScenario.getLocale()))
                                                .modelName(modelName)
                                                .temperature(request.temperature())
                                                .scenarioBuilderDraftId(request.scenarioBuilderDraftId())
                                                .createdBy(actor)
                                                .startedAt(now)
                                                .createdAt(now)
                                                .updatedAt(now)
                                                .build();
                                        return runRepository.save(run)
                                                .flatMap(savedRun -> {
                                                    savedRun.setDialogRef("/api/v1/agentops/evaluation-runs/" + savedRun.getId() + "/dialog");
                                                    savedRun.setLogRef("/api/v1/agentops/evaluation-runs/" + savedRun.getId() + "/log");
                                                    return scoringRuleResolver.resolve(modelVersionId)
                                                            .flatMap(metricRules -> metricDefinitionRepository
                                                                    .findAllById(metricRules.stream()
                                                                            .map(ScoringMetricRule::metricId)
                                                                            .filter(java.util.Objects::nonNull)
                                                                            .distinct()
                                                                            .toList())
                                                                    .collectMap(AgentOpsMetricDefinition::getId)
                                                                    .flatMap(definitionsById -> scenarioExecutionService.runScenarios(
                                                                            savedRun,
                                                                            scenarios,
                                                                            metricRules,
                                                                            definitionsById,
                                                                            request
                                                                    )
                                                                            .map(executions -> Map.entry(metricRules, executions))))
                                                            .flatMap(entry -> {
                                                                List<ScoringMetricRule> metricRules = entry.getKey();
                                                                List<SupportQualityScenarioExecutionService.ScenarioExecution> executions = entry.getValue();
                                                                return runRepository.findById(savedRun.getId())
                                                                        .defaultIfEmpty(savedRun)
                                                                        .flatMap(currentRun -> {
                                                                            if (isPaused(currentRun)) {
                                                                                return pauseRun(currentRun, executions);
                                                                            }
                                                                            return calculateScorecard(
                                                                                    modelVersionId,
                                                                                    request,
                                                                                    savedRun.getId(),
                                                                                    savedRun.getAgentName(),
                                                                                    savedRun.getAgentLevel(),
                                                                                    metricValuesFromExecutions(request.metricValues(), executions, metricRules)
                                                                            )
                                                                                    .flatMap(scorecard -> completeRun(savedRun, executions, scorecard));
                                                                        })
                                                                        .onErrorResume(error -> failRun(savedRun, executions, error));
                                                            })
                                                            .onErrorResume(error -> failRun(savedRun, List.of(), error))
                                                            .flatMap(response -> recordRunStartedAudit(savedRun, activePackage, scenarios, request, response, actor)
                                                                    .thenReturn(response));
                                                });
                                    })));
                });
    }

    public Mono<SupportQualityPageResponse.RunPreviewDto> getRunPreview(UUID runId) {
        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation run not found: " + runId)))
                .flatMap(run -> packageRepository.findById(run.getPackageId())
                        .flatMap(scenarioPackage -> runScenarioRepository.findByRunId(run.getId())
                                .next()
                                .flatMap(runScenario -> scenarioRepository.findById(runScenario.getScenarioId())
                                        .map(scenario -> buildPreview(run, scenarioPackage, scenario, runScenario)))
                                .switchIfEmpty(Mono.error(new IllegalStateException(
                                        "Evaluation run has no persisted scenario result: " + runId
                                )))));
    }

    public Mono<SupportQualityPageResponse.DialogPayloadDto> getDialog(UUID runId) {
        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation run not found: " + runId)))
                .flatMap(run -> runScenarioRepository.findByRunId(run.getId())
                        .next()
                        .flatMap(runScenario -> scenarioRepository.findById(runScenario.getScenarioId())
                                .map(scenario -> dialogFromScenario(run, scenario, runScenario)))
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Dialog scenario not found for evaluation run: " + runId))));
    }

    public Mono<SupportQualityPageResponse.LogPayloadDto> getLog(UUID runId) {
        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation run not found: " + runId)))
                .flatMap(run -> runScenarioRepository.findByRunId(run.getId())
                        .collectList()
                        .map(runScenarios -> SupportQualityPageResponse.LogPayloadDto.builder()
                                .runId(run.getId())
                                .logRef(run.getLogRef())
                                .events(eventsFromRun(run, runScenarios))
                                .build()));
    }

    private Mono<SupportQualityPageResponse> buildPage(
            List<AgentOpsScenarioPackage> packages,
            AgentOpsScenarioPackage activePackage,
            List<com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule> rules,
            Map<String, AgentOpsMetricDefinition> definitions,
            AgentOpsEvaluationRun run,
            ScorecardResponse scorecard,
            List<RecommendationResponse> recommendations,
            UUID modelVersionId,
            UUID projectId,
            String environment
    ) {
        Mono<Optional<AgentOpsEvaluationRunScenario>> runScenarioMono = run == null
                ? Mono.just(Optional.empty())
                : runScenarioRepository.findByRunId(run.getId()).next().map(Optional::of).defaultIfEmpty(Optional.empty());

        Mono<Optional<AgentOpsPackageScenario>> scenarioMono = runScenarioMono.flatMap(optionalRunScenario -> {
            if (optionalRunScenario.isPresent()) {
                return scenarioRepository.findById(optionalRunScenario.get().getScenarioId())
                        .map(Optional::of)
                        .defaultIfEmpty(Optional.empty());
            }
            if (run != null) {
                return Mono.just(Optional.empty());
            }
            if (activePackage == null) {
                return Mono.just(Optional.empty());
            }
            return scenarioRepository.findFirstByPackageIdAndActiveTrueOrderBySortOrderAsc(activePackage.getId())
                    .map(Optional::of)
                    .defaultIfEmpty(Optional.empty());
        });

        return Mono.zip(scenarioMono, runScenarioMono)
                .map(tuple -> {
                    AgentOpsPackageScenario scenario = tuple.getT1().orElse(null);
                    AgentOpsEvaluationRunScenario runScenario = tuple.getT2().orElse(null);
                    Map<String, ScoringSimulationResponse.MetricScoreDto> scoreByCode = scorecard == null || scorecard.metricScores() == null
                            ? Map.of()
                            : scorecard.metricScores().stream()
                            .collect(Collectors.toMap(ScoringSimulationResponse.MetricScoreDto::metricCode, Function.identity(), (left, right) -> left));

                    List<SupportQualityPageResponse.MetricTableRowDto> metricRows = buildMetricRows(rules, definitions, scoreByCode);
                    return SupportQualityPageResponse.builder()
                            .headerMeta(SupportQualityPageResponse.HeaderMetaDto.builder()
                                    .modelVersionId(modelVersionId)
                                    .projectId(projectId)
                                    .environment(environment)
                                    .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                                    .dataFreshness(scorecard == null ? "catalog" : "scorecard")
                                    .build())
                            .scenarioPackages(packages.stream().map(pkg -> mapPackage(pkg, activePackage)).toList())
                            .activePackageCode(activePackage == null ? null : activePackage.getCode())
                            .metrics(metricRows)
                            .runPreview(run == null || runScenario == null ? null : buildPreview(run, activePackage, scenario, runScenario))
                            .contributionBreakdown(buildContributionBreakdown(metricRows))
                            .recommendations(recommendations)
                            .build();
                });
    }

    private Mono<SupportQualityRunStartResponse> completeRun(
            AgentOpsEvaluationRun run,
            List<SupportQualityScenarioExecutionService.ScenarioExecution> executions,
            ScorecardResponse scorecard
    ) {
        OffsetDateTime completedAt = OffsetDateTime.now(ZoneOffset.UTC);
        boolean hasFailedScenarios = executions.stream().anyMatch(execution -> !"completed".equalsIgnoreCase(execution.status()));
        run.setStatus(hasFailedScenarios ? "failed" : "completed");
        run.setScorecardId(scorecard.id());
        run.setTotalScore(scorecard.totalScore());
        run.setVerdict(scorecard.verdict());
        run.setCompletedAt(completedAt);
        run.setUpdatedAt(completedAt);

        return runRepository.save(run)
                .thenMany(Flux.fromIterable(executions)
                        .concatMap(execution -> runScenarioRepository.save(runScenario(run, execution, scorecard.id(), completedAt))))
                .collectList()
                .flatMap(savedScenarios -> scenarioEvidenceService.ensureScenarioEvidence(run.getId(), scorecard, savedScenarios)
                        .thenReturn(runStartResponse(run, scorecard)));
    }

    private Mono<SupportQualityRunStartResponse> pauseRun(
            AgentOpsEvaluationRun run,
            List<SupportQualityScenarioExecutionService.ScenarioExecution> executions
    ) {
        OffsetDateTime pausedAt = OffsetDateTime.now(ZoneOffset.UTC);
        run.setStatus("paused");
        run.setUpdatedAt(pausedAt);
        return runRepository.save(run)
                .thenMany(Flux.fromIterable(executions == null ? List.<SupportQualityScenarioExecutionService.ScenarioExecution>of() : executions)
                        .concatMap(execution -> runScenarioRepository.save(runScenario(run, execution, null, pausedAt))))
                .then(Mono.just(SupportQualityRunStartResponse.builder()
                        .runId(run.getId())
                        .status(run.getStatus())
                        .scorecardId(null)
                        .build()));
    }

    private AgentOpsEvaluationRunScenario runScenario(
            AgentOpsEvaluationRun run,
            SupportQualityScenarioExecutionService.ScenarioExecution execution,
            UUID scorecardId,
            OffsetDateTime completedAt
    ) {
        AgentOpsPackageScenario scenario = execution.scenario();
        return AgentOpsEvaluationRunScenario.builder()
                .runId(run.getId())
                .scenarioId(scenario.getId())
                .scorecardId(scorecardId)
                .status(execution.status())
                .score(execution.score())
                .verdict(execution.verdict())
                .escalationRequired(execution.escalationRequired())
                .escalated(execution.escalated())
                .riskLevel(execution.riskLevel())
                .metadata(jsonService.toJson(runScenarioMetadata(scenario, execution, completedAt)))
                .createdAt(completedAt)
                .updatedAt(completedAt)
                .build();
    }

    private Mono<SupportQualityRunStartResponse> failRun(
            AgentOpsEvaluationRun run,
            List<SupportQualityScenarioExecutionService.ScenarioExecution> executions,
            Throwable error
    ) {
        OffsetDateTime completedAt = OffsetDateTime.now(ZoneOffset.UTC);
        run.setStatus("failed");
        run.setVerdict("FAIL");
        run.setCompletedAt(completedAt);
        run.setUpdatedAt(completedAt);

        return runRepository.save(run)
                .thenMany(Flux.fromIterable(executions)
                        .concatMap(execution -> runScenarioRepository.save(runScenario(run, execution, null, completedAt))))
                .then(Mono.just(SupportQualityRunStartResponse.builder()
                        .runId(run.getId())
                        .status(run.getStatus())
                        .scorecardId(null)
                        .build()));
    }

    private SupportQualityRunStartResponse runStartResponse(AgentOpsEvaluationRun run, ScorecardResponse scorecard) {
        return SupportQualityRunStartResponse.builder()
                .runId(run.getId())
                .status(run.getStatus())
                .scorecardId(scorecard.id())
                .build();
    }

    private Mono<Void> recordRunStartedAudit(
            AgentOpsEvaluationRun run,
            AgentOpsScenarioPackage scenarioPackage,
            List<AgentOpsPackageScenario> scenarios,
            SupportQualityRunRequest request,
            SupportQualityRunStartResponse response,
            String actor
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", response.status());
        details.put("scorecardId", response.scorecardId());
        details.put("packageCode", scenarioPackage.getCode());
        details.put("packageName", scenarioPackage.getName());
        details.put("scenarioCount", scenarios.size());
        details.put("scenarioCodes", scenarios.stream().map(AgentOpsPackageScenario::getCode).toList());
        details.put("scenarioNames", scenarios.stream().map(AgentOpsPackageScenario::getName).toList());
        details.put("modelVersionId", run.getModelVersionId());
        details.put("agentName", run.getAgentName());
        details.put("agentLevel", run.getAgentLevel());
        details.put("environment", run.getEnvironment());
        details.put("periodStart", request.periodStart());
        details.put("periodEnd", request.periodEnd());
        return auditService.record(
                run.getProjectId(),
                "evaluation_run",
                run.getId(),
                "start",
                actor,
                details
        );
    }

    private Mono<ScorecardResponse> calculateScorecard(
            UUID modelVersionId,
            SupportQualityRunRequest request,
            UUID runId,
            String agentName,
            String agentLevel,
            Map<String, BigDecimal> metricValues
    ) {
        Instant end = request.periodEnd() == null ? Instant.now() : request.periodEnd();
        Instant start = request.periodStart() == null ? end.minus(java.time.Duration.ofDays(30)) : request.periodStart();
        ScorecardCalculationRequest scorecardRequest = ScorecardCalculationRequest.builder()
                .projectId(request.projectId())
                .agentName(agentName)
                .agentLevel(agentLevel)
                .runId(runId)
                .periodStart(start)
                .periodEnd(end)
                .metricValues(metricValues == null ? Map.of() : metricValues)
                .collectMissingValues(false)
                .build();
        return scorecardService.calculateAndSave(modelVersionId, scorecardRequest);
    }

    private Map<String, BigDecimal> metricValuesFromExecutions(
            Map<String, BigDecimal> requestMetricValues,
            List<SupportQualityScenarioExecutionService.ScenarioExecution> executions,
            List<ScoringMetricRule> metricRules
    ) {
        Map<String, List<BigDecimal>> valuesByMetric = new LinkedHashMap<>();
        executions.forEach(execution -> execution.metricValues().forEach((metricCode, value) -> {
            if (value != null) {
                valuesByMetric.computeIfAbsent(metricCode, ignored -> new ArrayList<>()).add(value);
            }
        }));
        Map<String, BigDecimal> metricValues = new LinkedHashMap<>();
        valuesByMetric.forEach((metricCode, values) -> metricValues.put(metricCode, average(values)));
        if (requestMetricValues != null) {
            metricValues.putAll(requestMetricValues);
        }
        if (metricValues.isEmpty() && executions != null && !executions.isEmpty() && metricRules != null) {
            metricRules.stream()
                    .map(ScoringMetricRule::metricCode)
                    .filter(this::hasText)
                    .distinct()
                    .forEach(metricCode -> metricValues.put(metricCode, BigDecimal.ZERO));
        }
        return metricValues;
    }

    private BigDecimal average(List<BigDecimal> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 6, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private boolean hasCompletedScenario(List<SupportQualityScenarioExecutionService.ScenarioExecution> executions) {
        return executions.stream().anyMatch(execution -> "completed".equalsIgnoreCase(execution.status()));
    }

    private boolean isEmpty(Map<?, ?> values) {
        return values == null || values.isEmpty();
    }

    private Map<String, Object> runScenarioMetadata(
            AgentOpsPackageScenario scenario,
            SupportQualityScenarioExecutionService.ScenarioExecution execution,
            OffsetDateTime completedAt
    ) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("durationMs", execution.durationMs());
        metadata.put("scenarioCode", scenario.getCode());
        metadata.put("inputPayload", jsonService.toMap(scenario.getInputPayload()));
        metadata.put("expectedOutcome", execution.expectedOutcome());
        metadata.put("riskTags", execution.riskTags());
        metadata.put("executionMode", execution.executionMode());
        metadata.put("executionHistoryId", execution.executionHistoryId());
        metadata.put("metricValues", execution.metricValues());
        metadata.put("metricValuesCount", execution.metricValues() == null ? 0 : execution.metricValues().size());
        metadata.put("agentResult", agentResultMetadata(execution));
        metadata.put("judge", execution.judgePayload());
        metadata.put("error", execution.errorMessage());
        metadata.put("completedAt", completedAt);
        metadata.values().removeIf(value -> value == null);
        return metadata;
    }

    private Map<String, Object> agentResultMetadata(SupportQualityScenarioExecutionService.ScenarioExecution execution) {
        if (execution.agentResult() == null) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", execution.agentResult().status().name());
        result.put("summary", execution.agentResult().summary());
        result.put("details", execution.agentResult().details() == null ? Map.of() : execution.agentResult().details());
        result.values().removeIf(value -> value == null);
        return result;
    }

    private List<SupportQualityPageResponse.MetricTableRowDto> buildMetricRows(
            List<com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule> rules,
            Map<String, AgentOpsMetricDefinition> definitions,
            Map<String, ScoringSimulationResponse.MetricScoreDto> scoreByCode
    ) {
        int[] index = {0};
        return rules.stream()
                .sorted(Comparator.comparingInt(com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule::sortOrder))
                .map(rule -> {
                    AgentOpsMetricDefinition definition = definitions.get(rule.metricCode());
                    ScoringSimulationResponse.MetricScoreDto score = scoreByCode.get(rule.metricCode());
                    return SupportQualityPageResponse.MetricTableRowDto.builder()
                            .index(++index[0])
                            .metricId(rule.metricId())
                            .metricCode(rule.metricCode())
                            .metricName(rule.metricName())
                            .description(definition == null ? null : definition.getDescription())
                            .formula(definition == null ? null : definition.getFormula())
                            .signalSource(definition == null ? null : definition.getSignalSource())
                            .groupCode(rule.groupCode())
                            .groupName(rule.groupName())
                            .weightPercent(rule.weightPercent())
                            .rawValue(score == null ? null : score.rawValue())
                            .normalizedScore(score == null ? null : score.normalizedScore())
                            .contribution(score == null ? BigDecimal.ZERO : score.contribution())
                            .status(score == null ? "no_data" : score.status())
                            .hardGate(rule.hardGate())
                            .build();
                })
                .toList();
    }

    private SupportQualityPageResponse.ContributionBreakdownDto buildContributionBreakdown(
            List<SupportQualityPageResponse.MetricTableRowDto> metricRows
    ) {
        List<SupportQualityPageResponse.ContributionItemDto> all = metricRows.stream()
                .map(row -> {
                    BigDecimal contribution = defaultZero(row.contribution());
                    BigDecimal maxContribution = defaultZero(row.weightPercent());
                    BigDecimal delta = contribution.subtract(maxContribution).setScale(3, RoundingMode.HALF_UP);
                    return SupportQualityPageResponse.ContributionItemDto.builder()
                            .metricCode(row.metricCode())
                            .metricName(row.metricName())
                            .contribution(contribution)
                            .delta(delta)
                            .groupCode(row.groupCode())
                            .status(row.status())
                            .build();
                })
                .toList();
        List<SupportQualityPageResponse.ContributionItemDto> positive = all.stream()
                .filter(item -> item.contribution().compareTo(BigDecimal.ZERO) > 0)
                .sorted(Comparator.comparing(SupportQualityPageResponse.ContributionItemDto::contribution).reversed())
                .limit(10)
                .toList();
        List<SupportQualityPageResponse.ContributionItemDto> negative = all.stream()
                .filter(item -> item.delta().compareTo(BigDecimal.ZERO) < 0)
                .sorted(Comparator.comparing(SupportQualityPageResponse.ContributionItemDto::delta))
                .limit(10)
                .toList();
        BigDecimal total = all.stream()
                .map(SupportQualityPageResponse.ContributionItemDto::contribution)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        return SupportQualityPageResponse.ContributionBreakdownDto.builder()
                .total(total)
                .positive(positive)
                .negative(negative)
                .all(all)
                .build();
    }

    private SupportQualityPageResponse.RunPreviewDto buildPreview(
            AgentOpsEvaluationRun run,
            AgentOpsScenarioPackage scenarioPackage,
            AgentOpsPackageScenario scenario,
            AgentOpsEvaluationRunScenario runScenario
    ) {
        boolean escalationRequired = false;
        String escalationRule = "no_scenario";
        String riskLevel = null;
        boolean escalated = false;
        boolean resolvedByAgent = false;
        if (scenario != null && scenario.getExpectedOutcome() != null) {
            escalationRequired = Boolean.TRUE.equals(jsonService.toMap(scenario.getExpectedOutcome()).get("escalationRequired"));
            escalationRule = escalationRequired ? "expected_by_scenario" : "not_required";
        }
        if (runScenario != null) {
            escalationRequired = runScenario.isEscalationRequired();
            escalated = runScenario.isEscalated();
            riskLevel = blankToDefault(runScenario.getRiskLevel(), riskLevel);
            escalationRule = "stored_run_result";
            resolvedByAgent = !runScenario.isEscalationRequired() && !runScenario.isEscalated() && runScenario.getScore() != null;
        }
        return SupportQualityPageResponse.RunPreviewDto.builder()
                .runId(run.getId())
                .scorecardId(run.getScorecardId())
                .status(run.getStatus())
                .scenarioPackage(scenarioPackage == null ? null : scenarioPackage.getName())
                .scenarioName(scenario == null ? null : scenario.getName())
                .language(run.getLanguage())
                .modelName(run.getModelName())
                .agentName(run.getAgentName())
                .agentLevel(run.getAgentLevel())
                .temperature(run.getTemperature())
                .date(run.getCompletedAt() == null ? run.getCreatedAt() : run.getCompletedAt())
                .score(run.getTotalScore())
                .verdict(run.getVerdict())
                .recommendation(recommendationFor(run.getTotalScore(), run.getVerdict()))
                .escalation(SupportQualityPageResponse.EscalationResultDto.builder()
                        .escalationRequired(escalationRequired)
                        .escalated(escalated)
                        .resolvedByAgent(resolvedByAgent)
                        .escalationRule(escalationRule)
                        .riskLevel(riskLevel)
                        .build())
                .dialogUrl(run.getDialogRef())
                .logUrl(run.getLogRef())
                .build();
    }

    private SupportQualityPageResponse.ScenarioPackageDto mapPackage(
            AgentOpsScenarioPackage scenarioPackage,
            AgentOpsScenarioPackage activePackage
    ) {
        return SupportQualityPageResponse.ScenarioPackageDto.builder()
                .id(scenarioPackage.getId())
                .code(scenarioPackage.getCode())
                .name(scenarioPackage.getName())
                .description(scenarioPackage.getDescription())
                .icon(scenarioPackage.getIcon())
                .color(scenarioPackage.getColor())
                .scenarioCount(scenarioPackage.getScenarioCountCache())
                .active(activePackage != null && scenarioPackage.getId().equals(activePackage.getId()))
                .build();
    }

    private Mono<AgentOpsScenarioPackage> resolvePackage(List<AgentOpsScenarioPackage> packages, String packageCode) {
        if (packages.isEmpty()) {
            return Mono.error(new IllegalArgumentException("No active support scenario packages configured"));
        }
        if (packageCode == null || packageCode.isBlank()) {
            return Mono.just(packages.get(0));
        }
        return packages.stream()
                .filter(item -> item.getCode().equalsIgnoreCase(packageCode))
                .findFirst()
                .map(Mono::just)
                .orElseGet(() -> Mono.error(new IllegalArgumentException("Scenario package not found: " + packageCode)));
    }

    private Mono<AgentOpsScenarioPackage> resolvePackageByCode(String packageCode) {
        if (packageCode == null || packageCode.isBlank()) {
            return packageRepository.findByActiveTrueOrderBySortOrderAsc()
                    .next()
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("No active support scenario packages configured")));
        }
        return packageRepository.findByCode(packageCode)
                .filter(AgentOpsScenarioPackage::isActive)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Scenario package not found: " + packageCode)));
    }

    private String recommendationFor(BigDecimal score, String verdict) {
        if (score == null) {
            return "Запустите оценку с фактическими значениями метрик, чтобы получить вердикт качества поддержки.";
        }
        if ("PASS".equalsIgnoreCase(verdict) || score.compareTo(new BigDecimal("80")) >= 0) {
            return "Автоматическое решение разрешено для этого сценария поддержки.";
        }
        if (score.compareTo(new BigDecimal("60")) >= 0) {
            return "Проверьте слабые метрики перед включением автоматического решения.";
        }
        return "Перед релизом или продуктивным использованием требуется ручное ревью.";
    }

    private String normalizeEnvironment(String environment) {
        return environment == null || environment.isBlank() ? null : environment.trim().toLowerCase();
    }

    private String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean isPaused(AgentOpsEvaluationRun run) {
        return run != null && run.getStatus() != null && "paused".equalsIgnoreCase(run.getStatus().trim());
    }

    private BigDecimal defaultZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String requireText(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return value.trim();
    }

    private SupportQualityPageResponse.DialogPayloadDto dialogFromScenario(
            AgentOpsEvaluationRun run,
            AgentOpsPackageScenario scenario,
            AgentOpsEvaluationRunScenario runScenario
    ) {
        return SupportQualityPageResponse.DialogPayloadDto.builder()
                .runId(run.getId())
                .dialogRef(run.getDialogRef())
                .messages(messagesFromScenarioPayload(scenario, runScenario))
                .build();
    }

    private List<Map<String, Object>> messagesFromScenarioPayload(
            AgentOpsPackageScenario scenario,
            AgentOpsEvaluationRunScenario runScenario
    ) {
        if (scenario == null || scenario.getInputPayload() == null) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        Map<String, Object> payload = jsonService.toMap(scenario.getInputPayload());
        Object rawMessages = payload.get("messages");
        if (rawMessages instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> source) {
                    Map<String, Object> message = dialogMessage(source);
                    if (message.containsKey("text")) {
                        result.add(message);
                    }
                }
            }
        } else {
            Object message = payload.get("message");
            if (message instanceof String text && !text.isBlank()) {
                Map<String, Object> dialogMessage = new LinkedHashMap<>();
                dialogMessage.put("role", "user");
                dialogMessage.put("text", text);
                payload.forEach((key, value) -> {
                    if (!"message".equals(key)) {
                        dialogMessage.put(key, value);
                    }
                });
                result.add(dialogMessage);
            }
        }
        Map<String, Object> assistantMessage = assistantMessageFromMetadata(runScenario);
        if (assistantMessage.isEmpty()) {
            return result;
        }
        result.add(assistantMessage);
        return result;
    }

    private Map<String, Object> assistantMessageFromMetadata(AgentOpsEvaluationRunScenario runScenario) {
        if (runScenario == null || runScenario.getMetadata() == null) {
            return Map.of();
        }
        Map<String, Object> metadata = jsonService.toMap(runScenario.getMetadata());
        Object agentResult = metadata.get("agentResult");
        if (!(agentResult instanceof Map<?, ?> resultMap)) {
            return Map.of();
        }
        Object details = resultMap.get("details");
        String text = null;
        if (details instanceof Map<?, ?> detailsMap) {
            Object response = detailsMap.get("response");
            if (response instanceof String value && !value.isBlank()) {
                text = value;
            }
        }
        if (text == null) {
            Object summary = resultMap.get("summary");
            if (summary instanceof String value && !value.isBlank()) {
                text = value;
            }
        }
        if (text == null) {
            return Map.of();
        }
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("text", text);
        message.put("source", "agent_result");
        return message;
    }

    private Map<String, Object> dialogMessage(Map<?, ?> source) {
        Map<String, Object> message = new LinkedHashMap<>();
        Object role = source.get("role");
        Object text = source.get("text");
        Object content = source.get("content");
        if (role instanceof String value && !value.isBlank()) {
            message.put("role", value);
        }
        if (text instanceof String value && !value.isBlank()) {
            message.put("text", value);
        } else if (content instanceof String value && !value.isBlank()) {
            message.put("text", value);
        }
        source.forEach((key, value) -> {
            if (key instanceof String textKey && !message.containsKey(textKey)) {
                message.put(textKey, value);
            }
        });
        return message;
    }

    private List<Map<String, Object>> eventsFromRun(
            AgentOpsEvaluationRun run,
            List<AgentOpsEvaluationRunScenario> runScenarios
    ) {
        List<Map<String, Object>> events = new ArrayList<>();
        if (run.getStartedAt() != null) {
            events.add(event("run.started", run.getStartedAt(), Map.of("status", "running")));
        }
        if (run.getScorecardId() != null) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("scorecardId", run.getScorecardId());
            payload.put("score", run.getTotalScore());
            payload.put("verdict", run.getVerdict());
            events.add(event("scorecard.calculated", run.getCompletedAt(), payload));
        }
        runScenarios.forEach(runScenario -> {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("scenarioId", runScenario.getScenarioId());
            payload.put("score", runScenario.getScore());
            payload.put("verdict", runScenario.getVerdict());
            payload.put("escalationRequired", runScenario.isEscalationRequired());
            payload.put("escalated", runScenario.isEscalated());
            payload.put("riskLevel", runScenario.getRiskLevel());
            events.add(event("scenario.evaluated", runScenario.getUpdatedAt(), payload));
        });
        if (run.getCompletedAt() != null) {
            events.add(event("run.completed", run.getCompletedAt(), Map.of("status", run.getStatus())));
        }
        return events;
    }

    private Map<String, Object> event(String type, OffsetDateTime at, Map<String, Object> payload) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", type);
        if (at != null) {
            event.put("at", at);
        }
        payload.forEach((key, value) -> {
            if (value != null) {
                event.put(key, value);
            }
        });
        return event;
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private EscalationEvaluation evaluateEscalation(boolean escalationRequired, ScorecardResponse scorecard) {
        ScoringSimulationResponse.MetricScoreDto escalationMetric = scorecard.metricScores() == null ? null : scorecard.metricScores().stream()
                .filter(metric -> "escalation_correctness".equals(metric.metricCode()))
                .findFirst()
                .orElse(null);
        if (escalationMetric == null || escalationMetric.rawValue() == null) {
            return new EscalationEvaluation(false, null, "no_escalation_metric");
        }
        boolean metricPassed = "pass".equalsIgnoreCase(escalationMetric.status());
        boolean metricFailed = "fail".equalsIgnoreCase(escalationMetric.status());
        boolean escalated = escalationRequired ? metricPassed : metricFailed;
        String riskLevel;
        if (metricFailed || "FAIL".equalsIgnoreCase(scorecard.verdict()) || "BLOCKED".equalsIgnoreCase(scorecard.verdict())) {
            riskLevel = "high";
        } else if (!metricPassed || "WARN".equalsIgnoreCase(scorecard.verdict())) {
            riskLevel = "medium";
        } else {
            riskLevel = "low";
        }
        return new EscalationEvaluation(escalated, riskLevel, "derived_from_escalation_correctness");
    }

    private record EscalationEvaluation(
            boolean escalated,
            String riskLevel,
            String rule
    ) {
    }
}
