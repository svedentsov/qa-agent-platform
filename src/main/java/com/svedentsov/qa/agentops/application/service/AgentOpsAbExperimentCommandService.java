package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAbExperimentPromoteRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAbExperimentRequest;
import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAbExperimentRunRequest;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAbExperimentRunProgressResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse;
import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperiment;
import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperimentMetricSnapshot;
import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperimentRun;
import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperimentRunStep;
import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperimentVariant;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentMetricSnapshotRepository;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentRepository;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentRunRepository;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentRunStepRepository;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentVariantRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.shared.tokenization.TokenizationService;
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

@Service
@RequiredArgsConstructor
public class AgentOpsAbExperimentCommandService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final TypeReference<List<ScoringSimulationResponse.MetricScoreDto>> METRIC_SCORE_LIST = new TypeReference<>() {
    };

    private final AgentOpsAbExperimentRepository experimentRepository;
    private final AgentOpsAbExperimentVariantRepository variantRepository;
    private final AgentOpsAbExperimentMetricSnapshotRepository metricSnapshotRepository;
    private final AgentOpsAbExperimentRunRepository runRepository;
    private final AgentOpsAbExperimentRunStepRepository stepRepository;
    private final SupportQualityService supportQualityService;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsJsonService jsonService;
    private final TokenizationService tokenizationService;
    private final BackgroundTaskSupervisor backgroundTaskSupervisor;
    private final AgentOpsActorResolver actorResolver;
    private final BackgroundAuthorizationService backgroundAuthorizationService;

    public Mono<AgentOpsAbExperiment> create(AgentOpsAbExperimentRequest request) {
        AgentOpsAbExperimentRequest safe = request == null ? AgentOpsAbExperimentRequest.builder().build() : request;
        validateCreateRequest(safe);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return actorResolver.resolve(safe.createdBy())
                .map(actor -> AgentOpsAbExperiment.builder()
                .projectId(safe.projectId())
                .code(blankToDefault(safe.code(), slug(safe.name())))
                .name(safe.name().trim())
                .description(blankToNull(safe.description()))
                .experimentType(blankToDefault(safe.experimentType(), "PROMPT"))
                .scenarioName(blankToDefault(safe.scenarioName(), safe.name().trim()))
                .status("DRAFT")
                .environment(blankToNull(safe.environment()))
                .packageCode(blankToNull(safe.packageCode()))
                .agentName(blankToDefault(safe.agentName(), safe.name().trim()))
                .agentLevel(blankToNull(safe.agentLevel()))
                .language(blankToNull(safe.language()))
                .modelName(blankToNull(safe.modelName()))
                .temperature(safe.temperature())
                .periodStart(safe.periodStart())
                .periodEnd(safe.periodEnd())
                .ownerName(blankToNull(safe.ownerName()))
                .summary(jsonService.toJson(safe.summary() == null ? Map.of() : safe.summary()))
                .problemCases(jsonService.toJson(List.of()))
                .recommendations(jsonService.toJson(List.of()))
                .createdBy(actor)
                .createdAt(now)
                .updatedAt(now)
                .build())
                .flatMap(experiment -> experimentRepository.save(experiment)
                .flatMap(saved -> saveInitialVariants(saved, safe, now).thenReturn(saved)));
    }

    public Mono<AgentOpsAbExperimentRunProgressResponse> launchRun(UUID experimentId, AgentOpsAbExperimentRunRequest request) {
        if (experimentId == null) {
            return Mono.error(new IllegalArgumentException("experimentId обязателен"));
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String requestedActor = request == null ? null : request.requestedBy();
        return actorResolver.resolve(requestedActor)
                .flatMap(actor -> experimentRepository.findById(experimentId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("A/B-эксперимент не найден: " + experimentId)))
                .flatMap(experiment -> runRepository.findLatestByExperimentId(experimentId)
                        .filter(run -> "RUNNING".equalsIgnoreCase(run.getStatus()))
                        .flatMap(this::progressForRun)
                        .switchIfEmpty(Mono.defer(() -> backgroundAuthorizationService.captureLease(
                                        IamPermissionCatalog.AGENTOPS_MODEL_EDIT,
                                        AuthorizationResourceScope.instance("agentops-ab-experiment:" + experimentId)
                                )
                                .flatMap(snapshot -> createRun(
                                        experiment,
                                        AgentOpsAbExperimentRunRequest.builder()
                                                .requestedBy(actor)
                                                .forceRecalculate(request == null ? null : request.forceRecalculate())
                                                .build(),
                                        now,
                                        snapshot
                                ))))));
    }

    public Mono<AgentOpsAbExperimentRunProgressResponse> getProgress(UUID experimentId) {
        if (experimentId == null) {
            return Mono.error(new IllegalArgumentException("experimentId обязателен"));
        }
        return runRepository.findLatestByExperimentId(experimentId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("A/B-запуск не найден для эксперимента: " + experimentId)))
                .flatMap(this::progressForRun);
    }

    public Mono<AgentOpsAbExperiment> promoteVariant(UUID experimentId, AgentOpsAbExperimentPromoteRequest request) {
        if (experimentId == null) {
            return Mono.error(new IllegalArgumentException("experimentId обязателен"));
        }
        AgentOpsAbExperimentPromoteRequest safe = request == null ? AgentOpsAbExperimentPromoteRequest.builder().build() : request;
        return actorResolver.resolve(safe.requestedBy())
                .flatMap(actor -> experimentRepository.findById(experimentId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("A/B-эксперимент не найден: " + experimentId)))
                .flatMap(experiment -> variantRepository.findByExperimentIdAndRole(experimentId, "VARIANT")
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Вариант не найден для эксперимента: " + experimentId)))
                        .flatMap(variant -> {
                            if (safe.variantId() != null && !safe.variantId().equals(variant.getId())) {
                                return Mono.error(new IllegalArgumentException("В этом MVP можно продвигать только вариант"));
                            }
                            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                            experiment.setWinningVariantId(variant.getId());
                            experiment.setStatus("PROMOTED");
                            experiment.setUpdatedAt(now);
                            variant.setPrimaryVariant(true);
                            variant.setUpdatedAt(now);
                            Mono<Void> resetBaseline = variantRepository.findByExperimentIdAndRole(experimentId, "BASELINE")
                                    .flatMap(baseline -> {
                                        baseline.setPrimaryVariant(false);
                                        baseline.setUpdatedAt(now);
                                        return variantRepository.save(baseline);
                                    })
                                    .then();
                            return resetBaseline
                                    .then(variantRepository.save(variant))
                                    .then(experimentRepository.save(experiment));
                        })));
    }

    public Mono<AgentOpsAbExperimentRunProgressResponse> cancelRun(UUID experimentId) {
        if (experimentId == null) {
            return Mono.error(new IllegalArgumentException("experimentId обязателен"));
        }
        return actorResolver.resolve(null)
                .flatMap(actor -> runRepository.findLatestByExperimentId(experimentId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("A/B-запуск не найден для эксперимента: " + experimentId)))
                .flatMap(run -> {
                    if (!"RUNNING".equalsIgnoreCase(run.getStatus())) {
                        return progressForRun(run);
                    }
                    OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                    run.setStatus("CANCELLED");
                    run.setProgressPercent(run.getProgressPercent() == null ? BigDecimal.ZERO : run.getProgressPercent());
                    run.setCompletedAt(now);
                    run.setUpdatedAt(now);
                    return runRepository.save(run)
                            .flatMap(saved -> markExperimentStatus(saved.getExperimentId(), "CANCELLED", now)
                                    .thenMany(stepRepository.findByAbRunIdOrderByStepOrderAsc(saved.getId()))
                                    .flatMap(step -> {
                                        if ("RUNNING".equalsIgnoreCase(step.getStatus()) || "PENDING".equalsIgnoreCase(step.getStatus())) {
                                            step.setStatus("CANCELLED");
                                            step.setFinishedAt(now);
                                            step.setUpdatedAt(now);
                                        }
                                        return stepRepository.save(step);
                                    })
                                    .then(progressForRun(saved)));
                }));
    }

    private Mono<AgentOpsAbExperimentRunProgressResponse> createRun(
            AgentOpsAbExperiment experiment,
            AgentOpsAbExperimentRunRequest request,
            OffsetDateTime now,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        String requestedBy = request == null ? null : blankToNull(request.requestedBy());
        AgentOpsAbExperimentRun run = AgentOpsAbExperimentRun.builder()
                .experimentId(experiment.getId())
                .status("RUNNING")
                .progressPercent(BigDecimal.ZERO)
                .startedAt(now)
                .createdBy(requestedBy)
                .summary(jsonService.toJson(Map.of(
                        "forceRecalculate", request != null && Boolean.TRUE.equals(request.forceRecalculate()),
                        "mode", "support_quality_paired_run"
                )))
                .createdAt(now)
                .updatedAt(now)
                .build();
        return runRepository.save(run)
                .flatMap(saved -> {
                    experiment.setStatus("RUNNING");
                    experiment.setCurrentRunId(saved.getId());
                    experiment.setUpdatedAt(now);
                    return experimentRepository.save(experiment)
                            .then(saveDefaultSteps(saved, now))
                            .then(Mono.defer(() -> {
                                backgroundTaskSupervisor.launch(
                                        "agentops-ab-experiment:" + saved.getId(),
                                        backgroundAuthorizationService.authorizeStreamingSideEffect(
                                                        authorizationSnapshot,
                                                        () -> executeSupportQualityPair(
                                                                experiment,
                                                                saved,
                                                                request,
                                                                authorizationSnapshot
                                                        ))
                                                .then()
                                                .onErrorResume(error -> failAbRun(saved, error)
                                                        .then(Mono.error(error)))
                                );
                                return progressForRun(saved);
                            }));
                });
    }

    private Mono<AgentOpsAbExperimentRun> executeSupportQualityPair(
            AgentOpsAbExperiment experiment,
            AgentOpsAbExperimentRun run,
            AgentOpsAbExperimentRunRequest request,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        String requestedBy = request == null ? null : blankToNull(request.requestedBy());
        Mono<AgentOpsAbExperimentVariant> baselineMono = variantRepository.findByExperimentIdAndRole(experiment.getId(), "BASELINE")
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Базовая версия не найдена для эксперимента: " + experiment.getId())));
        Mono<AgentOpsAbExperimentVariant> variantMono = variantRepository.findByExperimentIdAndRole(experiment.getId(), "VARIANT")
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Вариант не найден для эксперимента: " + experiment.getId())));

        return Mono.zip(baselineMono, variantMono)
                .flatMap(tuple -> {
                    AgentOpsAbExperimentVariant baseline = tuple.getT1();
                    AgentOpsAbExperimentVariant variant = tuple.getT2();
                    OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                    return markStep(run.getId(), "prepare_dataset", "COMPLETED", 100, now)
                            .then(markStep(run.getId(), "baseline_execution", "RUNNING", 30, now))
                            .then(saveRunProgress(run, "RUNNING", 24, null, now))
                            .then(backgroundAuthorizationService.authorizeSideEffect(
                                    authorizationSnapshot,
                                    () -> supportQualityService.startRun(
                                            toSupportQualityRequest(experiment, baseline, requestedBy))))
                            .flatMap(baselineResponse -> {
                                OffsetDateTime afterBaseline = OffsetDateTime.now(ZoneOffset.UTC);
                                run.setBaselineEvaluationRunId(baselineResponse.runId());
                                return markStep(run.getId(), "baseline_execution", supportStepStatus(baselineResponse), supportStepProgress(baselineResponse), afterBaseline)
                                        .then(markStep(run.getId(), "variant_execution", "RUNNING", 30, afterBaseline))
                                        .then(saveRunProgress(run, "RUNNING", 52, null, afterBaseline))
                                        .then(backgroundAuthorizationService.authorizeSideEffect(
                                                authorizationSnapshot,
                                                () -> supportQualityService.startRun(
                                                        toSupportQualityRequest(experiment, variant, requestedBy))))
                                        .flatMap(variantResponse -> {
                                            OffsetDateTime afterVariant = OffsetDateTime.now(ZoneOffset.UTC);
                                            run.setVariantEvaluationRunId(variantResponse.runId());
                                            return markStep(run.getId(), "variant_execution", supportStepStatus(variantResponse), supportStepProgress(variantResponse), afterVariant)
                                                    .then(markStep(run.getId(), "metric_aggregation", "RUNNING", 45, afterVariant))
                                                    .then(saveRunProgress(run, "RUNNING", 72, null, afterVariant))
                                                    .then(fetchPairScorecards(baselineResponse, variantResponse))
                                                    .flatMap(pair -> finalizeSupportQualityPair(experiment, run, baselineResponse, variantResponse, pair));
                                        });
                            });
                })
                .onErrorResume(error -> failAbRun(run, error));
    }

    private Mono<SupportQualityPairScorecards> fetchPairScorecards(
            SupportQualityRunStartResponse baselineResponse,
            SupportQualityRunStartResponse variantResponse
    ) {
        Mono<Optional<AgentOpsScorecard>> baselineScorecard = scorecardById(baselineResponse.scorecardId());
        Mono<Optional<AgentOpsScorecard>> variantScorecard = scorecardById(variantResponse.scorecardId());
        return Mono.zip(baselineScorecard, variantScorecard)
                .map(tuple -> new SupportQualityPairScorecards(tuple.getT1(), tuple.getT2()));
    }

    private Mono<AgentOpsAbExperimentRun> finalizeSupportQualityPair(
            AgentOpsAbExperiment experiment,
            AgentOpsAbExperimentRun run,
            SupportQualityRunStartResponse baselineResponse,
            SupportQualityRunStartResponse variantResponse,
            SupportQualityPairScorecards scorecards
    ) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        boolean hasScorecards = scorecards.baseline().isPresent() && scorecards.variant().isPresent();
        String finalStatus = hasScorecards ? "COMPLETED" : "FAILED";
        String errorMessage = hasScorecards ? null : supportQualityMissingScorecardMessage(baselineResponse, variantResponse);
        Mono<Void> refreshSnapshots = hasScorecards
                ? refreshMetricSnapshotsFromScorecards(experiment, run, scorecards.baseline().orElseThrow(), scorecards.variant().orElseThrow(), now)
                : Mono.empty();

        return refreshSnapshots
                .then(markStep(run.getId(), "metric_aggregation", hasScorecards ? "COMPLETED" : "FAILED", hasScorecards ? 100 : 65, now))
                .then(markStep(run.getId(), "problem_cases", hasScorecards ? "COMPLETED" : "PENDING", hasScorecards ? 100 : 0, now))
                .then(markStep(run.getId(), "recommendations", hasScorecards ? "COMPLETED" : "PENDING", hasScorecards ? 100 : 0, now))
                .then(updateExperimentFromSupportQuality(experiment, run, baselineResponse, variantResponse, scorecards, finalStatus, now))
                .then(completeAbRun(run, finalStatus, errorMessage, now));
    }

    private Mono<Void> refreshMetricSnapshotsFromScorecards(
            AgentOpsAbExperiment experiment,
            AgentOpsAbExperimentRun run,
            AgentOpsScorecard baselineScorecard,
            AgentOpsScorecard variantScorecard,
            OffsetDateTime now
    ) {
        Map<String, ScoringSimulationResponse.MetricScoreDto> baselineScores = scoreByCode(baselineScorecard);
        Map<String, ScoringSimulationResponse.MetricScoreDto> variantScores = scoreByCode(variantScorecard);
        List<String> metricCodes = new ArrayList<>();
        baselineScores.keySet().forEach(code -> addUnique(metricCodes, code));
        variantScores.keySet().forEach(code -> addUnique(metricCodes, code));
        if (metricCodes.isEmpty()) {
            return Mono.empty();
        }
        return Flux.fromIterable(metricCodes)
                .index()
                .concatMap(tuple -> upsertMetricSnapshot(
                        experiment.getId(),
                        run.getId(),
                        tuple.getT2(),
                        baselineScores.get(tuple.getT2()),
                        variantScores.get(tuple.getT2()),
                        tuple.getT1().intValue() + 1,
                        baselineScorecard,
                        variantScorecard,
                        now
                ))
                .then();
    }

    private Mono<AgentOpsAbExperimentMetricSnapshot> upsertMetricSnapshot(
            UUID experimentId,
            UUID runId,
            String metricCode,
            ScoringSimulationResponse.MetricScoreDto baselineScore,
            ScoringSimulationResponse.MetricScoreDto variantScore,
            int sortOrder,
            AgentOpsScorecard baselineScorecard,
            AgentOpsScorecard variantScorecard,
            OffsetDateTime now
    ) {
        BigDecimal baselineValue = metricValue(baselineScore);
        BigDecimal variantValue = metricValue(variantScore);
        BigDecimal deltaValue = delta(baselineValue, variantValue);
        BigDecimal deltaPercent = deltaPercent(baselineValue, variantValue);
        return metricSnapshotRepository.findByExperimentIdAndMetricCode(experimentId, metricCode)
                .defaultIfEmpty(AgentOpsAbExperimentMetricSnapshot.builder()
                        .experimentId(experimentId)
                        .metricCode(metricCode)
                        .createdAt(now)
                        .build())
                .flatMap(snapshot -> {
                    snapshot.setRunId(runId);
                    snapshot.setMetricName(metricName(metricCode, baselineScore, variantScore));
                    snapshot.setUnit(unitForMetric(metricCode));
                    snapshot.setDirection(directionForMetric(metricCode));
                    snapshot.setBaselineValue(baselineValue);
                    snapshot.setVariantValue(variantValue);
                    snapshot.setDeltaValue(deltaValue);
                    snapshot.setDeltaPercent(deltaPercent);
                    snapshot.setBaselineSeries(jsonService.toJson(scoreSeries(baselineScorecard, baselineValue)));
                    snapshot.setVariantSeries(jsonService.toJson(scoreSeries(variantScorecard, variantValue)));
                    snapshot.setSortOrder(sortOrder);
                    snapshot.setUpdatedAt(now);
                    return metricSnapshotRepository.save(snapshot);
                });
    }

    private Mono<Void> updateExperimentFromSupportQuality(
            AgentOpsAbExperiment experiment,
            AgentOpsAbExperimentRun run,
            SupportQualityRunStartResponse baselineResponse,
            SupportQualityRunStartResponse variantResponse,
            SupportQualityPairScorecards scorecards,
            String finalStatus,
            OffsetDateTime now
    ) {
        Map<String, Object> summary = new LinkedHashMap<>(jsonService.toMap(experiment.getSummary()));
        Map<String, Object> supportQuality = new LinkedHashMap<>();
        supportQuality.put("baselineEvaluationRunId", idString(baselineResponse.runId()));
        supportQuality.put("variantEvaluationRunId", idString(variantResponse.runId()));
        supportQuality.put("baselineScorecardId", idString(baselineResponse.scorecardId()));
        supportQuality.put("variantScorecardId", idString(variantResponse.scorecardId()));
        supportQuality.put("baselineStatus", baselineResponse.status());
        supportQuality.put("variantStatus", variantResponse.status());
        supportQuality.put("abRunId", idString(run.getId()));
        supportQuality.put("executionMode", "support_quality_paired_run");
        scorecards.baseline().ifPresent(scorecard -> supportQuality.put("baselineTotalScore", scorecard.getTotalScore()));
        scorecards.variant().ifPresent(scorecard -> supportQuality.put("variantTotalScore", scorecard.getTotalScore()));
        if (scorecards.baseline().isPresent() && scorecards.variant().isPresent()) {
            AgentOpsScorecard baselineScorecard = scorecards.baseline().orElseThrow();
            AgentOpsScorecard variantScorecard = scorecards.variant().orElseThrow();
            BigDecimal baselineScore = baselineScorecard.getTotalScore();
            BigDecimal variantScore = variantScorecard.getTotalScore();
            BigDecimal scoreDelta = delta(baselineScore, variantScore);
            supportQuality.put("totalScoreDelta", scoreDelta);
            summary.put("decision", scoreDelta != null && scoreDelta.compareTo(BigDecimal.ZERO) > 0 ? "promote_variant" : "keep_baseline");
            experiment.setConfidence(scoreToConfidence(variantScore));
            experiment.setProblemCases(jsonService.toJson(problemCasesFromScorecards(baselineScorecard, variantScorecard)));
            experiment.setRecommendations(jsonService.toJson(recommendationsFromScorecards(baselineScorecard, variantScorecard)));
        }
        summary.put("supportQuality", supportQuality);
        experiment.setSummary(jsonService.toJson(summary));
        experiment.setStatus(finalStatus);
        experiment.setCurrentRunId(run.getId());
        experiment.setUpdatedAt(now);
        return experimentRepository.save(experiment).then();
    }

    private Mono<AgentOpsAbExperimentRun> completeAbRun(
            AgentOpsAbExperimentRun run,
            String status,
            String errorMessage,
            OffsetDateTime now
    ) {
        run.setStatus(status);
        if ("COMPLETED".equalsIgnoreCase(status)) {
            run.setProgressPercent(HUNDRED);
        } else if (run.getProgressPercent() == null) {
            run.setProgressPercent(BigDecimal.ZERO);
        }
        run.setCompletedAt(now);
        run.setErrorMessage(errorMessage);
        run.setUpdatedAt(now);
        Map<String, Object> summary = new LinkedHashMap<>(jsonService.toMap(run.getSummary()));
        summary.put("status", status);
        summary.put("errorMessage", errorMessage);
        summary.put("baselineEvaluationRunId", idString(run.getBaselineEvaluationRunId()));
        summary.put("variantEvaluationRunId", idString(run.getVariantEvaluationRunId()));
        run.setSummary(jsonService.toJson(summary));
        return runRepository.save(run);
    }

    private Mono<AgentOpsAbExperimentRun> failAbRun(AgentOpsAbExperimentRun run, Throwable error) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String message = error == null ? "Парный support-quality запуск завершился с ошибкой" : error.getMessage();
        return markStep(run.getId(), "metric_aggregation", "FAILED", 0, now)
                .then(completeAbRun(run, "FAILED", message, now))
                .flatMap(saved -> markExperimentStatus(saved.getExperimentId(), "FAILED", now).thenReturn(saved));
    }

    private Mono<AgentOpsAbExperimentRun> saveRunProgress(
            AgentOpsAbExperimentRun run,
            String status,
            int progress,
            String errorMessage,
            OffsetDateTime now
    ) {
        run.setStatus(status);
        run.setProgressPercent(BigDecimal.valueOf(progress));
        run.setErrorMessage(errorMessage);
        run.setUpdatedAt(now);
        return runRepository.save(run);
    }

    private Mono<Void> markStep(UUID runId, String stepKey, String status, int progress, OffsetDateTime now) {
        return stepRepository.findByAbRunIdAndStepKey(runId, stepKey)
                .flatMap(step -> {
                    step.setStatus(status);
                    step.setProgressPercent(BigDecimal.valueOf(progress));
                    if (step.getStartedAt() == null && ("RUNNING".equalsIgnoreCase(status) || "COMPLETED".equalsIgnoreCase(status) || "FAILED".equalsIgnoreCase(status))) {
                        step.setStartedAt(now);
                    }
                    if ("COMPLETED".equalsIgnoreCase(status) || "FAILED".equalsIgnoreCase(status) || "CANCELLED".equalsIgnoreCase(status)) {
                        step.setFinishedAt(now);
                    } else if ("RUNNING".equalsIgnoreCase(status)) {
                        step.setFinishedAt(null);
                    }
                    step.setUpdatedAt(now);
                    return stepRepository.save(step);
                })
                .then();
    }

    private SupportQualityRunRequest toSupportQualityRequest(
            AgentOpsAbExperiment experiment,
            AgentOpsAbExperimentVariant variant,
            String requestedBy
    ) {
        return SupportQualityRunRequest.builder()
                .projectId(experiment.getProjectId())
                .packageCode(blankToNull(experiment.getPackageCode()))
                .modelVersionId(variant.getModelVersionId())
                .environment(blankToNull(experiment.getEnvironment()))
                .agentName(agentNameForVariant(experiment, variant))
                .agentLevel(blankToNull(experiment.getAgentLevel()))
                .language(blankToNull(experiment.getLanguage()))
                .modelName(blankToNull(experiment.getModelName()))
                .temperature(experiment.getTemperature())
                .periodStart(toInstant(experiment.getPeriodStart()))
                .periodEnd(toInstant(experiment.getPeriodEnd()))
                .metricValues(Map.of())
                .createdBy(requestedBy)
                .build();
    }

    private Mono<Void> saveInitialVariants(
            AgentOpsAbExperiment experiment,
            AgentOpsAbExperimentRequest request,
            OffsetDateTime now
    ) {
        AgentOpsAbExperimentVariant baseline = AgentOpsAbExperimentVariant.builder()
                .experimentId(experiment.getId())
                .role("BASELINE")
                .label(blankToDefault(request.baselineLabel(), "Базовая версия"))
                .versionLabel(blankToDefault(request.baselineVersionLabel(), "v1"))
                .promptTitle("Системная инструкция")
                .promptContent(request.baselinePromptContent().trim())
                .promptVariables(jsonService.toJson(Map.of()))
                .tokenCount(estimateTokens(request.baselinePromptContent()))
                .primaryVariant(true)
                .createdAt(now)
                .updatedAt(now)
                .build();
        AgentOpsAbExperimentVariant variant = AgentOpsAbExperimentVariant.builder()
                .experimentId(experiment.getId())
                .role("VARIANT")
                .label(blankToDefault(request.variantLabel(), "Вариант"))
                .versionLabel(blankToDefault(request.variantVersionLabel(), "v2"))
                .promptTitle("Системная инструкция")
                .promptContent(request.variantPromptContent().trim())
                .promptVariables(jsonService.toJson(Map.of()))
                .tokenCount(estimateTokens(request.variantPromptContent()))
                .primaryVariant(false)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return variantRepository.save(baseline)
                .then(variantRepository.save(variant))
                .then();
    }

    private Mono<Void> saveDefaultSteps(AgentOpsAbExperimentRun run, OffsetDateTime now) {
        List<AgentOpsAbExperimentRunStep> steps = List.of(
                step(run.getId(), 1, "prepare_dataset", "Подготовка датасета", "Фиксация парного набора вопросов и источников.", "PENDING", 0, null, null),
                step(run.getId(), 2, "baseline_execution", "Запуск базовой версии", "Прогон базовой инструкции по контрольным сценариям.", "PENDING", 0, null, null),
                step(run.getId(), 3, "variant_execution", "Запуск варианта", "Прогон экспериментальной инструкции по тому же набору сценариев.", "PENDING", 0, null, null),
                step(run.getId(), 4, "metric_aggregation", "Агрегация метрик", "Расчет Precision, Recall, F1, MRR, nDCG@5, latency и cost.", "PENDING", 0, null, null),
                step(run.getId(), 5, "problem_cases", "Поиск проблемных кейсов", "Сопоставление базовой версии и варианта по вопросам с деградацией.", "PENDING", 0, null, null),
                step(run.getId(), 6, "recommendations", "Финальный вердикт", "Формирование рекомендации по продвижению варианта.", "PENDING", 0, null, null)
        );
        return stepRepository.deleteByAbRunId(run.getId())
                .thenMany(Flux.fromIterable(steps).concatMap(stepRepository::save))
                .then();
    }

    private AgentOpsAbExperimentRunStep step(
            UUID runId,
            int order,
            String key,
            String title,
            String description,
            String status,
            int progress,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt
    ) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return AgentOpsAbExperimentRunStep.builder()
                .abRunId(runId)
                .stepOrder(order)
                .stepKey(key)
                .title(title)
                .description(description)
                .status(status)
                .progressPercent(BigDecimal.valueOf(progress))
                .startedAt(startedAt)
                .finishedAt(finishedAt)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private Mono<AgentOpsAbExperimentRunProgressResponse> progressForRun(AgentOpsAbExperimentRun run) {
        return stepRepository.findByAbRunIdOrderByStepOrderAsc(run.getId())
                .map(this::toProgressStep)
                .collectList()
                .map(steps -> toProgressResponse(run, steps));
    }

    private Mono<Void> markExperimentStatus(UUID experimentId, String status, OffsetDateTime now) {
        return experimentRepository.findById(experimentId)
                .flatMap(experiment -> {
                    if ("PROMOTED".equalsIgnoreCase(experiment.getStatus())) {
                        return Mono.just(experiment);
                    }
                    experiment.setStatus(status);
                    experiment.setUpdatedAt(now);
                    return experimentRepository.save(experiment);
                })
                .then();
    }

    private AgentOpsAbExperimentRunProgressResponse toProgressResponse(
            AgentOpsAbExperimentRun run,
            List<AgentOpsAbExperimentRunProgressResponse.StepDto> steps
    ) {
        return AgentOpsAbExperimentRunProgressResponse.builder()
                .experimentId(run.getExperimentId())
                .runId(run.getId())
                .status(run.getStatus())
                .progressPercent(run.getProgressPercent())
                .startedAt(run.getStartedAt())
                .completedAt(run.getCompletedAt())
                .errorMessage(run.getErrorMessage())
                .steps(steps)
                .build();
    }

    private AgentOpsAbExperimentRunProgressResponse.StepDto toProgressStep(AgentOpsAbExperimentRunStep step) {
        return AgentOpsAbExperimentRunProgressResponse.StepDto.builder()
                .stepKey(step.getStepKey())
                .order(step.getStepOrder())
                .title(step.getTitle())
                .description(step.getDescription())
                .status(step.getStatus())
                .progressPercent(step.getProgressPercent())
                .startedAt(step.getStartedAt())
                .finishedAt(step.getFinishedAt())
                .build();
    }

    private Mono<Optional<AgentOpsScorecard>> scorecardById(UUID scorecardId) {
        if (scorecardId == null) {
            return Mono.just(Optional.empty());
        }
        return scorecardRepository.findById(scorecardId)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
    }

    private Map<String, ScoringSimulationResponse.MetricScoreDto> scoreByCode(AgentOpsScorecard scorecard) {
        if (scorecard == null || scorecard.getMetricScores() == null) {
            return Map.of();
        }
        Map<String, ScoringSimulationResponse.MetricScoreDto> scores = new LinkedHashMap<>();
        jsonService.read(scorecard.getMetricScores(), METRIC_SCORE_LIST, List.of()).forEach(score -> {
            if (score != null && !isBlank(score.metricCode())) {
                scores.putIfAbsent(score.metricCode().trim(), score);
            }
        });
        return scores;
    }

    private List<Map<String, Object>> scoreSeries(AgentOpsScorecard scorecard, BigDecimal value) {
        if (scorecard == null || value == null) {
            return List.of();
        }
        String label = scorecard.getCalculatedAt() == null
                ? "оценка"
                : scorecard.getCalculatedAt().toLocalDate().toString();
        return List.of(Map.of("label", label, "value", value));
    }

    private List<Map<String, Object>> problemCasesFromScorecards(
            AgentOpsScorecard baselineScorecard,
            AgentOpsScorecard variantScorecard
    ) {
        Map<String, ScoringSimulationResponse.MetricScoreDto> baselineScores = scoreByCode(baselineScorecard);
        Map<String, ScoringSimulationResponse.MetricScoreDto> variantScores = scoreByCode(variantScorecard);
        List<String> metricCodes = new ArrayList<>();
        baselineScores.keySet().forEach(code -> addUnique(metricCodes, code));
        variantScores.keySet().forEach(code -> addUnique(metricCodes, code));

        List<Map<String, Object>> cases = new ArrayList<>();
        for (String metricCode : metricCodes) {
            ScoringSimulationResponse.MetricScoreDto baseline = baselineScores.get(metricCode);
            ScoringSimulationResponse.MetricScoreDto variant = variantScores.get(metricCode);
            BigDecimal baselineValue = metricValue(baseline);
            BigDecimal variantValue = metricValue(variant);
            BigDecimal valueDelta = delta(baselineValue, variantValue);
            boolean degraded = metricDegraded(metricCode, valueDelta);
            boolean thresholdProblem = thresholdProblem(variant);
            if (!degraded && !thresholdProblem) {
                continue;
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("question", metricName(metricCode, baseline, variant));
            row.put("baselineResult", metricResultLabel(baselineValue, baseline));
            row.put("variantResult", metricResultLabel(variantValue, variant));
            row.put("problemType", degraded ? "Деградация метрики" : "Нарушение порога качества");
            row.put("priority", problemPriority(variant, degraded));
            row.put("inspectorPath", "/agentops/run-inspector?runId=" + idString(variantScorecard.getRunId()) + "&metricCode=" + metricCode);
            cases.add(row);
            if (cases.size() >= 10) {
                break;
            }
        }
        return cases;
    }

    private List<Map<String, Object>> recommendationsFromScorecards(
            AgentOpsScorecard baselineScorecard,
            AgentOpsScorecard variantScorecard
    ) {
        BigDecimal baselineScore = baselineScorecard.getTotalScore();
        BigDecimal variantScore = variantScorecard.getTotalScore();
        BigDecimal scoreDelta = delta(baselineScore, variantScore);
        boolean improved = scoreDelta != null && scoreDelta.compareTo(BigDecimal.ZERO) > 0;
        List<Map<String, Object>> recommendations = new ArrayList<>();

        Map<String, Object> decision = new LinkedHashMap<>();
        decision.put("text", improved
                ? "Вариант улучшил итоговую оценку: " + scoreText(baselineScore) + " -> " + scoreText(variantScore) + "."
                : "Вариант не улучшил итоговую оценку: " + scoreText(baselineScore) + " -> " + scoreText(variantScore) + ".");
        decision.put("tone", improved ? "positive" : "warning");
        decision.put("baselineScore", baselineScore);
        decision.put("variantScore", variantScore);
        decision.put("scoreDelta", scoreDelta);
        recommendations.add(decision);

        List<MetricDelta> metricDeltas = metricDeltas(baselineScorecard, variantScorecard);
        metricDeltas.stream()
                .filter(MetricDelta::degraded)
                .limit(3)
                .map(delta -> metricRecommendation(delta, "warning"))
                .forEach(recommendations::add);

        if (recommendations.size() == 1) {
            metricDeltas.stream()
                    .filter(delta -> delta.delta() != null && !delta.degraded())
                    .limit(3)
                    .map(delta -> metricRecommendation(delta, "info"))
                    .forEach(recommendations::add);
        }
        if (recommendations.size() == 1) {
            Map<String, Object> coverage = new LinkedHashMap<>();
            coverage.put("text", "В scorecard нет сопоставимых метрик для детальной рекомендации.");
            coverage.put("tone", "info");
            coverage.put("baselineMetricCount", scoreByCode(baselineScorecard).size());
            coverage.put("variantMetricCount", scoreByCode(variantScorecard).size());
            recommendations.add(coverage);
        }
        return recommendations;
    }

    private List<MetricDelta> metricDeltas(AgentOpsScorecard baselineScorecard, AgentOpsScorecard variantScorecard) {
        Map<String, ScoringSimulationResponse.MetricScoreDto> baselineScores = scoreByCode(baselineScorecard);
        Map<String, ScoringSimulationResponse.MetricScoreDto> variantScores = scoreByCode(variantScorecard);
        List<String> metricCodes = new ArrayList<>();
        baselineScores.keySet().forEach(code -> addUnique(metricCodes, code));
        variantScores.keySet().forEach(code -> addUnique(metricCodes, code));
        List<MetricDelta> deltas = new ArrayList<>();
        for (String metricCode : metricCodes) {
            ScoringSimulationResponse.MetricScoreDto baseline = baselineScores.get(metricCode);
            ScoringSimulationResponse.MetricScoreDto variant = variantScores.get(metricCode);
            BigDecimal baselineValue = metricValue(baseline);
            BigDecimal variantValue = metricValue(variant);
            BigDecimal valueDelta = delta(baselineValue, variantValue);
            deltas.add(new MetricDelta(
                    metricCode,
                    metricName(metricCode, baseline, variant),
                    baselineValue,
                    variantValue,
                    valueDelta,
                    valueDelta == null ? null : valueDelta.abs(),
                    metricDegraded(metricCode, valueDelta),
                    thresholdProblem(variant),
                    variant == null ? null : variant.status()
            ));
        }
        deltas.sort(Comparator.comparing(
                (MetricDelta item) -> item.absoluteDelta() == null ? BigDecimal.ZERO : item.absoluteDelta()
        ).reversed());
        return deltas;
    }

    private Map<String, Object> metricRecommendation(MetricDelta delta, String tone) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("text", delta.degraded()
                ? "Проверить деградацию метрики \"" + delta.metricName() + "\": " + scoreText(delta.baselineValue()) + " -> " + scoreText(delta.variantValue()) + "."
                : "Учесть изменение метрики \"" + delta.metricName() + "\": " + scoreText(delta.baselineValue()) + " -> " + scoreText(delta.variantValue()) + ".");
        row.put("tone", delta.thresholdProblem() ? "warning" : tone);
        row.put("metricCode", delta.metricCode());
        row.put("baselineValue", delta.baselineValue());
        row.put("variantValue", delta.variantValue());
        row.put("delta", delta.delta());
        row.put("status", delta.variantStatus());
        return row;
    }

    private String scoreText(BigDecimal value) {
        return value == null ? "нет данных" : value.stripTrailingZeros().toPlainString();
    }

    private BigDecimal metricValue(ScoringSimulationResponse.MetricScoreDto score) {
        if (score == null) {
            return null;
        }
        return score.rawValue() == null ? score.normalizedScore() : score.rawValue();
    }

    private String metricResultLabel(BigDecimal value, ScoringSimulationResponse.MetricScoreDto score) {
        String valueText = value == null ? "нет данных" : value.stripTrailingZeros().toPlainString();
        String status = score == null ? null : firstNonBlank(score.status(), score.reason());
        return isBlank(status) ? valueText : valueText + " (" + status + ")";
    }

    private boolean metricDegraded(String metricCode, BigDecimal valueDelta) {
        if (valueDelta == null || valueDelta.compareTo(BigDecimal.ZERO) == 0) {
            return false;
        }
        return "LOWER_IS_BETTER".equalsIgnoreCase(directionForMetric(metricCode))
                ? valueDelta.compareTo(BigDecimal.ZERO) > 0
                : valueDelta.compareTo(BigDecimal.ZERO) < 0;
    }

    private boolean thresholdProblem(ScoringSimulationResponse.MetricScoreDto score) {
        if (score == null || isBlank(score.status())) {
            return false;
        }
        String status = score.status().trim();
        return "WARN".equalsIgnoreCase(status)
                || "WARNING".equalsIgnoreCase(status)
                || "FAIL".equalsIgnoreCase(status)
                || "FAILED".equalsIgnoreCase(status)
                || "BLOCKED".equalsIgnoreCase(status);
    }

    private String problemPriority(ScoringSimulationResponse.MetricScoreDto score, boolean degraded) {
        if (score != null && (score.hardGate() || "FAIL".equalsIgnoreCase(score.status()) || "BLOCKED".equalsIgnoreCase(score.status()))) {
            return "HIGH";
        }
        return degraded ? "MEDIUM" : "LOW";
    }

    private String metricName(
            String metricCode,
            ScoringSimulationResponse.MetricScoreDto baselineScore,
            ScoringSimulationResponse.MetricScoreDto variantScore
    ) {
        String baselineName = baselineScore == null ? null : baselineScore.metricName();
        String variantName = variantScore == null ? null : variantScore.metricName();
        return firstNonBlank(variantName, baselineName, metricCode, "метрика");
    }

    private BigDecimal scoreToConfidence(BigDecimal score) {
        if (score == null) {
            return null;
        }
        return score.max(BigDecimal.ZERO).min(HUNDRED).setScale(2, RoundingMode.HALF_UP);
    }

    private String supportStepStatus(SupportQualityRunStartResponse response) {
        return response != null && response.scorecardId() != null ? "COMPLETED" : "FAILED";
    }

    private int supportStepProgress(SupportQualityRunStartResponse response) {
        return response != null && response.scorecardId() != null ? 100 : 65;
    }

    private String supportQualityMissingScorecardMessage(
            SupportQualityRunStartResponse baselineResponse,
            SupportQualityRunStartResponse variantResponse
    ) {
        return "Support-quality запуск не сформировал обе scorecard: базовая версия="
                + statusWithScorecard(baselineResponse)
                + ", вариант="
                + statusWithScorecard(variantResponse);
    }

    private String statusWithScorecard(SupportQualityRunStartResponse response) {
        if (response == null) {
            return "нет данных";
        }
        return response.status() + "/scorecard=" + idString(response.scorecardId());
    }

    private String agentNameForVariant(AgentOpsAbExperiment experiment, AgentOpsAbExperimentVariant variant) {
        String baseName = firstNonBlank(
                experiment.getAgentName(),
                experiment.getScenarioName(),
                experiment.getName(),
                "Агент A/B-эксперимента"
        );
        String label = variant == null ? null : firstNonBlank(variant.getLabel(), variant.getRole());
        return isBlank(label) ? baseName : baseName + " / " + label;
    }

    private String directionForMetric(String metricCode) {
        String normalized = metricCode == null ? "" : metricCode.toLowerCase();
        if (normalized.contains("latency")
                || normalized.contains("cost")
                || normalized.contains("error")
                || normalized.contains("unsupported")
                || normalized.contains("violation")
                || normalized.contains("escalation")) {
            return "LOWER_IS_BETTER";
        }
        return "HIGHER_IS_BETTER";
    }

    private String unitForMetric(String metricCode) {
        String normalized = metricCode == null ? "" : metricCode.toLowerCase();
        if (normalized.contains("latency")) {
            return "мс";
        }
        if (normalized.contains("cost")) {
            return "$";
        }
        if (normalized.contains("rate") || normalized.contains("ratio") || normalized.contains("percent")) {
            return "%";
        }
        return null;
    }

    private BigDecimal delta(BigDecimal baseline, BigDecimal variant) {
        if (baseline == null || variant == null) {
            return null;
        }
        return variant.subtract(baseline);
    }

    private BigDecimal deltaPercent(BigDecimal baseline, BigDecimal variant) {
        if (baseline == null || variant == null || baseline.compareTo(BigDecimal.ZERO) == 0) {
            return null;
        }
        return variant.subtract(baseline)
                .multiply(BigDecimal.valueOf(100))
                .divide(baseline.abs(), 4, RoundingMode.HALF_UP);
    }

    private Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private String idString(UUID value) {
        return value == null ? null : value.toString();
    }

    private void addUnique(List<String> values, String value) {
        if (!isBlank(value) && !values.contains(value)) {
            values.add(value);
        }
    }

    private void validateCreateRequest(AgentOpsAbExperimentRequest request) {
        requireText(request.name(), "Название обязательно");
        requireText(request.baselinePromptContent(), "Промпт базовой версии обязателен");
        requireText(request.variantPromptContent(), "Промпт варианта обязателен");
    }

    private void requireText(String value, String message) {
        if (isBlank(value)) {
            throw new IllegalArgumentException(message);
        }
    }

    private int estimateTokens(String content) {
        return tokenizationService.countTokens(content);
    }

    private String slug(String value) {
        String normalized = blankToDefault(value, "ab-experiment").toLowerCase()
                .replaceAll("[^a-z0-9а-яё]+", "-")
                .replaceAll("(^-|-$)", "");
        return normalized.isBlank() ? "ab-experiment" : normalized;
    }

    private String blankToDefault(String value, String fallback) {
        return isBlank(value) ? fallback : value.trim();
    }

    private String blankToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (!isBlank(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private record SupportQualityPairScorecards(
            Optional<AgentOpsScorecard> baseline,
            Optional<AgentOpsScorecard> variant
    ) {
    }

    private record MetricDelta(
            String metricCode,
            String metricName,
            BigDecimal baselineValue,
            BigDecimal variantValue,
            BigDecimal delta,
            BigDecimal absoluteDelta,
            boolean degraded,
            boolean thresholdProblem,
            String variantStatus
    ) {
    }
}
