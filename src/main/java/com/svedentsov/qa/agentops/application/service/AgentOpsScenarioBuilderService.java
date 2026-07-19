package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.config.QuotaProperties;
import com.svedentsov.qa.agentops.application.config.AgentOpsScenarioBuilderProperties;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioBuilderDraftRequest;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderDraftResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderEstimateResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderLaunchResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderPipelineStepResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderPreviewResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderRunDiagnosticsResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderRuntimeIntegrityAuditResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderWorkspaceResponse;
import com.svedentsov.qa.agentops.domain.scenariobuilder.entity.AgentOpsScenarioDraft;
import com.svedentsov.qa.agentops.domain.scenariobuilder.model.ScenarioBuilderDraftStatus;
import com.svedentsov.qa.agentops.domain.scenariobuilder.model.ScenarioBuilderStepStatus;
import com.svedentsov.qa.agentops.domain.scenariobuilder.repository.AgentOpsScenarioDraftRepository;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsPackageScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import com.svedentsov.qa.shared.llm.OllamaManagementService;
import com.svedentsov.qa.shared.tokenization.TokenizationService;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsScenarioBuilderService {

    private final AgentRegistryService agentRegistryService;
    private final AgentOpsScenarioPackageRepository packageRepository;
    private final AgentOpsPackageScenarioRepository scenarioRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final AgentOpsScenarioDraftRepository draftRepository;
    private final AgentOpsEvaluationModelRepository evaluationModelRepository;
    private final AgentOpsEvaluationModelVersionRepository evaluationModelVersionRepository;
    private final OllamaManagementService ollamaManagementService;
    private final LlmRouterService.LlmProperties llmProperties;
    private final QuotaProperties quotaProperties;
    private final TokenizationService tokenizationService;
    private final AgentOpsScenarioEstimateService estimateService;
    private final AgentOpsScenarioPipelineService pipelineService;
    private final AgentOpsScenarioRunDiagnosticsService diagnosticsService;
    private final AgentOpsJsonService jsonService;
    private final SupportQualityService supportQualityService;
    private final RunInspectorRuntimePersistenceService runtimePersistenceService;
    private final AgentOpsActorResolver actorResolver;
    private final BackgroundAuthorizationService backgroundAuthorizationService;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsScenarioBuilderProperties builderProperties;

    public Mono<ScenarioBuilderWorkspaceResponse> getWorkspace() {
        Mono<List<ScenarioBuilderWorkspaceResponse.DatasetOptionDto>> datasetsMono = packageRepository
                .findByActiveTrueOrderBySortOrderAsc()
                .concatMap(this::datasetOptionWithCount)
                .collectList();
        Mono<List<ScenarioBuilderWorkspaceResponse.KnowledgeSourceOptionDto>> knowledgeSourcesMono = knowledgePageRepository
                .findAllByOrderByUpdatedAtDesc()
                .take(20)
                .map(page -> ScenarioBuilderWorkspaceResponse.KnowledgeSourceOptionDto.builder()
                        .id(page.getId())
                        .name(page.getTitle())
                        .status(page.getStatus())
                        .description(page.getChangeDescription())
                        .build())
                .collectList();
        Mono<List<ScenarioBuilderWorkspaceResponse.ModelOptionDto>> modelsMono = modelOptions();
        Mono<List<ScenarioBuilderWorkspaceResponse.PromptVersionOptionDto>> promptVersionsMono = promptVersions(null);
        Mono<List<ScenarioBuilderWorkspaceResponse.BaselineOptionDto>> baselineOptionsMono = baselineOptions(null);
        Mono<List<ScenarioBuilderWorkspaceResponse.CriterionTemplateDto>> criterionTemplatesMono = criterionTemplates();

        return Mono.zip(datasetsMono, knowledgeSourcesMono, modelsMono, promptVersionsMono, baselineOptionsMono, criterionTemplatesMono)
                .map(tuple -> ScenarioBuilderWorkspaceResponse.builder()
                        .agents(agentOptions())
                        .agentLevels(agentLevels())
                        .models(tuple.getT3())
                        .promptVersions(tuple.getT4())
                        .baselineOptions(tuple.getT5())
                        .datasets(tuple.getT1())
                        .knowledgeSources(tuple.getT2())
                        .checkTypes(checkTypes())
                        .qualityThresholdDefaults(thresholdDefaults())
                        .criterionTemplates(tuple.getT6())
                        .defaultPipelineSteps(pipelineService.defaultPipeline(null, false, ScenarioBuilderStepStatus.PENDING))
                        .runtimeContract(pipelineService.runtimeContract(false))
                        .limits(limits())
                        .build());
    }

    public Mono<ScenarioBuilderDraftResponse> createDraft(ScenarioBuilderDraftRequest request) {
        return Mono.defer(() -> {
            ScenarioBuilderDraftRequest safeRequest = request == null ? ScenarioBuilderDraftRequest.builder().build() : request;
            return actorResolver.resolve(safeRequest.createdBy())
                    .flatMap(actor -> createDraft(safeRequest, actor));
        });
    }

    public Mono<ScenarioBuilderDraftResponse> updateDraft(UUID draftId, ScenarioBuilderDraftRequest request) {
        if (draftId == null) {
            return Mono.error(new IllegalArgumentException("Не указан идентификатор черновика сценария."));
        }
        ScenarioBuilderDraftRequest safeRequest = request == null ? ScenarioBuilderDraftRequest.builder().build() : request;
        return actorResolver.resolve(safeRequest.createdBy())
                .flatMap(actor -> updateDraft(draftId, safeRequest, actor));
    }

    public Mono<ScenarioBuilderDraftResponse> getDraft(UUID draftId) {
        if (draftId == null) {
            return Mono.error(new IllegalArgumentException("Не указан идентификатор черновика сценария."));
        }
        return draftRepository.findById(draftId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Черновик сценария не найден: " + draftId)))
                .flatMap(draft -> toDraftResponse(draft, validate(toRequest(draft), false)));
    }

    public Mono<ScenarioBuilderPreviewResponse> preview(ScenarioBuilderDraftRequest request) {
        ScenarioBuilderDraftRequest safeRequest = request == null ? ScenarioBuilderDraftRequest.builder().build() : request;
        Mono<Optional<ScenarioBuilderWorkspaceResponse.DatasetOptionDto>> datasetMono = datasetFor(safeRequest)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<Optional<KnowledgePage>> knowledgeMono = knowledgeFor(safeRequest)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        return Mono.zip(datasetMono, knowledgeMono)
                .map(tuple -> buildPreview(safeRequest, tuple.getT1().orElse(null), tuple.getT2().orElse(null)));
    }

    public Mono<ScenarioBuilderEstimateResponse> estimate(ScenarioBuilderDraftRequest request) {
        ScenarioBuilderDraftRequest safeRequest = request == null ? ScenarioBuilderDraftRequest.builder().build() : request;
        Mono<Optional<ScenarioBuilderWorkspaceResponse.DatasetOptionDto>> datasetMono = datasetFor(safeRequest)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        return Mono.zip(datasetMono, modelPricingFor(safeRequest.modelId()), tokenEstimateFor(safeRequest))
                .map(tuple -> {
                    int fallbackSampleCount = tuple.getT1()
                            .map(ScenarioBuilderWorkspaceResponse.DatasetOptionDto::sampleCount)
                            .orElse(0);
                    return estimateService.estimate(safeRequest, fallbackSampleCount, tuple.getT2(), tuple.getT3());
                });
    }

    public Mono<ScenarioBuilderLaunchResponse> launch(ScenarioBuilderDraftRequest request) {
        ScenarioBuilderDraftRequest safeRequest = request == null ? ScenarioBuilderDraftRequest.builder().build() : request;
        ScenarioBuilderDraftResponse.ValidationDto validation = validate(safeRequest, true);
        if (!validation.valid()) {
            return Mono.error(new IllegalArgumentException(validation.errors().getFirst().message()));
        }

        return actorResolver.resolve(safeRequest.createdBy())
                .flatMap(actor -> backgroundAuthorizationService.captureLease(
                                IamPermissionCatalog.AGENTOPS_MODEL_EDIT,
                                AuthorizationResourceScope.instance("agentops-scenario-builder-launch"))
                        .flatMap(authorizationSnapshot -> resolveLaunchReadiness(safeRequest)
                                .flatMap(readiness -> {
                                    Mono<ScenarioBuilderDraftResponse> draftMono = safeRequest.draftId() == null
                                            ? createDraft(safeRequest, actor)
                                            : updateDraft(safeRequest.draftId(), safeRequest, actor);
                                    return draftMono.flatMap(draft -> backgroundAuthorizationService.authorizeSideEffect(
                                                    authorizationSnapshot,
                                                    () -> supportQualityService.startRun(toSupportQualityRequest(
                                                            safeRequest,
                                                            draft.draftId(),
                                                            readiness.packageCode(),
                                                            actor)))
                                            .flatMap(run -> {
                                                boolean compareWithBaseline = Boolean.TRUE.equals(safeRequest.compareWithBaseline());
                                                return recordBaselineComparisonEvent(run, safeRequest, compareWithBaseline)
                                                        .then(pipelineService.saveCompletedSteps(
                                                                run.runId(),
                                                                compareWithBaseline,
                                                                !"failed".equalsIgnoreCase(run.status()),
                                                                readiness.pipelineContext()
                                                        ))
                                                        .flatMap(steps -> diagnosticsService.diagnoseRun(run.runId())
                                                                .map(diagnostics -> ScenarioBuilderLaunchResponse.builder()
                                                                        .draftId(draft.draftId())
                                                                        .runId(run.runId())
                                                                        .status(run.status())
                                                                        .scorecardId(run.scorecardId())
                                                                        .runDetailPath(runInspectorPath(run.runId(), draft.draftId()))
                                                                        .inspectorUrl(runInspectorPath(run.runId(), draft.draftId()))
                                                                        .dashboardUrl("/agentops/support-quality")
                                                                        .steps(steps)
                                                                        .plannedSteps(pipelineService.defaultPipeline(
                                                                                run.runId(),
                                                                                compareWithBaseline,
                                                                                ScenarioBuilderStepStatus.PENDING,
                                                                                readiness.pipelineContext()
                                                                        ))
                                                                        .qualityGate(diagnostics.qualityGate())
                                                                        .diagnostics(diagnostics)
                                                                        .build()));
                                            }));
                                })));
    }

    public Mono<ScenarioBuilderSimulationResponse> simulate(ScenarioBuilderDraftRequest request) {
        ScenarioBuilderDraftRequest safeRequest = request == null ? ScenarioBuilderDraftRequest.builder().build() : request;
        ScenarioBuilderDraftResponse.ValidationDto validation = validate(safeRequest, true);
        return Mono.zip(preview(safeRequest), estimate(safeRequest), pipelineContext(safeRequest))
                .map(tuple -> {
                    List<String> blocking = validation.errors().stream()
                            .map(ScenarioBuilderDraftResponse.FieldErrorDto::message)
                            .toList();
                    List<String> warnings = new ArrayList<>(validation.warnings());
                    warnings.addAll(tuple.getT1().warnings());
                    return ScenarioBuilderSimulationResponse.builder()
                            .validation(validation)
                            .preview(tuple.getT1())
                            .estimate(tuple.getT2())
                            .plannedSteps(pipelineService.defaultPipeline(
                                    null,
                                    Boolean.TRUE.equals(safeRequest.compareWithBaseline()),
                                    ScenarioBuilderStepStatus.PENDING,
                                    tuple.getT3()
                            ))
                            .blockingReasons(blocking)
                            .warnings(warnings.stream().filter(Objects::nonNull).distinct().toList())
                            .launchReady(validation.valid())
                            .build();
                });
    }

    private String runInspectorPath(UUID runId, UUID draftId) {
        return "/agentops/run-inspector?runId=" + runId + "&draftId=" + draftId;
    }

    private Mono<ScenarioBuilderDraftResponse> createDraft(ScenarioBuilderDraftRequest safeRequest, String actor) {
        ScenarioBuilderDraftResponse.ValidationDto validation = validate(safeRequest, false);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        AgentOpsScenarioDraft draft = toNewEntity(
                safeRequest,
                validation.valid() ? ScenarioBuilderDraftStatus.READY.name() : ScenarioBuilderDraftStatus.DRAFT.name(),
                now,
                actor
        );
        return draftRepository.save(draft).flatMap(saved -> toDraftResponse(saved, validation));
    }

    private Mono<ScenarioBuilderDraftResponse> updateDraft(UUID draftId, ScenarioBuilderDraftRequest safeRequest, String actor) {
        ScenarioBuilderDraftResponse.ValidationDto validation = validate(safeRequest, false);
        return draftRepository.findById(draftId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Черновик сценария не найден: " + draftId)))
                .flatMap(existing -> {
                    updateEntity(
                            existing,
                            safeRequest,
                            validation.valid() ? ScenarioBuilderDraftStatus.READY.name() : ScenarioBuilderDraftStatus.DRAFT.name(),
                            actor
                    );
                    return draftRepository.save(existing);
                })
                .flatMap(saved -> toDraftResponse(saved, validation));
    }

    public Mono<List<ScenarioBuilderPipelineStepResponse>> getRunSteps(UUID runId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("Не указан идентификатор запуска."));
        }
        return pipelineService.getRunSteps(runId);
    }

    public Mono<ScenarioBuilderRunDiagnosticsResponse> getRunDiagnostics(UUID runId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("Не указан идентификатор запуска."));
        }
        return diagnosticsService.diagnoseRun(runId);
    }

    public Mono<ScenarioBuilderRuntimeIntegrityAuditResponse> auditRuntimeIntegrity(UUID projectId, int limit) {
        return diagnosticsService.auditRuntimeIntegrity(projectId, limit);
    }

    public Mono<ScenarioBuilderRunDiagnosticsResponse> rebuildRunSteps(UUID runId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("Не указан идентификатор запуска."));
        }
        return diagnosticsService.rebuildPipeline(runId);
    }

    public Flux<List<ScenarioBuilderPipelineStepResponse>> streamRunSteps(UUID runId) {
        if (runId == null) {
            return Flux.error(new IllegalArgumentException("Не указан идентификатор запуска."));
        }
        return Flux.interval(Duration.ZERO, Duration.ofSeconds(2))
                .flatMap(tick -> getRunSteps(runId))
                .takeUntil(this::terminalPipeline)
                .take(150);
    }

    private boolean terminalPipeline(List<ScenarioBuilderPipelineStepResponse> steps) {
        return steps != null
                && !steps.isEmpty()
                && steps.stream().noneMatch(step ->
                ScenarioBuilderStepStatus.RUNNING.name().equalsIgnoreCase(step.status())
                        || ScenarioBuilderStepStatus.PENDING.name().equalsIgnoreCase(step.status()));
    }

    private Mono<Void> recordBaselineComparisonEvent(
            com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse run,
            ScenarioBuilderDraftRequest request,
            boolean compareWithBaseline
    ) {
        if (!compareWithBaseline || run == null || run.runId() == null) {
            return Mono.empty();
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Mono<Optional<AgentOpsScorecard>> currentMono = currentScorecard(run)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<Optional<AgentOpsScorecard>> baselineMono = resolveBaselineScorecard(request.baselineId())
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        return Mono.zip(currentMono, baselineMono)
                .flatMap(tuple -> {
                    AgentOpsScorecard current = tuple.getT1().orElse(null);
                    AgentOpsScorecard baseline = tuple.getT2().orElse(null);
                    if (baseline == null) {
                        return persistBaselineEvent(
                                run.runId(),
                                now,
                                "skipped",
                                "Эталон не выбран",
                                baselinePayload(run, request, current, null, null, 0)
                        );
                    }
                    BigDecimal currentScore = normalizeScore(current == null ? null : current.getTotalScore());
                    BigDecimal baselineScore = normalizeScore(baseline.getTotalScore());
                    BigDecimal deltaPercent = scoreDeltaPercent(currentScore, baselineScore);
                    return metricDeltaCount(current, baseline)
                            .flatMap(deltaCount -> persistBaselineEvent(
                                    run.runId(),
                                    now,
                                    current == null ? "warning" : "success",
                                    "Эталон " + baseline.getId(),
                                    baselinePayload(run, request, current, baseline, deltaPercent, deltaCount)
                            ));
                })
                .onErrorResume(ignored -> Mono.empty());
    }

    private Mono<AgentOpsScorecard> currentScorecard(com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse run) {
        if (run.scorecardId() != null) {
            return scorecardRepository.findById(run.scorecardId())
                    .switchIfEmpty(scorecardRepository.findLatestByRunId(run.runId()));
        }
        return scorecardRepository.findLatestByRunId(run.runId());
    }

    private Mono<AgentOpsScorecard> resolveBaselineScorecard(UUID baselineId) {
        if (baselineId == null) {
            return Mono.empty();
        }
        return scorecardRepository.findById(baselineId)
                .switchIfEmpty(scorecardRepository.findLatestByRunId(baselineId));
    }

    private Mono<Integer> metricDeltaCount(AgentOpsScorecard current, AgentOpsScorecard baseline) {
        if (current == null || current.getId() == null || baseline == null || baseline.getId() == null) {
            return Mono.just(0);
        }
        Mono<List<AgentOpsMetricResult>> currentMetrics = metricResultRepository.findByScorecardId(current.getId()).collectList();
        Mono<List<AgentOpsMetricResult>> baselineMetrics = metricResultRepository.findByScorecardId(baseline.getId()).collectList();
        return Mono.zip(currentMetrics, baselineMetrics)
                .map(tuple -> {
                    Set<String> baselineCodes = tuple.getT2().stream()
                            .map(AgentOpsMetricResult::getMetricCode)
                            .filter(value -> !isBlank(value))
                            .map(value -> value.trim().toLowerCase(java.util.Locale.ROOT))
                            .collect(java.util.stream.Collectors.toSet());
                    return (int) tuple.getT1().stream()
                            .map(AgentOpsMetricResult::getMetricCode)
                            .filter(value -> !isBlank(value))
                            .map(value -> value.trim().toLowerCase(java.util.Locale.ROOT))
                            .filter(baselineCodes::contains)
                            .count();
                });
    }

    private Mono<Void> persistBaselineEvent(
            UUID runId,
            OffsetDateTime now,
            String status,
            String name,
            Map<String, Object> payload
    ) {
        return runtimePersistenceService.recordTraceEvent(RunInspectorRuntimePersistenceService.TraceEventCommand.builder()
                        .runId(runId)
                        .eventType("baseline_comparison")
                        .name(name)
                        .status(status)
                        .startedAt(now)
                        .completedAt(now)
                        .offsetMs(null)
                        .durationMs(0L)
                        .payload(payload)
                        .build())
                .then();
    }

    private Map<String, Object> baselinePayload(
            com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse run,
            ScenarioBuilderDraftRequest request,
            AgentOpsScorecard current,
            AgentOpsScorecard baseline,
            BigDecimal deltaPercent,
            int metricDeltaCount
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source", "scenario_builder_launch");
        payload.put("compareWithBaseline", true);
        payload.put("selectedBaselineId", request.baselineId());
        payload.put("currentRunId", run.runId());
        payload.put("currentScorecardId", current == null ? run.scorecardId() : current.getId());
        payload.put("baselineScorecardId", baseline == null ? null : baseline.getId());
        payload.put("baselineRunId", baseline == null ? null : baseline.getRunId());
        payload.put("currentScore", normalizeScore(current == null ? null : current.getTotalScore()));
        payload.put("baselineScore", normalizeScore(baseline == null ? null : baseline.getTotalScore()));
        payload.put("deltaPercent", deltaPercent);
        payload.put("metricDeltaCount", metricDeltaCount);
        payload.put("runStatus", run.status());
        if (baseline == null) {
            payload.put("missingReason", "Сравнение с эталоном включено, но эталон не выбран или не найден.");
        }
        payload.values().removeIf(Objects::isNull);
        return payload;
    }

    private BigDecimal scoreDeltaPercent(BigDecimal current, BigDecimal baseline) {
        if (current == null || baseline == null || baseline.compareTo(BigDecimal.ZERO) == 0) {
            return null;
        }
        return current.subtract(baseline)
                .divide(baseline.abs(), 6, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100))
                .setScale(2, RoundingMode.HALF_UP)
                .stripTrailingZeros();
    }

    private AgentOpsScenarioDraft toNewEntity(ScenarioBuilderDraftRequest request, String status, OffsetDateTime now, String actor) {
        return AgentOpsScenarioDraft.builder()
                .projectId(request.projectId())
                .packageCode(blankToNull(request.packageCode()))
                .name(trimOrEmpty(request.name()))
                .goal(trimOrEmpty(request.goal()))
                .agentId(trimOrEmpty(request.agentId()))
                .agentLevel(blankToNull(request.agentLevel()))
                .promptVersionId(blankToNull(request.promptVersionId()))
                .modelId(trimOrEmpty(request.modelId()))
                .datasetId(request.datasetId())
                .knowledgeSourceId(request.knowledgeSourceId())
                .checkType(trimOrEmpty(request.checkType()))
                .qualityThreshold(defaultThreshold(request.checkType(), request.qualityThreshold()))
                .expectedJsonSchemaArtifactId(request.expectedJsonSchemaArtifactId())
                .expectedJsonSchemaName(blankToNull(request.expectedJsonSchemaName()))
                .successCriteria(blankToNull(request.successCriteria()))
                .requireHumanApproval(Boolean.TRUE.equals(request.requireHumanApproval()))
                .saveArtifacts(!Boolean.FALSE.equals(request.saveArtifacts()))
                .compareWithBaseline(Boolean.TRUE.equals(request.compareWithBaseline()))
                .baselineId(request.baselineId())
                .testDataConfig(toJson(request.testDataConfig()))
                .edgeCasesConfig(toJson(request.edgeCasesConfig()))
                .negativeScenariosConfig(toJson(request.negativeScenariosConfig()))
                .loadRunConfig(toJson(request.loadRunConfig()))
                .traceCheckConfig(toJson(request.traceCheckConfig()))
                .pipelineConfig(toJson(normalizedPipelineConfig(request)))
                .status(status)
                .createdBy(actor)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private void updateEntity(AgentOpsScenarioDraft draft, ScenarioBuilderDraftRequest request, String status, String actor) {
        draft.setProjectId(request.projectId());
        draft.setPackageCode(blankToNull(request.packageCode()));
        draft.setName(trimOrEmpty(request.name()));
        draft.setGoal(trimOrEmpty(request.goal()));
        draft.setAgentId(trimOrEmpty(request.agentId()));
        draft.setAgentLevel(blankToNull(request.agentLevel()));
        draft.setPromptVersionId(blankToNull(request.promptVersionId()));
        draft.setModelId(trimOrEmpty(request.modelId()));
        draft.setDatasetId(request.datasetId());
        draft.setKnowledgeSourceId(request.knowledgeSourceId());
        draft.setCheckType(trimOrEmpty(request.checkType()));
        draft.setQualityThreshold(defaultThreshold(request.checkType(), request.qualityThreshold()));
        draft.setExpectedJsonSchemaArtifactId(request.expectedJsonSchemaArtifactId());
        draft.setExpectedJsonSchemaName(blankToNull(request.expectedJsonSchemaName()));
        draft.setSuccessCriteria(blankToNull(request.successCriteria()));
        draft.setRequireHumanApproval(Boolean.TRUE.equals(request.requireHumanApproval()));
        draft.setSaveArtifacts(!Boolean.FALSE.equals(request.saveArtifacts()));
        draft.setCompareWithBaseline(Boolean.TRUE.equals(request.compareWithBaseline()));
        draft.setBaselineId(request.baselineId());
        draft.setTestDataConfig(toJson(request.testDataConfig()));
        draft.setEdgeCasesConfig(toJson(request.edgeCasesConfig()));
        draft.setNegativeScenariosConfig(toJson(request.negativeScenariosConfig()));
        draft.setLoadRunConfig(toJson(request.loadRunConfig()));
        draft.setTraceCheckConfig(toJson(request.traceCheckConfig()));
        draft.setPipelineConfig(toJson(normalizedPipelineConfig(request)));
        draft.setStatus(status);
        draft.setCreatedBy(firstNonBlank(draft.getCreatedBy(), actor));
        draft.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
    }

    private Mono<ScenarioBuilderDraftResponse> toDraftResponse(
            AgentOpsScenarioDraft draft,
            ScenarioBuilderDraftResponse.ValidationDto validation
    ) {
        ScenarioBuilderDraftRequest request = toRequest(draft);
        Map<String, Object> pipelineConfig = jsonService.toMap(draft.getPipelineConfig());
        List<ScenarioBuilderDraftResponse.ScenarioBuilderCriterionDto> criteria = responseCriteriaFromConfig(pipelineConfig);
        return Mono.zip(preview(request), estimate(request), pipelineContext(request))
                .map(tuple -> ScenarioBuilderDraftResponse.builder()
                        .draftId(draft.getId())
                        .projectId(draft.getProjectId())
                        .packageCode(draft.getPackageCode())
                        .name(draft.getName())
                        .goal(draft.getGoal())
                        .agentId(draft.getAgentId())
                        .agentLevel(draft.getAgentLevel())
                        .promptVersionId(draft.getPromptVersionId())
                        .modelId(draft.getModelId())
                        .datasetId(draft.getDatasetId())
                        .knowledgeSourceId(draft.getKnowledgeSourceId())
                        .checkType(draft.getCheckType())
                        .qualityThreshold(draft.getQualityThreshold())
                        .expectedJsonSchemaArtifactId(draft.getExpectedJsonSchemaArtifactId())
                        .expectedJsonSchemaName(draft.getExpectedJsonSchemaName())
                        .successCriteria(draft.getSuccessCriteria())
                        .criteria(criteria)
                        .requireHumanApproval(draft.isRequireHumanApproval())
                        .saveArtifacts(draft.isSaveArtifacts())
                        .compareWithBaseline(draft.isCompareWithBaseline())
                        .baselineId(draft.getBaselineId())
                        .testDataConfig(jsonService.toMap(draft.getTestDataConfig()))
                        .edgeCasesConfig(jsonService.toMap(draft.getEdgeCasesConfig()))
                        .negativeScenariosConfig(jsonService.toMap(draft.getNegativeScenariosConfig()))
                        .loadRunConfig(jsonService.toMap(draft.getLoadRunConfig()))
                        .traceCheckConfig(jsonService.toMap(draft.getTraceCheckConfig()))
                        .pipelineConfig(pipelineConfig)
                        .status(draft.getStatus())
                        .createdBy(draft.getCreatedBy())
                        .createdAt(draft.getCreatedAt())
                        .updatedAt(draft.getUpdatedAt())
                        .validation(validation)
                        .preview(tuple.getT1())
                        .estimate(tuple.getT2())
                        .pipeline(pipelineService.defaultPipeline(null, draft.isCompareWithBaseline(), ScenarioBuilderStepStatus.PENDING, tuple.getT3()))
                        .build());
    }

    private ScenarioBuilderDraftRequest toRequest(AgentOpsScenarioDraft draft) {
        Map<String, Object> pipelineConfig = jsonService.toMap(draft.getPipelineConfig());
        return ScenarioBuilderDraftRequest.builder()
                .draftId(draft.getId())
                .projectId(draft.getProjectId())
                .packageCode(draft.getPackageCode())
                .name(draft.getName())
                .goal(draft.getGoal())
                .agentId(draft.getAgentId())
                .agentLevel(draft.getAgentLevel())
                .promptVersionId(draft.getPromptVersionId())
                .modelId(draft.getModelId())
                .datasetId(draft.getDatasetId())
                .knowledgeSourceId(draft.getKnowledgeSourceId())
                .checkType(draft.getCheckType())
                .qualityThreshold(draft.getQualityThreshold())
                .expectedJsonSchemaArtifactId(draft.getExpectedJsonSchemaArtifactId())
                .expectedJsonSchemaName(draft.getExpectedJsonSchemaName())
                .successCriteria(draft.getSuccessCriteria())
                .criteria(requestCriteriaFromConfig(pipelineConfig))
                .requireHumanApproval(draft.isRequireHumanApproval())
                .saveArtifacts(draft.isSaveArtifacts())
                .compareWithBaseline(draft.isCompareWithBaseline())
                .baselineId(draft.getBaselineId())
                .testDataConfig(jsonService.toMap(draft.getTestDataConfig()))
                .edgeCasesConfig(jsonService.toMap(draft.getEdgeCasesConfig()))
                .negativeScenariosConfig(jsonService.toMap(draft.getNegativeScenariosConfig()))
                .loadRunConfig(jsonService.toMap(draft.getLoadRunConfig()))
                .traceCheckConfig(jsonService.toMap(draft.getTraceCheckConfig()))
                .pipelineConfig(pipelineConfig)
                .createdBy(draft.getCreatedBy())
                .build();
    }

    private ScenarioBuilderPreviewResponse buildPreview(
            ScenarioBuilderDraftRequest request,
            ScenarioBuilderWorkspaceResponse.DatasetOptionDto dataset,
            KnowledgePage knowledgePage
    ) {
        int sampleCount = number(request.testDataConfig(), "exampleCount", dataset == null ? 0 : dataset.sampleCount());
        int parallelism = Math.max(1, number(request.loadRunConfig(), "parallelism", 1));
        List<String> warnings = new ArrayList<>();
        if (request.datasetId() == null && isBlank(request.packageCode())) {
            warnings.add("Датасет не выбран: запуск невозможен без активного пакета support-quality.");
        }
        if (Boolean.TRUE.equals(request.compareWithBaseline()) && request.baselineId() == null) {
            warnings.add("Сравнение с эталоном включено, но эталон не выбран.");
        }
        if (request.qualityThreshold() != null && request.qualityThreshold().compareTo(BigDecimal.valueOf(95)) >= 0) {
            warnings.add("Высокий порог качества может увеличить число ручных проверок.");
        }
        return ScenarioBuilderPreviewResponse.builder()
                .agentName(firstNonBlank(request.agentId(), "Не выбран"))
                .agentLevel(blankToNull(request.agentLevel()))
                .modelName(firstNonBlank(request.modelId(), "Не выбрана"))
                .datasetId(dataset == null ? request.datasetId() : dataset.id())
                .datasetName(dataset == null ? "Не выбран" : dataset.name())
                .datasetSampleCount(sampleCount)
                .knowledgeSourceName(knowledgePage == null ? "Не выбран" : knowledgePage.getTitle())
                .checkType(trimOrEmpty(request.checkType()))
                .checkTypeLabel(checkTypeLabel(request.checkType()))
                .qualityThresholdLabel(defaultThreshold(request.checkType(), request.qualityThreshold()).stripTrailingZeros().toPlainString() + "%")
                .expectedJsonSchemaName(firstNonBlank(request.expectedJsonSchemaName(), "Не выбрана"))
                .baselineLabel(Boolean.TRUE.equals(request.compareWithBaseline()) ? "Включено" : "Выключено")
                .effectiveParallelism(parallelism)
                .artifactRetentionPolicy(Boolean.FALSE.equals(request.saveArtifacts()) ? "Артефакты не сохраняются" : "Ответы, трассировки и логи запуска")
                .warnings(warnings)
                .build();
    }

    private SupportQualityRunRequest toSupportQualityRequest(
            ScenarioBuilderDraftRequest request,
            UUID draftId,
            String packageCode,
            String actor
    ) {
        return SupportQualityRunRequest.builder()
                .projectId(request.projectId())
                .packageCode(blankToNull(packageCode))
                .modelVersionId(parseUuid(request.promptVersionId()))
                .environment(textFromMap(request.pipelineConfig(), "environment"))
                .agentName(trimOrEmpty(request.agentId()))
                .agentLevel(blankToNull(request.agentLevel()))
                .language(textFromMap(request.pipelineConfig(), "language"))
                .modelName(trimOrEmpty(request.modelId()))
                .temperature(decimalFromMap(request.pipelineConfig(), "temperature"))
                .maxTokens(number(request.pipelineConfig(), "maxTokens", number(request.loadRunConfig(), "maxTokens", 0)) > 0
                        ? number(request.pipelineConfig(), "maxTokens", number(request.loadRunConfig(), "maxTokens", 0))
                        : null)
                .timeoutSeconds(number(request.loadRunConfig(), "timeoutSeconds", number(request.pipelineConfig(), "timeoutSeconds", 0)) > 0
                        ? number(request.loadRunConfig(), "timeoutSeconds", number(request.pipelineConfig(), "timeoutSeconds", 0))
                        : null)
                .parallelism(number(request.loadRunConfig(), "parallelism", 0) > 0
                        ? number(request.loadRunConfig(), "parallelism", 0)
                        : null)
                .retryCount(number(request.loadRunConfig(), "retryCount", number(request.pipelineConfig(), "retryCount", 0)))
                .stopOnCriticalFailure(booleanFromMap(request.loadRunConfig(), "stopOnCriticalFailure"))
                .runMode(firstNonBlank(textFromMap(request.loadRunConfig(), "runMode"), textFromMap(request.pipelineConfig(), "runMode")))
                .expectedJsonSchemaArtifactId(request.expectedJsonSchemaArtifactId())
                .expectedJsonSchemaName(blankToNull(request.expectedJsonSchemaName()))
                .expectedJsonSchema(firstNonEmptyMap(
                        mapFromMap(request.pipelineConfig(), "expectedJsonSchema"),
                        mapFromMap(request.pipelineConfig(), "jsonSchema"),
                        mapFromMap(request.pipelineConfig(), "schema")
                ))
                .scenarioBuilderDraftId(draftId)
                .createdBy(actor)
                .build();
    }

    private Mono<LaunchReadiness> resolveLaunchReadiness(ScenarioBuilderDraftRequest request) {
        return activePackageFor(request)
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "Выбранный датасет support-quality не найден или отключен."
                )))
                .flatMap(scenarioPackage -> scenarioRepository
                        .findByPackageIdAndActiveTrueOrderBySortOrderAsc(scenarioPackage.getId())
                        .collectList()
                        .filter(scenarios -> !scenarios.isEmpty())
                        .switchIfEmpty(Mono.error(new IllegalArgumentException(
                                "В выбранном датасете нет активных сценариев для запуска."
                        )))
                        .flatMap(scenarios -> Mono.zip(
                                        ensureModelAvailable(request.modelId()).thenReturn(true),
                                        ensurePromptVersionExists(request.promptVersionId()).thenReturn(true),
                                        ensureKnowledgeSourceExists(request.knowledgeSourceId()).thenReturn(true),
                                        pipelineContext(request)
                                )
                                .map(tuple -> new LaunchReadiness(scenarioPackage.getCode(), tuple.getT4()))));
    }

    private Mono<AgentOpsScenarioPackage> activePackageFor(ScenarioBuilderDraftRequest request) {
        if (request.datasetId() != null) {
            return packageRepository.findById(request.datasetId())
                    .filter(AgentOpsScenarioPackage::isActive);
        }
        if (!isBlank(request.packageCode())) {
            return packageRepository.findByCode(request.packageCode())
                    .filter(AgentOpsScenarioPackage::isActive);
        }
        return Mono.empty();
    }

    private Mono<Void> ensureModelAvailable(String modelId) {
        if (isBlank(modelId)) {
            return Mono.error(new IllegalArgumentException("Выберите модель для запуска."));
        }
        String normalizedModel = modelId.trim();
        return modelOptions()
                .flatMap(models -> models.stream()
                        .filter(model -> model.id().equalsIgnoreCase(normalizedModel))
                        .findFirst()
                        .map(model -> Boolean.TRUE.equals(model.available())
                                ? Mono.<Void>empty()
                                : Mono.<Void>error(new IllegalArgumentException(
                                        "Выбранная модель недоступна в текущем runtime: " + normalizedModel
                                )))
                        .orElseGet(() -> Mono.error(new IllegalArgumentException(
                                "Выбранная модель не найдена в рабочей области: " + normalizedModel
                        ))));
    }

    private Mono<Void> ensurePromptVersionExists(String promptVersionId) {
        if (isBlank(promptVersionId)) {
            return Mono.empty();
        }
        UUID versionId = parseUuid(promptVersionId);
        if (versionId == null) {
            return Mono.error(new IllegalArgumentException("Версия профиля оценки должна быть UUID."));
        }
        return evaluationModelVersionRepository.findById(versionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "Выбранная версия профиля оценки не найдена: " + promptVersionId.trim()
                )))
                .then();
    }

    private Mono<Void> ensureKnowledgeSourceExists(UUID knowledgeSourceId) {
        if (knowledgeSourceId == null) {
            return Mono.empty();
        }
        return knowledgePageRepository.findById(knowledgeSourceId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "Выбранный источник знаний не найден: " + knowledgeSourceId
                )))
                .then();
    }

    private ScenarioBuilderDraftResponse.ValidationDto validate(ScenarioBuilderDraftRequest request, boolean launchMode) {
        List<ScenarioBuilderDraftResponse.FieldErrorDto> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        requireLength(errors, "name", request.name(), 3, 255, "Название сценария должно быть от 3 до 255 символов.");
        requireLength(errors, "goal", request.goal(), 20, 1_000, "Цель проверки должна быть от 20 до 1000 символов.");
        requireText(errors, "agentId", request.agentId(), "Выберите агента.");
        requireText(errors, "modelId", request.modelId(), "Выберите модель.");
        requireText(errors, "checkType", request.checkType(), "Выберите тип проверки.");
        if (!isBlank(request.agentId()) && agentRegistryService.getAgent(request.agentId()).isEmpty()) {
            errors.add(fieldError("agentId", "Выбранный агент не зарегистрирован в runtime."));
        }
        if (!isBlank(request.checkType()) && checkTypes().stream().noneMatch(type -> type.value().equalsIgnoreCase(request.checkType().trim()))) {
            errors.add(fieldError("checkType", "Выбранный тип проверки не поддерживается."));
        }
        validateCriteria(request, errors, warnings);
        BigDecimal threshold = defaultThreshold(request.checkType(), request.qualityThreshold());
        if (threshold.compareTo(BigDecimal.ZERO) < 0 || threshold.compareTo(BigDecimal.valueOf(100)) > 0) {
            errors.add(fieldError("qualityThreshold", "Порог качества должен быть от 0 до 100."));
        }
        if (Boolean.TRUE.equals(request.compareWithBaseline()) && request.baselineId() == null) {
            if (launchMode) {
                errors.add(fieldError("baselineId", "Выберите эталонный запуск или отключите сравнение с эталоном."));
            } else {
                warnings.add("Сравнение с эталоном включено, но эталон не выбран.");
            }
        }
        if (launchMode) {
            if (request.datasetId() == null && isBlank(request.packageCode())) {
                errors.add(fieldError("datasetId", "Выберите датасет support-quality для запуска."));
            }
            requireLength(errors, "successCriteria", request.successCriteria(), 20, 2_000,
                    "Критерии успеха обязательны для запуска и должны быть от 20 до 2000 символов.");
        }
        return ScenarioBuilderDraftResponse.ValidationDto.builder()
                .valid(errors.isEmpty())
                .errors(errors)
                .warnings(warnings)
                .build();
    }

    private record LaunchReadiness(
            String packageCode,
            AgentOpsScenarioPipelineService.PipelineStepContext pipelineContext
    ) {
    }

    private void requireText(List<ScenarioBuilderDraftResponse.FieldErrorDto> errors, String field, String value, String message) {
        if (isBlank(value)) {
            errors.add(fieldError(field, message));
        }
    }

    private void requireLength(
            List<ScenarioBuilderDraftResponse.FieldErrorDto> errors,
            String field,
            String value,
            int min,
            int max,
            String message
    ) {
        if (value == null || value.trim().length() < min || value.trim().length() > max) {
            errors.add(fieldError(field, message));
        }
    }

    private ScenarioBuilderDraftResponse.FieldErrorDto fieldError(String field, String message) {
        return ScenarioBuilderDraftResponse.FieldErrorDto.builder()
                .field(field)
                .message(message)
                .build();
    }

    private Mono<ScenarioBuilderWorkspaceResponse.DatasetOptionDto> datasetFor(ScenarioBuilderDraftRequest request) {
        if (request.datasetId() != null) {
            return packageRepository.findById(request.datasetId()).flatMap(this::datasetOptionWithCount);
        }
        if (!isBlank(request.packageCode())) {
            return packageRepository.findByCode(request.packageCode()).flatMap(this::datasetOptionWithCount);
        }
        return Mono.empty();
    }

    private Mono<ScenarioBuilderWorkspaceResponse.DatasetOptionDto> datasetOptionWithCount(AgentOpsScenarioPackage scenarioPackage) {
        return scenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(scenarioPackage.getId())
                .count()
                .map(activeScenarioCount -> datasetOption(scenarioPackage, activeScenarioCount));
    }

    private ScenarioBuilderWorkspaceResponse.DatasetOptionDto datasetOption(
            AgentOpsScenarioPackage scenarioPackage,
            long activeScenarioCount
    ) {
        int sampleCount = activeScenarioCount > 0
                ? Math.toIntExact(activeScenarioCount)
                : Math.max(0, scenarioPackage.getScenarioCountCache());
        return ScenarioBuilderWorkspaceResponse.DatasetOptionDto.builder()
                .id(scenarioPackage.getId())
                .packageCode(scenarioPackage.getCode())
                .name(scenarioPackage.getName())
                .description(scenarioPackage.getDescription())
                .sampleCount(sampleCount)
                .build();
    }

    private List<ScenarioBuilderWorkspaceResponse.AgentOptionDto> agentOptions() {
        List<ScenarioBuilderWorkspaceResponse.AgentOptionDto> agents = agentRegistryService.getAllAgents().stream()
                .sorted(Comparator.comparing(AgentDefinition::name))
                .map(definition -> ScenarioBuilderWorkspaceResponse.AgentOptionDto.builder()
                        .id(definition.name())
                        .name(definition.name())
                        .description(definition.description())
                        .level(definition.level() == null ? "L2" : definition.level().name())
                        .category(definition.category() == null ? null : definition.category().name())
                        .tags(definition.tags() == null ? List.of() : definition.tags())
                        .build())
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        return agents;
    }

    private List<ScenarioBuilderWorkspaceResponse.OptionDto> agentLevels() {
        List<ScenarioBuilderWorkspaceResponse.OptionDto> configured = optionDtos(builderProperties.getAgentLevels());
        if (!configured.isEmpty()) {
            return configured;
        }
        LinkedHashSet<String> levels = agentRegistryService.getAllAgents().stream()
                .map(AgentDefinition::level)
                .filter(Objects::nonNull)
                .map(AgentLevel::name)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        if (levels.isEmpty()) {
            for (AgentLevel level : AgentLevel.values()) {
                levels.add(level.name());
            }
        }
        return levels.stream()
                .map(level -> option(level, level, null))
                .toList();
    }

    private Mono<List<ScenarioBuilderWorkspaceResponse.ModelOptionDto>> modelOptions() {
        return ollamaManagementService.listModels()
                .map(models -> models == null ? List.<OllamaManagementService.ModelInfo>of() : models)
                .map(models -> models.stream()
                        .map(model -> model(
                                firstNonBlank(model.model(), model.name()),
                                firstNonBlank(model.name(), model.model()),
                                model.details() == null ? "Ollama" : firstNonBlank(model.details().family(), "Ollama"),
                                true,
                                inputRatePerMillion(),
                                outputRatePerMillion()
                        ))
                        .filter(model -> !isBlank(model.id()))
                        .toList())
                .flatMap(models -> models.isEmpty() ? configuredModelOptions(false) : Mono.just(models))
                .onErrorResume(error -> configuredModelOptions(false));
    }

    private ScenarioBuilderWorkspaceResponse.ModelOptionDto model(
            String id,
            String name,
            String provider,
            boolean available,
            BigDecimal inputRate,
            BigDecimal outputRate
    ) {
        return ScenarioBuilderWorkspaceResponse.ModelOptionDto.builder()
                .id(id)
                .name(name)
                .provider(provider)
                .available(available)
                .inputUsdPerMillionTokens(inputRate)
                .outputUsdPerMillionTokens(outputRate)
                .build();
    }

    private Mono<List<ScenarioBuilderWorkspaceResponse.ModelOptionDto>> configuredModelOptions(boolean available) {
        Set<String> configuredModels = new LinkedHashSet<>();
        if (llmProperties.getModels() != null) {
            configuredModels.addAll(llmProperties.getModels().values());
        }
        if (!isBlank(llmProperties.getFallbackModel())) {
            configuredModels.add(llmProperties.getFallbackModel());
        }
        return Mono.just(configuredModels.stream()
                .filter(value -> !isBlank(value))
                .map(modelName -> model(
                        modelName,
                        modelName,
                        "Ollama",
                        available,
                        inputRatePerMillion(),
                        outputRatePerMillion()
                ))
                .toList());
    }

    private Mono<List<ScenarioBuilderWorkspaceResponse.PromptVersionOptionDto>> promptVersions(UUID projectId) {
        return evaluationModelRepository.findAvailableForProject(projectId)
                .collectList()
                .flatMap(models -> {
                    if (models.isEmpty()) {
                        return Mono.just(List.of());
                    }
                    return Flux.fromIterable(models)
                            .concatMap(model -> evaluationModelVersionRepository
                                    .findByModelIdOrderByCreatedAtDesc(model.getId())
                                    .take(3)
                                    .map(version -> promptVersionOption(model, version)))
                            .collectList();
                });
    }

    private ScenarioBuilderWorkspaceResponse.PromptVersionOptionDto promptVersionOption(
            AgentOpsEvaluationModel model,
            AgentOpsEvaluationModelVersion version
    ) {
        boolean active = version.getId() != null && version.getId().equals(model.getPublishedVersionId());
        String status = statusLabel(version.getStatus(), active);
        String label = firstNonBlank(model.getName(), "Профиль оценки")
                + " · "
                + firstNonBlank(version.getVersion(), version.getId() == null ? "" : version.getId().toString())
                + (active ? " (активная)" : "");
        return ScenarioBuilderWorkspaceResponse.PromptVersionOptionDto.builder()
                .id(version.getId() == null ? "" : version.getId().toString())
                .label(label)
                .active(active)
                .status(status)
                .build();
    }

    private Mono<List<ScenarioBuilderWorkspaceResponse.BaselineOptionDto>> baselineOptions(UUID projectId) {
        return scorecardRepository.findRecentWithRunId(projectId, 20)
                .map(this::baselineOption)
                .collectList();
    }

    private ScenarioBuilderWorkspaceResponse.BaselineOptionDto baselineOption(AgentOpsScorecard scorecard) {
        String scoreLabel = scorecard.getTotalScore() == null
                ? "без балла"
                : normalizeScore(scorecard.getTotalScore()).stripTrailingZeros().toPlainString();
        String label = firstNonBlank(scorecard.getAgentName(), "Запуск")
                + " · "
                + scoreLabel
                + (scorecard.getCalculatedAt() == null ? "" : " · " + scorecard.getCalculatedAt().toLocalDate());
        return ScenarioBuilderWorkspaceResponse.BaselineOptionDto.builder()
                .id(scorecard.getId())
                .runId(scorecard.getRunId())
                .label(label)
                .score(normalizeScore(scorecard.getTotalScore()))
                .verdict(scorecard.getVerdict())
                .agentName(scorecard.getAgentName())
                .modelVersionId(scorecard.getModelVersionId() == null ? null : scorecard.getModelVersionId().toString())
                .projectId(scorecard.getProjectId())
                .calculatedAt(scorecard.getCalculatedAt())
                .build();
    }

    private List<ScenarioBuilderWorkspaceResponse.OptionDto> checkTypes() {
        return optionDtos(builderProperties.getCheckTypes());
    }

    private List<ScenarioBuilderWorkspaceResponse.OptionDto> optionDtos(List<AgentOpsScenarioBuilderProperties.Option> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(Objects::nonNull)
                .filter(AgentOpsScenarioBuilderProperties.Option::isEnabled)
                .filter(value -> !isBlank(value.getValue()))
                .map(value -> option(
                        value.getValue().trim(),
                        firstNonBlank(value.getLabel(), value.getValue().trim()),
                        blankToNull(value.getDescription())
                ))
                .toList();
    }

    private ScenarioBuilderWorkspaceResponse.OptionDto option(String value, String label, String description) {
        return ScenarioBuilderWorkspaceResponse.OptionDto.builder()
                .value(value)
                .label(label)
                .description(description)
                .build();
    }

    private ScenarioBuilderWorkspaceResponse.QualityThresholdDefaultsDto thresholdDefaults() {
        AgentOpsScenarioBuilderProperties.QualityThresholdDefaults defaults = builderProperties.getQualityThresholdDefaults();
        return ScenarioBuilderWorkspaceResponse.QualityThresholdDefaultsDto.builder()
                .functional(defaults.getFunctional())
                .regression(defaults.getRegression())
                .security(defaults.getSecurity())
                .performance(defaults.getPerformance())
                .rag(defaults.getRag())
                .contract(defaults.getContract())
                .build();
    }

    private Mono<List<ScenarioBuilderWorkspaceResponse.CriterionTemplateDto>> criterionTemplates() {
        List<AgentOpsScenarioBuilderProperties.CriterionTemplate> templates = Optional
                .ofNullable(builderProperties.getCriterionTemplates())
                .orElse(List.of())
                .stream()
                .filter(Objects::nonNull)
                .filter(AgentOpsScenarioBuilderProperties.CriterionTemplate::isEnabled)
                .filter(template -> !isBlank(template.getCheckType()))
                .filter(template -> !isBlank(template.getCode()) || !isBlank(template.getMetricCode()))
                .toList();
        if (templates.isEmpty()) {
            return Mono.just(List.of());
        }
        Set<String> metricCodes = templates.stream()
                .map(AgentOpsScenarioBuilderProperties.CriterionTemplate::getMetricCode)
                .filter(value -> !isBlank(value))
                .map(this::normalizeKey)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        if (metricCodes.isEmpty()) {
            return Mono.just(templates.stream()
                    .map(template -> criterionTemplate(template, Map.of()))
                    .toList());
        }
        return metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()
                .filter(metric -> metricCodes.contains(normalizeKey(metric.getCode())))
                .collectMap(metric -> normalizeKey(metric.getCode()))
                .map(metrics -> templates.stream()
                        .map(template -> criterionTemplate(template, metrics))
                        .toList())
                .onErrorResume(error -> Mono.just(templates.stream()
                        .map(template -> criterionTemplate(template, Map.of()))
                        .toList()));
    }

    private ScenarioBuilderWorkspaceResponse.CriterionTemplateDto criterionTemplate(
            AgentOpsScenarioBuilderProperties.CriterionTemplate template,
            Map<String, AgentOpsMetricDefinition> metrics
    ) {
        String checkType = template.getCheckType().trim().toLowerCase(java.util.Locale.ROOT);
        String metricCode = blankToNull(template.getMetricCode());
        AgentOpsMetricDefinition metric = metricCode == null ? null : metrics.get(normalizeKey(metricCode));
        String code = firstNonBlank(template.getCode(), metricCode, checkType + "_criterion");
        return ScenarioBuilderWorkspaceResponse.CriterionTemplateDto.builder()
                .checkType(checkType)
                .code(code)
                .name(firstNonBlank(template.getName(), metric == null ? null : metric.getName(), code))
                .description(firstNonBlank(template.getDescription(), metric == null ? null : metric.getWhatMeasures(), metric == null ? null : metric.getDescription()))
                .metricCode(metricCode)
                .weight(template.getWeight())
                .threshold(firstNonNull(template.getThreshold(), defaultThreshold(checkType, null)))
                .required(!Boolean.FALSE.equals(template.getRequired()))
                .statusRule(blankToNull(template.getStatusRule()))
                .build();
    }

    private BigDecimal firstNonNull(BigDecimal first, BigDecimal second) {
        return first == null ? second : first;
    }

    private ScenarioBuilderWorkspaceResponse.LimitsDto limits() {
        AgentOpsScenarioBuilderProperties.Limits limits = builderProperties.getLimits();
        return ScenarioBuilderWorkspaceResponse.LimitsDto.builder()
                .maxNameLength(limits.getMaxNameLength())
                .maxGoalLength(limits.getMaxGoalLength())
                .maxSuccessCriteriaLength(limits.getMaxSuccessCriteriaLength())
                .maxExamples(limits.getMaxExamples())
                .maxParallelism(limits.getMaxParallelism())
                .build();
    }

    private Mono<KnowledgePage> knowledgeFor(ScenarioBuilderDraftRequest request) {
        if (request.knowledgeSourceId() == null) {
            return Mono.empty();
        }
        return knowledgePageRepository.findById(request.knowledgeSourceId());
    }

    private Mono<AgentOpsScenarioEstimateService.ModelPricing> modelPricingFor(String modelId) {
        if (isBlank(modelId)) {
            return Mono.just(AgentOpsScenarioEstimateService.ModelPricing.zero());
        }
        return modelOptions()
                .map(models -> models.stream()
                        .filter(model -> model.id().equalsIgnoreCase(modelId.trim()))
                        .findFirst()
                        .map(model -> new AgentOpsScenarioEstimateService.ModelPricing(
                                model.inputUsdPerMillionTokens(),
                                model.outputUsdPerMillionTokens()
                        ))
                        .orElseGet(AgentOpsScenarioEstimateService.ModelPricing::zero));
    }

    private Mono<AgentOpsScenarioEstimateService.TokenEstimate> tokenEstimateFor(ScenarioBuilderDraftRequest request) {
        return packageFor(request)
                .flatMap(scenarioPackage -> scenarioRepository
                        .findByPackageIdAndActiveTrueOrderBySortOrderAsc(scenarioPackage.getId())
                        .collectList()
                        .map(this::tokenEstimateFromScenarios))
                .defaultIfEmpty(AgentOpsScenarioEstimateService.TokenEstimate.empty());
    }

    private Mono<AgentOpsScenarioPackage> packageFor(ScenarioBuilderDraftRequest request) {
        if (request.datasetId() != null) {
            return packageRepository.findById(request.datasetId());
        }
        if (!isBlank(request.packageCode())) {
            return packageRepository.findByCode(request.packageCode());
        }
        return Mono.empty();
    }

    private AgentOpsScenarioEstimateService.TokenEstimate tokenEstimateFromScenarios(List<AgentOpsPackageScenario> scenarios) {
        if (scenarios == null || scenarios.isEmpty()) {
            return AgentOpsScenarioEstimateService.TokenEstimate.empty();
        }
        long inputTokens = 0;
        long outputTokens = 0;
        for (AgentOpsPackageScenario scenario : scenarios) {
            inputTokens += countTokens(scenario.getInputPayload());
            outputTokens += countTokens(scenario.getExpectedOutcome());
        }
        long scenarioCount = scenarios.size();
        return new AgentOpsScenarioEstimateService.TokenEstimate(
                divideRoundedUp(inputTokens, scenarioCount),
                divideRoundedUp(outputTokens, scenarioCount)
        );
    }

    private long countTokens(Json json) {
        return json == null ? 0 : tokenizationService.countTokens(json.asString());
    }

    private long divideRoundedUp(long value, long divisor) {
        if (value <= 0 || divisor <= 0) {
            return 0;
        }
        return (long) Math.ceil(value / (double) divisor);
    }

    private Mono<AgentOpsScenarioPipelineService.PipelineStepContext> pipelineContext(ScenarioBuilderDraftRequest request) {
        Mono<Optional<ScenarioBuilderWorkspaceResponse.DatasetOptionDto>> datasetMono = datasetFor(request)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        Mono<Optional<String>> profileMono = promptVersionLabel(request.promptVersionId())
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        return Mono.zip(datasetMono, profileMono)
                .map(tuple -> {
                    int sampleCount = number(
                            request.testDataConfig(),
                            "exampleCount",
                            tuple.getT1().map(ScenarioBuilderWorkspaceResponse.DatasetOptionDto::sampleCount).orElse(0)
                    );
                    int parallelism = Math.max(1, number(request.loadRunConfig(), "parallelism", 1));
                    return new AgentOpsScenarioPipelineService.PipelineStepContext(
                            sampleCount,
                            parallelism,
                            blankToNull(request.expectedJsonSchemaName()),
                            tuple.getT2().orElse(null),
                            defaultThreshold(request.checkType(), request.qualityThreshold()).stripTrailingZeros().toPlainString() + "%"
                    );
                });
    }

    private Mono<String> promptVersionLabel(String promptVersionId) {
        if (isBlank(promptVersionId)) {
            return Mono.empty();
        }
        return promptVersions(null)
                .map(versions -> versions.stream()
                        .filter(version -> version.id().equalsIgnoreCase(promptVersionId.trim()))
                        .findFirst()
                        .map(ScenarioBuilderWorkspaceResponse.PromptVersionOptionDto::label)
                        .orElse(promptVersionId.trim()));
    }

    private Map<String, Object> normalizedPipelineConfig(ScenarioBuilderDraftRequest request) {
        Map<String, Object> config = new LinkedHashMap<>();
        if (request != null && request.pipelineConfig() != null) {
            config.putAll(request.pipelineConfig());
        }
        if (request != null && request.criteria() != null) {
            config.put("criteria", request.criteria().stream()
                    .filter(Objects::nonNull)
                    .map(this::criterionToMap)
                    .toList());
        }
        return config;
    }

    private Map<String, Object> criterionToMap(ScenarioBuilderDraftRequest.ScenarioCriterionDto criterion) {
        Map<String, Object> result = new LinkedHashMap<>();
        putIfNotBlank(result, "code", criterion.code());
        putIfNotBlank(result, "name", criterion.name());
        putIfNotBlank(result, "description", criterion.description());
        putIfNotBlank(result, "metricCode", criterion.metricCode());
        putIfNotNull(result, "weight", criterion.weight());
        putIfNotNull(result, "threshold", criterion.threshold());
        putIfNotNull(result, "required", criterion.required());
        putIfNotBlank(result, "statusRule", criterion.statusRule());
        return result;
    }

    @SuppressWarnings("unchecked")
    private List<ScenarioBuilderDraftRequest.ScenarioCriterionDto> requestCriteriaFromConfig(Map<String, Object> config) {
        Object raw = config == null ? null : config.get("criteria");
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(Map.class::isInstance)
                .map(item -> criterionFromMap((Map<String, Object>) item))
                .toList();
    }

    private List<ScenarioBuilderDraftResponse.ScenarioBuilderCriterionDto> responseCriteriaFromConfig(Map<String, Object> config) {
        return requestCriteriaFromConfig(config).stream()
                .map(criterion -> ScenarioBuilderDraftResponse.ScenarioBuilderCriterionDto.builder()
                        .code(criterion.code())
                        .name(criterion.name())
                        .description(criterion.description())
                        .metricCode(criterion.metricCode())
                        .weight(criterion.weight())
                        .threshold(criterion.threshold())
                        .required(criterion.required())
                        .statusRule(criterion.statusRule())
                        .build())
                .toList();
    }

    private ScenarioBuilderDraftRequest.ScenarioCriterionDto criterionFromMap(Map<String, Object> item) {
        return ScenarioBuilderDraftRequest.ScenarioCriterionDto.builder()
                .code(textFrom(item, "code", "id"))
                .name(textFrom(item, "name", "label", "title"))
                .description(textFrom(item, "description", "helpText", "hint"))
                .metricCode(textFrom(item, "metricCode", "metric", "signalCode"))
                .weight(decimalValue(firstObject(item, "weight", "weightPercent")))
                .threshold(decimalValue(firstObject(item, "threshold", "minScore", "target")))
                .required(booleanValue(firstObject(item, "required", "mandatory")))
                .statusRule(textFrom(item, "statusRule", "rule"))
                .build();
    }

    private List<ScenarioBuilderDraftRequest.ScenarioCriterionDto> effectiveCriteria(ScenarioBuilderDraftRequest request) {
        if (request == null) {
            return List.of();
        }
        if (request.criteria() != null) {
            return request.criteria().stream().filter(Objects::nonNull).toList();
        }
        return requestCriteriaFromConfig(request.pipelineConfig());
    }

    private void validateCriteria(
            ScenarioBuilderDraftRequest request,
            List<ScenarioBuilderDraftResponse.FieldErrorDto> errors,
            List<String> warnings
    ) {
        List<ScenarioBuilderDraftRequest.ScenarioCriterionDto> criteria = effectiveCriteria(request);
        if (criteria.isEmpty()) {
            return;
        }
        BigDecimal weightSum = BigDecimal.ZERO;
        for (int index = 0; index < criteria.size(); index++) {
            ScenarioBuilderDraftRequest.ScenarioCriterionDto criterion = criteria.get(index);
            String fieldPrefix = "criteria[" + index + "]";
            if (isBlank(criterion.code()) && isBlank(criterion.metricCode())) {
                errors.add(fieldError(fieldPrefix + ".code", "Укажите код критерия или связанную метрику."));
            }
            if (isBlank(criterion.name())) {
                errors.add(fieldError(fieldPrefix + ".name", "Укажите название критерия."));
            }
            BigDecimal weight = criterion.weight();
            if (weight == null || weight.compareTo(BigDecimal.ZERO) <= 0) {
                errors.add(fieldError(fieldPrefix + ".weight", "Вес критерия должен быть больше 0."));
            } else {
                weightSum = weightSum.add(normalizeCriterionWeight(weight));
            }
            BigDecimal threshold = criterion.threshold();
            if (threshold != null && (threshold.compareTo(BigDecimal.ZERO) < 0 || threshold.compareTo(BigDecimal.valueOf(100)) > 0)) {
                errors.add(fieldError(fieldPrefix + ".threshold", "Порог критерия должен быть от 0 до 100."));
            }
        }
        if (errors.stream().noneMatch(error -> error.field().startsWith("criteria"))
                && weightSum.subtract(BigDecimal.ONE).abs().compareTo(new BigDecimal("0.01")) > 0) {
            warnings.add("Сумма весов критериев отличается от 1.00; итоговый скор будет нормализован при расчете.");
        }
    }

    private BigDecimal normalizeCriterionWeight(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        return value.compareTo(BigDecimal.ONE) > 0
                ? value.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)
                : value;
    }

    private void putIfNotBlank(Map<String, Object> target, String key, String value) {
        if (!isBlank(value)) {
            target.put(key, value.trim());
        }
    }

    private void putIfNotNull(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private Object firstObject(Map<String, Object> source, String... keys) {
        if (source == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (source.containsKey(key)) {
                return source.get(key);
            }
        }
        return null;
    }

    private String textFrom(Map<String, Object> source, String... keys) {
        Object value = firstObject(source, keys);
        return value instanceof String text && !text.isBlank() ? text.trim() : null;
    }

    private BigDecimal decimalValue(Object value) {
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

    private Boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text && !text.isBlank()) {
            return Boolean.parseBoolean(text.trim());
        }
        return null;
    }

    private Json toJson(Map<String, Object> value) {
        return jsonService.toJson(value == null ? Map.of() : value);
    }

    private String checkTypeLabel(String checkType) {
        if (isBlank(checkType)) {
            return "Не выбран";
        }
        String normalized = checkType.trim();
        return checkTypes().stream()
                .filter(type -> type.value().equalsIgnoreCase(normalized))
                .findFirst()
                .map(ScenarioBuilderWorkspaceResponse.OptionDto::label)
                .orElse(normalized);
    }

    private BigDecimal defaultThreshold(BigDecimal threshold) {
        return defaultThreshold(null, threshold);
    }

    private BigDecimal defaultThreshold(String checkType, BigDecimal threshold) {
        if (threshold != null) {
            return threshold;
        }
        AgentOpsScenarioBuilderProperties.QualityThresholdDefaults defaults = builderProperties.getQualityThresholdDefaults();
        BigDecimal configured = defaults == null ? null : defaults.forCheckType(checkType);
        if (configured == null && defaults != null) {
            configured = defaults.getFunctional();
        }
        return configured == null ? BigDecimal.ZERO : configured;
    }

    private BigDecimal normalizeScore(BigDecimal score) {
        if (score == null) {
            return null;
        }
        BigDecimal normalized = score.compareTo(BigDecimal.ONE) > 0
                ? score.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)
                : score;
        return normalized.max(BigDecimal.ZERO).min(BigDecimal.ONE).setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal inputRatePerMillion() {
        return BigDecimal.valueOf(quotaProperties.costs().input())
                .multiply(BigDecimal.valueOf(1_000))
                .setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal outputRatePerMillion() {
        return BigDecimal.valueOf(quotaProperties.costs().output())
                .multiply(BigDecimal.valueOf(1_000))
                .setScale(4, RoundingMode.HALF_UP);
    }

    private String statusLabel(String status, boolean active) {
        if (active) {
            return "Активная";
        }
        if (status == null || status.isBlank()) {
            return "Без статуса";
        }
        return switch (status.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "published" -> "Опубликована";
            case "draft" -> "Черновик";
            case "archived" -> "Архив";
            default -> status.trim();
        };
    }

    private int number(Map<String, Object> source, String key, int fallback) {
        if (source == null || !source.containsKey(key)) {
            return fallback;
        }
        Object value = source.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private String textFromMap(Map<String, Object> source, String key) {
        if (source == null || !source.containsKey(key)) {
            return null;
        }
        Object value = source.get(key);
        return value instanceof String text && !text.isBlank() ? text.trim() : null;
    }

    private BigDecimal decimalFromMap(Map<String, Object> source, String key) {
        if (source == null || !source.containsKey(key)) {
            return null;
        }
        Object value = source.get(key);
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

    private Boolean booleanFromMap(Map<String, Object> source, String key) {
        if (source == null || !source.containsKey(key)) {
            return null;
        }
        Object value = source.get(key);
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text && !text.isBlank()) {
            return Boolean.parseBoolean(text.trim());
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapFromMap(Map<String, Object> source, String key) {
        if (source == null || !source.containsKey(key)) {
            return Map.of();
        }
        Object value = source.get(key);
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((entryKey, entryValue) -> {
                if (entryKey != null) {
                    result.put(entryKey.toString(), entryValue);
                }
            });
            return result;
        }
        return Map.of();
    }

    @SafeVarargs
    private final Map<String, Object> firstNonEmptyMap(Map<String, Object>... values) {
        if (values == null) {
            return Map.of();
        }
        for (Map<String, Object> value : values) {
            if (value != null && !value.isEmpty()) {
                return value;
            }
        }
        return Map.of();
    }

    private UUID parseUuid(String value) {
        if (isBlank(value)) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String firstNonBlank(String... values) {
        return Optional.ofNullable(values)
                .stream()
                .flatMap(java.util.Arrays::stream)
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .findFirst()
                .orElse(null);
    }

    private String blankToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private String trimOrEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private String normalizeKey(String value) {
        return value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
