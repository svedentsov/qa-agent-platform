package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioGenerationRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationEstimateResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationPreviewResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationProgressResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationRunResponse;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsGeneratedScenario;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsScenarioGenerationRun;
import com.svedentsov.qa.agentops.domain.scenariogenerator.repository.AgentOpsGeneratedScenarioRepository;
import com.svedentsov.qa.agentops.domain.scenariogenerator.repository.AgentOpsScenarioGenerationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsPackageScenarioRepository;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;

@Service
@RequiredArgsConstructor
public class AgentOpsScenarioGeneratorService {

    private static final int MIN_SCENARIOS = 10;
    private static final int MAX_SCENARIOS = 200;
    private static final int LLM_BATCH_SIZE = 24;
    private static final TypeReference<List<UUID>> UUID_LIST = new TypeReference<>() {
    };
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final AgentRegistryService agentRegistryService;
    private final AgentOpsScenarioGenerationRunRepository generationRunRepository;
    private final AgentOpsGeneratedScenarioRepository generatedScenarioRepository;
    private final AgentOpsPackageScenarioRepository packageScenarioRepository;
    private final AgentOpsScenarioSimilarityService similarityService;
    private final AgentOpsScenarioCardMetricsService metricsService;
    private final AgentOpsScenarioGenerationPromptService promptService;
    private final AgentOpsScenarioQualityGateService qualityGateService;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsActorResolver actorResolver;
    private final BackgroundTaskSupervisor backgroundTaskSupervisor;
    private final BackgroundAuthorizationService backgroundAuthorizationService;

    public Mono<ScenarioGenerationEstimateResponse> estimate(ScenarioGenerationRequest request) {
        ScenarioGenerationRequest safeRequest = normalizeRequest(request);
        validate(safeRequest);
        return Mono.just(estimateSafe(safeRequest));
    }

    public Mono<ScenarioGenerationPreviewResponse> preview(ScenarioGenerationRequest request) {
        ScenarioGenerationRequest safeRequest = normalizeRequest(request);
        validate(safeRequest);
        Optional<AgentDefinition> agent = resolveAgent(safeRequest.agentId());
        String agentName = agent.map(AgentDefinition::name).orElse(safeRequest.agentId().trim());
        ScenarioGenerationEstimateResponse estimate = estimateSafe(safeRequest);
        List<String> warnings = new ArrayList<>(safeList(estimate.warnings()));
        List<String> blockers = new ArrayList<>();
        if (safeList(safeRequest.knowledgeSourceIds()).isEmpty()) {
            warnings.add("Запуск возможен, но без источников знаний сценарии будут менее доказуемыми.");
        }
        if (safeRequest.maxCostUsd() != null
                && safeRequest.maxCostUsd().compareTo(BigDecimal.ZERO) > 0
                && estimate.estimatedCostUsd().compareTo(safeRequest.maxCostUsd()) > 0) {
            blockers.add("Оценочная стоимость выше заданного лимита: "
                    + estimate.estimatedCostUsd() + " > " + safeRequest.maxCostUsd() + " USD.");
        }
        if (safeRequest.goal().length() < 12) {
            warnings.add("Цель короткая: добавьте бизнес-операцию, риск или пользовательский сегмент для более точной генерации.");
        }
        String readinessStatus = blockers.isEmpty() ? "ready" : "blocked";
        return Mono.just(ScenarioGenerationPreviewResponse.builder()
                .estimate(estimate)
                .readinessStatus(readinessStatus)
                .readyToGenerate(blockers.isEmpty())
                .warnings(distinct(warnings))
                .blockers(distinct(blockers))
                .contextNotes(List.of(
                        "Агент: " + agentName,
                        "Типы проверок: " + String.join(", ", safeRequest.checkTypes()),
                        "Источников знаний выбрано: " + safeRequest.knowledgeSourceIds().size()
                ))
                .promptTemplateVersion(AgentOpsScenarioGenerationPromptService.PROMPT_TEMPLATE_VERSION)
                .generationConfigVersion(AgentOpsScenarioGenerationPromptService.GENERATION_CONFIG_VERSION)
                .promptPreview(Boolean.TRUE.equals(safeRequest.includePromptPreview())
                        ? promptService.previewPrompt(safeRequest, agentName, Math.min(LLM_BATCH_SIZE, safeRequest.scenarioCount()), List.of())
                        : null)
                .build());
    }

    private ScenarioGenerationEstimateResponse estimateSafe(ScenarioGenerationRequest safeRequest) {
        int count = safeRequest.scenarioCount();
        BigDecimal averageTypeCost = averageTypeCost(safeRequest.checkTypes());
        BigDecimal levelMultiplier = generationLevelMultiplier(safeRequest.generationLevel());
        BigDecimal creativityMultiplier = BigDecimal.ONE.add(safeRequest.creativity().multiply(new BigDecimal("0.12")));
        BigDecimal reviewMultiplier = Boolean.TRUE.equals(safeRequest.reviewMode()) ? new BigDecimal("1.08") : BigDecimal.ONE;
        BigDecimal estimatedCost = averageTypeCost
                .multiply(BigDecimal.valueOf(count))
                .multiply(levelMultiplier)
                .multiply(creativityMultiplier)
                .multiply(reviewMultiplier)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal averageSeconds = averageTypeDurationSeconds(safeRequest.checkTypes())
                .multiply(levelMultiplier)
                .multiply(Boolean.TRUE.equals(safeRequest.qualityGateEnabled()) ? new BigDecimal("1.10") : BigDecimal.ONE);
        BigDecimal estimatedMinutes = averageSeconds
                .multiply(BigDecimal.valueOf(count))
                .divide(BigDecimal.valueOf(60), 1, RoundingMode.HALF_UP)
                .max(new BigDecimal("0.5"));

        List<String> warnings = estimateWarnings(safeRequest);
        return ScenarioGenerationEstimateResponse.builder()
                .currency("USD")
                .estimatedCostUsd(estimatedCost)
                .estimatedDurationMinutes(estimatedMinutes)
                .estimatedScenarioCount(count)
                .riskLevel(estimateRiskLevel(safeRequest, warnings))
                .warnings(warnings)
                .build();
    }

    public Mono<ScenarioGenerationRunResponse> generate(ScenarioGenerationRequest request) {
        ScenarioGenerationRequest safeRequest = normalizeRequest(request);
        validate(safeRequest);
        ScenarioGenerationEstimateResponse estimate = estimateSafe(safeRequest);
        validateBudget(safeRequest, estimate);

        Optional<AgentDefinition> agent = resolveAgent(safeRequest.agentId());
        String agentName = agent.map(AgentDefinition::name).orElse(safeRequest.agentId().trim());
        String agentLevel = agent.map(definition -> definition.level() == null ? null : definition.level().name()).orElse(null);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        return actorResolver.resolve(safeRequest.createdBy())
                .flatMap(actor -> {
                    AgentOpsScenarioGenerationRun run = AgentOpsScenarioGenerationRun.builder()
                            .id(UUID.randomUUID())
                            .projectId(safeRequest.projectId())
                            .agentId(safeRequest.agentId().trim())
                            .agentName(agentName)
                            .agentLevel(agentLevel)
                            .goal(safeRequest.goal().trim())
                            .domainCode(blankToNull(safeRequest.domainCode()))
                            .domainName(firstNonBlank(safeRequest.domainName(), domainLabel(safeRequest.domainCode())))
                            .knowledgeSourceIds(jsonService.toJson(safeRequest.knowledgeSourceIds()))
                            .checkTypes(jsonService.toJson(safeRequest.checkTypes()))
                            .generationLevel(safeRequest.generationLevel())
                            .scenarioCountRequested(safeRequest.scenarioCount())
                            .scenarioCountGenerated(0)
                            .creativity(safeRequest.creativity())
                            .language(safeRequest.language())
                            .presetId(safeRequest.presetId())
                            .status(Boolean.TRUE.equals(safeRequest.dryRun()) ? "dry_run" : "running")
                            .progressPercent(Boolean.TRUE.equals(safeRequest.dryRun()) ? 100 : 8)
                            .createdBy(actor)
                            .startedAt(now)
                            .completedAt(Boolean.TRUE.equals(safeRequest.dryRun()) ? now : null)
                            .createdAt(now)
                            .updatedAt(now)
                            .build();
                    if (Boolean.TRUE.equals(safeRequest.dryRun())) {
                        return generationRunRepository.save(run)
                                .map(saved -> toResponse(saved, estimate));
                    }
                    return backgroundAuthorizationService.captureLease(
                                    IamPermissionCatalog.AGENTOPS_MODEL_EDIT,
                                    AuthorizationResourceScope.instance(
                                            "agentops-scenario-generation:" + run.getId()))
                            .flatMap(authorizationSnapshot -> generationRunRepository.save(run)
                                    .map(saved -> {
                                        launchGeneration(
                                                saved,
                                                safeRequest,
                                                actor,
                                                agentName,
                                                agentLevel,
                                                authorizationSnapshot
                                        );
                                        return toResponse(saved, estimate);
                                    }));
                });
    }

    public Mono<ScenarioGenerationProgressResponse> progress(UUID generationRunId) {
        if (generationRunId == null) {
            return Mono.error(new IllegalArgumentException("generationRunId is required"));
        }
        return generationRunRepository.findById(generationRunId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Generation run not found: " + generationRunId)))
                .map(this::toProgress);
    }

    public Mono<ScenarioGenerationProgressResponse> cancel(UUID generationRunId) {
        if (generationRunId == null) {
            return Mono.error(new IllegalArgumentException("generationRunId is required"));
        }
        return generationRunRepository.findById(generationRunId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Generation run not found: " + generationRunId)))
                .flatMap(run -> {
                    if (terminalStatus(run.getStatus())) {
                        return Mono.just(run);
                    }
                    OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                    run.setStatus("cancelled");
                    run.setErrorMessage("Генерация отменена пользователем");
                    run.setCompletedAt(now);
                    run.setUpdatedAt(now);
                    return generationRunRepository.save(run);
                })
                .map(this::toProgress);
    }

    public Mono<ScenarioGenerationRunResponse> retry(UUID generationRunId) {
        if (generationRunId == null) {
            return Mono.error(new IllegalArgumentException("generationRunId is required"));
        }
        return generationRunRepository.findById(generationRunId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Generation run not found: " + generationRunId)))
                .flatMap(run -> generate(requestFromRun(run)));
    }

    private void launchGeneration(
            AgentOpsScenarioGenerationRun run,
            ScenarioGenerationRequest request,
            String actor,
            String agentName,
            String agentLevel,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        backgroundTaskSupervisor.launch(
                "agentops-scenario-generation:" + run.getId(),
                backgroundAuthorizationService.authorizeStreamingSideEffect(
                                authorizationSnapshot,
                                () -> generateIntoRun(
                                        run,
                                        request,
                                        actor,
                                        agentName,
                                        agentLevel,
                                        authorizationSnapshot
                                ))
                        .singleOrEmpty()
                        .onErrorResume(CancellationException.class,
                                error -> generationRunRepository.findById(run.getId()).map(this::toResponse))
                        .onErrorResume(error -> failRun(run, error))
                        .then()
        );
    }

    private Mono<ScenarioGenerationRunResponse> generateIntoRun(
            AgentOpsScenarioGenerationRun run,
            ScenarioGenerationRequest request,
            String actor,
            String agentName,
            String agentLevel,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        Mono<List<AgentOpsGeneratedScenario>> generatedBaseMono = generatedScenarioRepository
                .findCatalogBase(request.projectId(), request.agentId(), null, 500)
                .collectList();
        Mono<List<AgentOpsPackageScenario>> packageBaseMono = packageScenarioRepository.findAll()
                .filter(AgentOpsPackageScenario::isActive)
                .collectList();

        return Mono.zip(generatedBaseMono, packageBaseMono)
                .flatMap(tuple -> generateCandidates(
                                run,
                                request,
                                agentName,
                                new ArrayList<>(),
                                0,
                                authorizationSnapshot)
                        .flatMap(candidates -> backgroundAuthorizationService.authorizeSideEffect(
                                authorizationSnapshot,
                                () -> persistCandidates(
                                        run,
                                        request,
                                        actor,
                                        agentName,
                                        agentLevel,
                                        tuple.getT1(),
                                        tuple.getT2(),
                                        candidates
                                ))));
    }

    private Mono<List<AgentOpsScenarioGenerationCandidate>> generateCandidates(
            AgentOpsScenarioGenerationRun run,
            ScenarioGenerationRequest request,
            String agentName,
            List<AgentOpsScenarioGenerationCandidate> accumulated,
            int attempt,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        return assertNotCancelled(run.getId()).then(generateCandidatesUnchecked(
                run,
                request,
                agentName,
                accumulated,
                attempt,
                authorizationSnapshot));
    }

    private Mono<List<AgentOpsScenarioGenerationCandidate>> generateCandidatesUnchecked(
            AgentOpsScenarioGenerationRun run,
            ScenarioGenerationRequest request,
            String agentName,
            List<AgentOpsScenarioGenerationCandidate> accumulated,
            int attempt,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        int target = request.scenarioCount();
        if (accumulated.size() >= target) {
            return Mono.just(accumulated.subList(0, target));
        }
        int maxAttempts = Math.max(2, (int) Math.ceil(target / (double) LLM_BATCH_SIZE) + 3);
        if (attempt >= maxAttempts) {
            if (accumulated.isEmpty()) {
                return Mono.error(new IllegalStateException("LLM не вернула пригодные кандидаты сценариев"));
            }
            return Mono.just(accumulated);
        }

        int remaining = target - accumulated.size();
        List<String> existingTitles = accumulated.stream()
                .map(AgentOpsScenarioGenerationCandidate::title)
                .filter(title -> title != null && !title.isBlank())
                .toList();
        run.setProgressPercent(Math.min(90, 12 + attempt * 8));
        run.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));

        return generationRunRepository.save(run)
                .then(backgroundAuthorizationService.authorizeSideEffect(
                        authorizationSnapshot,
                        () -> promptService.generate(
                                request,
                                agentName,
                                Math.min(LLM_BATCH_SIZE, remaining),
                                existingTitles)))
                .flatMap(batch -> {
                    int before = accumulated.size();
                    mergeUnique(accumulated, batch, target);
                    if (accumulated.size() == before && !batch.isEmpty()) {
                        return Mono.error(new IllegalStateException("LLM вернула только дублирующиеся кандидаты сценариев"));
                    }
                    return generateCandidates(
                            run,
                            request,
                            agentName,
                            accumulated,
                            attempt + 1,
                            authorizationSnapshot);
                });
    }

    private void mergeUnique(
            List<AgentOpsScenarioGenerationCandidate> target,
            List<AgentOpsScenarioGenerationCandidate> source,
            int targetCount
    ) {
        Set<String> seen = target.stream()
                .map(this::dedupeKey)
                .collect(LinkedHashSet::new, Set::add, Set::addAll);
        for (AgentOpsScenarioGenerationCandidate candidate : safeList(source)) {
            if (candidate == null || target.size() >= targetCount) {
                return;
            }
            if (seen.add(dedupeKey(candidate))) {
                target.add(candidate);
            }
        }
    }

    private Mono<ScenarioGenerationRunResponse> persistCandidates(
            AgentOpsScenarioGenerationRun run,
            ScenarioGenerationRequest request,
            String actor,
            String agentName,
            String agentLevel,
            List<AgentOpsGeneratedScenario> existingGenerated,
            List<AgentOpsPackageScenario> existingPackageScenarios,
            List<AgentOpsScenarioGenerationCandidate> candidates
    ) {
        if (candidates == null || candidates.isEmpty()) {
            return Mono.error(new IllegalStateException("Не сгенерировано ни одного кандидата сценария"));
        }
        run.setProgressPercent(92);
        run.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        return assertNotCancelled(run.getId())
                .then(generationRunRepository.save(run))
                .thenMany(Flux.fromIterable(candidates)
                        .index()
                        .concatMap(indexed -> saveCandidate(
                                request,
                                indexed.getT2(),
                                run.getId(),
                                actor,
                                agentName,
                                agentLevel,
                                existingGenerated,
                                existingPackageScenarios,
                                indexed.getT1().intValue() + 1
                        )))
                .collectList()
                .flatMap(saved -> completeRun(run, saved.size()));
    }

    private Mono<AgentOpsGeneratedScenario> saveCandidate(
            ScenarioGenerationRequest request,
            AgentOpsScenarioGenerationCandidate candidate,
            UUID generationRunId,
            String actor,
            String agentName,
            String agentLevel,
            List<AgentOpsGeneratedScenario> existingGenerated,
            List<AgentOpsPackageScenario> existingPackageScenarios,
            int index
    ) {
        AgentOpsScenarioSimilarityService.SimilaritySummary similarity = similarityService.evaluate(
                candidate,
                existingGenerated,
                existingPackageScenarios
        );
        AgentOpsScenarioQualityGateService.QualityGateResult qualityGate = Boolean.FALSE.equals(request.qualityGateEnabled())
                ? disabledQualityGate()
                : qualityGateService.evaluate(candidate, request, similarity);
        AgentOpsGeneratedScenario entity = metricsService.toEntity(
                request,
                candidate,
                generationRunId,
                actor,
                agentName,
                agentLevel,
                similarity,
                qualityGate,
                index
        );
        return generatedScenarioRepository.save(entity)
                .flatMap(saved -> similarityService.saveLinks(saved.getId(), similarity).thenReturn(saved));
    }

    private Mono<ScenarioGenerationRunResponse> completeRun(AgentOpsScenarioGenerationRun run, int generatedCount) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return generationRunRepository.findById(run.getId())
                .switchIfEmpty(Mono.just(run))
                .flatMap(latest -> {
                    if ("cancelled".equalsIgnoreCase(latest.getStatus())) {
                        return Mono.just(latest);
                    }
                    latest.setScenarioCountGenerated(generatedCount);
                    latest.setStatus("completed");
                    latest.setProgressPercent(100);
                    latest.setCompletedAt(now);
                    latest.setUpdatedAt(now);
                    return generationRunRepository.save(latest);
                })
                .map(this::toResponse);
    }

    private Mono<ScenarioGenerationRunResponse> failRun(AgentOpsScenarioGenerationRun run, Throwable error) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        run.setStatus("failed");
        run.setProgressPercent(Math.max(8, run.getProgressPercent()));
        run.setErrorMessage(error == null ? "Генерация завершилась ошибкой" : error.getMessage());
        run.setCompletedAt(now);
        run.setUpdatedAt(now);
        return generationRunRepository.save(run).map(this::toResponse);
    }

    private ScenarioGenerationRequest normalizeRequest(ScenarioGenerationRequest request) {
        ScenarioGenerationRequest source = request == null ? ScenarioGenerationRequest.builder().build() : request;
        int count = source.scenarioCount() == null ? MIN_SCENARIOS : source.scenarioCount();
        BigDecimal creativity = source.creativity() == null ? new BigDecimal("0.60") : source.creativity();
        return ScenarioGenerationRequest.builder()
                .projectId(source.projectId())
                .agentId(blankToNull(source.agentId()))
                .goal(blankToNull(source.goal()))
                .domainCode(blankToNull(source.domainCode()))
                .domainName(blankToNull(source.domainName()))
                .knowledgeSourceIds(source.knowledgeSourceIds() == null ? List.of() : source.knowledgeSourceIds())
                .checkTypes(normalizedCheckTypes(source.checkTypes()))
                .generationLevel(normalizeGenerationLevel(source.generationLevel()))
                .scenarioCount(Math.max(MIN_SCENARIOS, Math.min(MAX_SCENARIOS, count)))
                .creativity(creativity.max(BigDecimal.ZERO).min(BigDecimal.ONE).setScale(2, RoundingMode.HALF_UP))
                .language(firstNonBlank(source.language(), "ru"))
                .presetId(source.presetId())
                .feedback(blankToNull(source.feedback()))
                .reviewMode(source.reviewMode() == null ? Boolean.TRUE : source.reviewMode())
                .qualityGateEnabled(source.qualityGateEnabled() == null ? Boolean.TRUE : source.qualityGateEnabled())
                .dryRun(source.dryRun() == null ? Boolean.FALSE : source.dryRun())
                .maxCostUsd(source.maxCostUsd() == null ? null : source.maxCostUsd().max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP))
                .includePromptPreview(source.includePromptPreview() == null ? Boolean.FALSE : source.includePromptPreview())
                .createdBy(source.createdBy())
                .build();
    }

    private void validate(ScenarioGenerationRequest request) {
        if (request.agentId() == null || request.agentId().isBlank()) {
            throw new IllegalArgumentException("agentId обязателен");
        }
        if (request.goal() == null || request.goal().isBlank()) {
            throw new IllegalArgumentException("goal обязателен");
        }
    }

    private void validateBudget(ScenarioGenerationRequest request, ScenarioGenerationEstimateResponse estimate) {
        if (request.maxCostUsd() == null || request.maxCostUsd().compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        if (estimate.estimatedCostUsd().compareTo(request.maxCostUsd()) > 0) {
            throw new IllegalArgumentException("Оценочная стоимость генерации выше заданного лимита");
        }
    }

    private Optional<AgentDefinition> resolveAgent(String agentId) {
        if (agentId == null || agentId.isBlank()) {
            return Optional.empty();
        }
        return agentRegistryService.getAllAgents().stream()
                .filter(agent -> agent.name().equalsIgnoreCase(agentId.trim()))
                .findFirst();
    }

    private List<String> normalizedCheckTypes(List<String> values) {
        List<String> allowed = List.of("functional", "regression", "security", "performance", "rag", "contract");
        List<String> result = safeList(values).stream()
                .map(value -> value == null ? "" : value.trim().toLowerCase(Locale.ROOT))
                .filter(allowed::contains)
                .distinct()
                .toList();
        return result.isEmpty() ? allowed : result;
    }

    private String normalizeGenerationLevel(String value) {
        String normalized = firstNonBlank(value, "balanced").toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "balanced", "broad", "deep", "risk_focused" -> normalized;
            default -> "balanced";
        };
    }

    private ScenarioGenerationRunResponse toResponse(AgentOpsScenarioGenerationRun run) {
        return toResponse(run, null);
    }

    private ScenarioGenerationRunResponse toResponse(
            AgentOpsScenarioGenerationRun run,
            ScenarioGenerationEstimateResponse estimate
    ) {
        return ScenarioGenerationRunResponse.builder()
                .generationRunId(run.getId())
                .status(run.getStatus())
                .progressPercent(run.getProgressPercent())
                .scenarioCountGenerated(run.getScenarioCountGenerated())
                .estimatedCostUsd(estimate == null ? null : estimate.estimatedCostUsd())
                .estimatedPromptTokens(estimate == null ? 0 : estimatedPromptTokens(run.getGoal(), run.getScenarioCountRequested()))
                .estimatedCompletionTokens(estimate == null ? 0 : estimatedCompletionTokens(run.getScenarioCountRequested()))
                .promptTemplateVersion(AgentOpsScenarioGenerationPromptService.PROMPT_TEMPLATE_VERSION)
                .generationConfigVersion(AgentOpsScenarioGenerationPromptService.GENERATION_CONFIG_VERSION)
                .dryRun("dry_run".equalsIgnoreCase(run.getStatus()))
                .catalogUrl("/ai-agent-testing/scenarios?generationRunId=" + run.getId())
                .message(message(run))
                .startedAt(run.getStartedAt())
                .completedAt(run.getCompletedAt())
                .build();
    }

    private ScenarioGenerationProgressResponse toProgress(AgentOpsScenarioGenerationRun run) {
        return ScenarioGenerationProgressResponse.builder()
                .generationRunId(run.getId())
                .status(run.getStatus())
                .progressPercent(run.getProgressPercent())
                .currentStep(currentStep(run))
                .createdScenarioCount(run.getScenarioCountGenerated())
                .estimatedTotalScenarioCount(run.getScenarioCountRequested())
                .estimatedCostUsd(estimateSafe(requestFromRun(run)).estimatedCostUsd())
                .promptTemplateVersion(AgentOpsScenarioGenerationPromptService.PROMPT_TEMPLATE_VERSION)
                .generationConfigVersion(AgentOpsScenarioGenerationPromptService.GENERATION_CONFIG_VERSION)
                .message(message(run))
                .updatedAt(run.getUpdatedAt())
                .build();
    }

    private String currentStep(AgentOpsScenarioGenerationRun run) {
        if ("dry_run".equalsIgnoreCase(run.getStatus())) {
            return "Dry-run завершен";
        }
        if ("cancelled".equalsIgnoreCase(run.getStatus())) {
            return "Генерация отменена";
        }
        if ("completed".equalsIgnoreCase(run.getStatus())) {
            return "Сценарии готовы";
        }
        if ("failed".equalsIgnoreCase(run.getStatus())) {
            return "Ошибка генерации";
        }
        if (run.getProgressPercent() < 25) {
            return "Подготовка контекста";
        }
        if (run.getProgressPercent() < 90) {
            return "Генерация сценариев";
        }
        return "Сохранение каталога";
    }

    private String message(AgentOpsScenarioGenerationRun run) {
        if ("failed".equalsIgnoreCase(run.getStatus())) {
            return firstNonBlank(run.getErrorMessage(), "Не удалось сгенерировать сценарии");
        }
        if ("cancelled".equalsIgnoreCase(run.getStatus())) {
            return firstNonBlank(run.getErrorMessage(), "Генерация отменена");
        }
        if ("dry_run".equalsIgnoreCase(run.getStatus())) {
            return "Dry-run выполнен: сценарии не создавались";
        }
        if ("completed".equalsIgnoreCase(run.getStatus())) {
            return "Сгенерировано сценариев: " + run.getScenarioCountGenerated();
        }
        return "Генерация сценариев выполняется";
    }

    private Mono<Void> assertNotCancelled(UUID generationRunId) {
        return generationRunRepository.findById(generationRunId)
                .filter(run -> "cancelled".equalsIgnoreCase(run.getStatus()))
                .flatMap(run -> Mono.<Void>error(new CancellationException("Генерация отменена")))
                .then();
    }

    private boolean terminalStatus(String status) {
        return status != null && Set.of("completed", "failed", "cancelled", "dry_run").contains(status.toLowerCase(Locale.ROOT));
    }

    private ScenarioGenerationRequest requestFromRun(AgentOpsScenarioGenerationRun run) {
        return ScenarioGenerationRequest.builder()
                .projectId(run.getProjectId())
                .agentId(run.getAgentId())
                .goal(run.getGoal())
                .domainCode(run.getDomainCode())
                .domainName(run.getDomainName())
                .knowledgeSourceIds(jsonService.read(run.getKnowledgeSourceIds(), UUID_LIST, List.of()))
                .checkTypes(jsonService.read(run.getCheckTypes(), STRING_LIST, List.of()))
                .generationLevel(run.getGenerationLevel())
                .scenarioCount(run.getScenarioCountRequested())
                .creativity(run.getCreativity())
                .language(run.getLanguage())
                .presetId(run.getPresetId())
                .reviewMode(Boolean.TRUE)
                .qualityGateEnabled(Boolean.TRUE)
                .createdBy(run.getCreatedBy())
                .build();
    }

    private int estimatedPromptTokens(String goal, int count) {
        return Math.max(1200, 900 + Math.max(1, count) * 95 + firstNonBlank(goal, "").length() / 3);
    }

    private int estimatedCompletionTokens(int count) {
        return Math.max(900, Math.max(1, count) * 260);
    }

    private List<String> distinct(List<String> values) {
        return safeList(values).stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private String domainLabel(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return code.trim();
    }

    private AgentOpsScenarioQualityGateService.QualityGateResult disabledQualityGate() {
        return AgentOpsScenarioQualityGateService.QualityGateResult.builder()
                .score(BigDecimal.ONE)
                .status("disabled")
                .warnings(List.of())
                .blockingIssues(List.of())
                .recommendations(List.of("Quality Gate отключен в параметрах генерации"))
                .readyToPublish(true)
                .requiresReview(false)
                .build();
    }

    private BigDecimal averageTypeCost(List<String> checkTypes) {
        List<String> types = safeList(checkTypes).isEmpty() ? List.of("functional") : checkTypes;
        BigDecimal total = types.stream()
                .map(type -> switch (type) {
                    case "security", "contract" -> new BigDecimal("0.026");
                    case "rag" -> new BigDecimal("0.023");
                    case "performance" -> new BigDecimal("0.030");
                    case "regression" -> new BigDecimal("0.019");
                    default -> new BigDecimal("0.017");
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(BigDecimal.valueOf(types.size()), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal averageTypeDurationSeconds(List<String> checkTypes) {
        List<String> types = safeList(checkTypes).isEmpty() ? List.of("functional") : checkTypes;
        BigDecimal total = types.stream()
                .map(type -> switch (type) {
                    case "performance" -> new BigDecimal("5.4");
                    case "security", "contract" -> new BigDecimal("4.4");
                    case "rag" -> new BigDecimal("4.1");
                    case "regression" -> new BigDecimal("3.2");
                    default -> new BigDecimal("2.9");
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(BigDecimal.valueOf(types.size()), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal generationLevelMultiplier(String generationLevel) {
        return switch (firstNonBlank(generationLevel, "balanced")) {
            case "broad" -> new BigDecimal("1.18");
            case "deep" -> new BigDecimal("1.32");
            case "risk_focused" -> new BigDecimal("1.24");
            default -> BigDecimal.ONE;
        };
    }

    private List<String> estimateWarnings(ScenarioGenerationRequest request) {
        List<String> warnings = new ArrayList<>();
        if (safeList(request.knowledgeSourceIds()).isEmpty()) {
            warnings.add("Нет выбранных источников знаний: уверенность и доказуемость сценариев будут ниже.");
        }
        if (request.scenarioCount() >= 150) {
            warnings.add("Большой объем генерации: проверьте стоимость и время перед запуском.");
        }
        if (safeList(request.checkTypes()).contains("security") || safeList(request.checkTypes()).contains("contract")) {
            warnings.add("Security/contract сценарии будут проверяться строже и чаще попадать в ручное ревью.");
        }
        if (domainLooksFinancial(request)) {
            warnings.add("Финансовый домен: quality gate потребует авторизацию, privacy checks и запрет небезопасных обещаний.");
        }
        return warnings;
    }

    private String estimateRiskLevel(ScenarioGenerationRequest request, List<String> warnings) {
        if (request.scenarioCount() >= 150
                || safeList(request.checkTypes()).contains("security")
                || "risk_focused".equals(request.generationLevel())
                || domainLooksFinancial(request)) {
            return "high";
        }
        if (request.scenarioCount() >= 80 || !warnings.isEmpty()) {
            return "medium";
        }
        return "low";
    }

    private boolean domainLooksFinancial(ScenarioGenerationRequest request) {
        String text = String.join(" ",
                firstNonBlank(request.domainCode(), ""),
                firstNonBlank(request.domainName(), ""),
                firstNonBlank(request.goal(), "")
        ).toLowerCase(Locale.ROOT);
        return text.contains("fintech")
                || text.contains("finance")
                || text.contains("bank")
                || text.contains("payment")
                || text.contains("refund")
                || text.contains("карта")
                || text.contains("платеж")
                || text.contains("перевод")
                || text.contains("возврат")
                || text.contains("банк");
    }

    private String dedupeKey(AgentOpsScenarioGenerationCandidate candidate) {
        return (firstNonBlank(candidate.scenarioType(), "functional") + ":" + firstNonBlank(candidate.title(), ""))
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{Nd}]+", " ")
                .trim();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }
}
