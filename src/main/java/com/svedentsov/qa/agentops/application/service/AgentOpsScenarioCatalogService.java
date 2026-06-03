package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioCatalogQuery;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioBulkStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioGenerationPresetRequest;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.GeneratedScenarioCardResponse;
import com.svedentsov.qa.agentops.api.dto.response.GeneratedScenarioDetailsResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBulkStatusUpdateResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioCatalogResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationPresetResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGeneratorContextResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGeneratorWorkspaceResponse;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsGeneratedScenario;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsScenarioGenerationPreset;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsScenarioSimilarityLink;
import com.svedentsov.qa.agentops.domain.scenariogenerator.repository.AgentOpsGeneratedScenarioRepository;
import com.svedentsov.qa.agentops.domain.scenariogenerator.repository.AgentOpsScenarioGenerationPresetRepository;
import com.svedentsov.qa.agentops.domain.scenariogenerator.repository.AgentOpsScenarioSimilarityLinkRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsPackageScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AgentOpsScenarioCatalogService {

    private static final int MAX_CATALOG_LIMIT = 1_000;

    private final AgentRegistryService agentRegistryService;
    private final KnowledgePageRepository knowledgePageRepository;
    private final AgentOpsScenarioPackageRepository packageRepository;
    private final AgentOpsEvaluationRunRepository runRepository;
    private final AgentOpsEvaluationRunScenarioRepository runScenarioRepository;
    private final AgentOpsPackageScenarioRepository packageScenarioRepository;
    private final AgentOpsGeneratedScenarioRepository generatedScenarioRepository;
    private final AgentOpsScenarioSimilarityLinkRepository similarityLinkRepository;
    private final AgentOpsScenarioGenerationPresetRepository presetRepository;
    private final AgentOpsScenarioGeneratorMapper mapper;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<ScenarioGeneratorWorkspaceResponse> getWorkspace(UUID projectId) {
        Mono<List<ScenarioGeneratorWorkspaceResponse.KnowledgeSourceOptionDto>> knowledgeMono = knowledgePageRepository
                .findAllByOrderByUpdatedAtDesc()
                .take(50)
                .map(this::knowledgeOption)
                .collectList();
        Mono<List<ScenarioGeneratorWorkspaceResponse.OptionDto>> domainsMono = packageRepository
                .findByActiveTrueOrderBySortOrderAsc()
                .collectList()
                .map(this::domainOptions);
        Mono<List<ScenarioGenerationPresetResponse>> presetsMono = presetRepository
                .findForWorkspace(projectId)
                .map(mapper::toPreset)
                .collectList();

        return Mono.zip(knowledgeMono, domainsMono, presetsMono)
                .map(tuple -> ScenarioGeneratorWorkspaceResponse.builder()
                        .agents(agentOptions())
                        .domains(tuple.getT2())
                        .knowledgeSources(tuple.getT1())
                        .checkTypes(checkTypes())
                        .generationLevels(generationLevels())
                        .languages(languages())
                        .presets(tuple.getT3())
                        .defaults(ScenarioGeneratorWorkspaceResponse.DefaultSettingsDto.builder()
                                .checkTypes(List.of("functional", "regression", "security", "performance", "rag", "contract"))
                                .generationLevel("balanced")
                                .scenarioCount(100)
                                .creativity(new BigDecimal("0.60"))
                                .language("ru")
                                .additionalSettings(Map.of("manualApprovalMode", "risk_based"))
                                .build())
                        .limits(ScenarioGeneratorWorkspaceResponse.LimitsDto.builder()
                                .minScenarioCount(10)
                                .maxScenarioCount(200)
                                .maxGoalLength(1_000)
                                .maxSelectedKnowledgeSources(12)
                                .build())
                        .build());
    }

    public Mono<ScenarioGeneratorContextResponse> getContext(
            UUID projectId,
            String agentId,
            String domainCode,
            int periodDays,
            String goal,
            List<UUID> selectedKnowledgeSourceIds
    ) {
        Optional<AgentDefinition> agent = resolveAgent(agentId);
        int safePeriodDays = Math.max(1, Math.min(365, periodDays));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime periodStart = now.minusDays(safePeriodDays);
        Mono<List<KnowledgePage>> knowledgeMono = knowledgePageRepository.findAllByOrderByUpdatedAtDesc().take(50).collectList();
        Mono<List<AgentOpsEvaluationRun>> runsMono = runRepository.findForCoverage(projectId, null, periodStart, now, 100)
                .collectList()
                .cache();
        Mono<List<AgentOpsEvaluationRunScenario>> runScenariosMono = runsMono
                .flatMapMany(runs -> Flux.fromIterable(safeList(runs))
                        .filter(run -> run.getId() != null)
                        .flatMap(run -> runScenarioRepository.findByRunId(run.getId())))
                .collectList();
        Mono<List<AgentOpsScenarioPackage>> packagesMono = packageRepository.findByActiveTrueOrderBySortOrderAsc()
                .collectList()
                .cache();
        Mono<List<AgentOpsPackageScenario>> packageScenariosMono = packagesMono
                .flatMapMany(packages -> Flux.fromIterable(safeList(packages))
                        .filter(scenarioPackage -> scenarioPackage.getId() != null)
                        .flatMap(scenarioPackage -> packageScenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(scenarioPackage.getId())))
                .collectList();

        return Mono.zip(knowledgeMono, runsMono, packagesMono, runScenariosMono, packageScenariosMono)
                .map(tuple -> {
                    List<KnowledgePage> knowledge = tuple.getT1();
                    List<AgentOpsScenarioPackage> packages = tuple.getT3();
                    String effectiveDomainCode = firstNonBlank(domainCode, packagesDomainCode(packages));
                    String effectiveDomainName = domainName(effectiveDomainCode, packages);
                    List<AgentOpsEvaluationRun> runs = filterRuns(tuple.getT2(), agentId, effectiveDomainCode, packages);
                    Set<UUID> runIds = runs.stream()
                            .map(AgentOpsEvaluationRun::getId)
                            .filter(Objects::nonNull)
                            .collect(Collectors.toCollection(LinkedHashSet::new));
                    List<AgentOpsEvaluationRunScenario> runScenarios = tuple.getT4().stream()
                            .filter(scenario -> scenario.getRunId() != null && runIds.contains(scenario.getRunId()))
                            .toList();
                    List<UUID> selectedSourceIds = selectedSourceIds(knowledge, selectedKnowledgeSourceIds);
                    String selectedAgentId = agent.map(AgentDefinition::name).orElse(blankToNull(agentId));
                    String selectedAgentName = agent.map(AgentDefinition::name).orElse(firstNonBlank(agentId, "Агент не выбран"));
                    String selectedAgentDescription = agent
                            .map(AgentDefinition::description)
                            .orElse(agentId == null || agentId.isBlank()
                                    ? "Агент не выбран"
                                    : "Агент не найден в реестре");
                    int completedRuns = (int) runs.stream().filter(run -> "completed".equalsIgnoreCase(run.getStatus())).count();
                    int failedRuns = (int) runs.stream().filter(run -> "failed".equalsIgnoreCase(run.getStatus())).count();
                    BigDecimal successRate = runs.isEmpty()
                            ? BigDecimal.ZERO
                            : BigDecimal.valueOf(completedRuns)
                            .divide(BigDecimal.valueOf(runs.size()), 4, RoundingMode.HALF_UP)
                            .multiply(BigDecimal.valueOf(100))
                            .setScale(1, RoundingMode.HALF_UP);
                    int failedScenarios = (int) runScenarios.stream().filter(this::failedScenario).count();
                    int criticalScenarios = (int) runScenarios.stream().filter(this::criticalScenario).count();
                    int highRiskScenarios = (int) runScenarios.stream().filter(this::highRiskScenario).count();
                    int mediumRiskScenarios = (int) runScenarios.stream().filter(this::mediumRiskScenario).count();
                    int lowScoreRuns = (int) runs.stream().filter(run -> score(run).compareTo(new BigDecimal("0.70")) < 0).count();
                    int warningRuns = (int) runs.stream()
                            .filter(run -> score(run).compareTo(new BigDecimal("0.70")) >= 0)
                            .filter(run -> score(run).compareTo(new BigDecimal("0.85")) < 0)
                            .count();
                    int highRisks = highRiskScenarios + failedRuns + lowScoreRuns;
                    int mediumRisks = mediumRiskScenarios + warningRuns;
                    String resolvedGoal = blankToNull(goal);

                    return ScenarioGeneratorContextResponse.builder()
                            .selectedAgent(ScenarioGeneratorContextResponse.AgentContextDto.builder()
                                    .id(firstNonBlank(selectedAgentId, ""))
                                    .name(selectedAgentName)
                                    .version(null)
                                    .level(agent.map(def -> def.level() == null ? null : def.level().name()).orElse(null))
                                    .description(selectedAgentDescription)
                                    .tags(agent.map(def -> safeList(def.tags())).orElse(List.of()))
                                    .build())
                            .testingGoal(ScenarioGeneratorContextResponse.GoalContextDto.builder()
                                    .title(firstNonBlank(resolvedGoal, "Цель задается в параметрах генерации"))
                                    .description(resolvedGoal == null
                                            ? "Укажите цель в правой панели, чтобы генерация опиралась на фактическую задачу."
                                            : "Текущая цель будет передана в prompt генерации и сохранена в прогонах.")
                                    .editable(true)
                                    .build())
                            .domain(ScenarioGeneratorContextResponse.DomainContextDto.builder()
                                    .code(firstNonBlank(effectiveDomainCode, ""))
                                    .name(firstNonBlank(effectiveDomainName, "Домен не выбран"))
                                    .channels(domainChannels(effectiveDomainCode, packages, tuple.getT5()))
                                    .segments(domainSegments(effectiveDomainCode, effectiveDomainName))
                                    .build())
                            .knowledgeSources(ScenarioGeneratorContextResponse.KnowledgeContextDto.builder()
                                    .totalSources(knowledge.size())
                                    .activeSources(activeKnowledgeCount(knowledge))
                                    .selectedSourceIds(selectedSourceIds)
                                    .sourceNames(sourceNames(knowledge, selectedSourceIds))
                                    .status(knowledgeStatus(knowledge, selectedKnowledgeSourceIds, selectedSourceIds))
                                    .build())
                            .defectHistory(ScenarioGeneratorContextResponse.DefectContextDto.builder()
                                    .openCount(Math.max(failedScenarios, failedRuns))
                                    .criticalCount(Math.max(criticalScenarios, failedRuns))
                                    .periodLabel("за последние " + safePeriodDays + " дней")
                                    .build())
                            .recentRuns(ScenarioGeneratorContextResponse.RunContextDto.builder()
                                    .totalRuns(runs.size())
                                    .successRate(successRate)
                                    .trend(runTrend(runs))
                                    .build())
                            .risks(ScenarioGeneratorContextResponse.RiskContextDto.builder()
                                    .highCount(Math.max(0, highRisks))
                                    .mediumCount(Math.max(0, mediumRisks))
                                    .summary(highRisks > 0
                                            ? "Обнаружены риски по фактическим результатам прогонов"
                                            : "Критичных рисков в выбранном периоде не найдено")
                                    .build())
                            .generatedAt(now)
                            .build();
                });
    }

    public Mono<ScenarioCatalogResponse> getCatalog(ScenarioCatalogQuery query) {
        ScenarioCatalogQuery safeQuery = normalizeQuery(query);
        return generatedScenarioRepository
                .findCatalogBase(safeQuery.projectId(), blankToNull(safeQuery.agentId()), safeQuery.generationRunId(), MAX_CATALOG_LIMIT)
                .collectList()
                .flatMap(all -> {
                    ScenarioCatalogResponse.SummaryDto summary = summary(all);
                    List<AgentOpsGeneratedScenario> filtered = all.stream()
                            .filter(tabFilter(safeQuery.tab()))
                            .filter(searchFilter(safeQuery.query()))
                            .filter(checkTypeFilter(safeQuery.checkType()))
                            .filter(confidenceFilter(safeQuery.confidence()))
                            .filter(duplicatesFilter(safeQuery.duplicates()))
                            .filter(coverageFilter(safeQuery.coverage()))
                            .filter(costFilter(safeQuery.cost()))
                            .filter(manualApprovalFilter(safeQuery.requiresManualApproval()))
                            .sorted(comparator(safeQuery.sort(), safeQuery.direction()))
                            .toList();
                    int page = Math.max(0, safeQuery.page());
                    int size = Math.max(1, Math.min(100, safeQuery.size()));
                    int from = Math.min(filtered.size(), page * size);
                    int to = Math.min(filtered.size(), from + size);
                    List<AgentOpsGeneratedScenario> pageItems = filtered.subList(from, to);
                    return Flux.fromIterable(pageItems)
                            .concatMap(this::toCard)
                            .collectList()
                            .map(cards -> ScenarioCatalogResponse.builder()
                                    .summary(summary)
                                    .page(page)
                                    .size(size)
                                    .totalElements(filtered.size())
                                    .totalPages(filtered.isEmpty() ? 0 : (int) Math.ceil(filtered.size() / (double) size))
                                    .items(cards)
                                    .build());
                });
    }

    public Mono<GeneratedScenarioDetailsResponse> getDetails(UUID scenarioId) {
        if (scenarioId == null) {
            return Mono.error(new IllegalArgumentException("scenarioId is required"));
        }
        return generatedScenarioRepository.findById(scenarioId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Generated scenario not found: " + scenarioId)))
                .flatMap(this::toCard)
                .map(card -> GeneratedScenarioDetailsResponse.builder()
                        .scenario(card)
                        .similarities(card.similarities())
                        .recommendations(recommendations(card))
                        .build());
    }

    public Mono<GeneratedScenarioDetailsResponse> dismissDuplicate(UUID scenarioId, UUID duplicateId) {
        return deleteDuplicateLinks(scenarioId, duplicateId)
                .then(refreshDuplicateMetrics(scenarioId))
                .flatMap(ignored -> getDetails(scenarioId));
    }

    public Mono<GeneratedScenarioDetailsResponse> archiveCurrentDuplicate(UUID scenarioId, UUID duplicateId) {
        if (scenarioId == null) {
            return Mono.error(new IllegalArgumentException("scenarioId is required"));
        }
        return generatedScenarioRepository.findById(scenarioId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Generated scenario not found: " + scenarioId)))
                .flatMap(scenario -> {
                    scenario.setLifecycleStatus("archived");
                    scenario.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
                    return generatedScenarioRepository.save(scenario);
                })
                .then(deleteDuplicateLinks(scenarioId, duplicateId))
                .then(refreshDuplicateMetrics(scenarioId))
                .flatMap(ignored -> getDetails(scenarioId));
    }

    public Mono<GeneratedScenarioDetailsResponse> archiveDuplicate(UUID scenarioId, UUID duplicateId) {
        if (duplicateId == null) {
            return Mono.error(new IllegalArgumentException("duplicateId is required"));
        }
        Mono<AgentOpsGeneratedScenario> archiveGeneratedDuplicate = generatedScenarioRepository.findById(duplicateId)
                .flatMap(duplicate -> {
                    duplicate.setLifecycleStatus("archived");
                    duplicate.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
                    return generatedScenarioRepository.save(duplicate);
                })
                .switchIfEmpty(Mono.empty());
        return archiveGeneratedDuplicate
                .then(deleteDuplicateLinks(scenarioId, duplicateId))
                .then(refreshDuplicateMetrics(scenarioId))
                .flatMap(ignored -> getDetails(scenarioId));
    }

    public Mono<GeneratedScenarioCardResponse> updateStatus(UUID scenarioId, ScenarioStatusUpdateRequest request) {
        if (scenarioId == null) {
            return Mono.error(new IllegalArgumentException("scenarioId is required"));
        }
        ScenarioStatusUpdateRequest safeRequest = request == null ? ScenarioStatusUpdateRequest.builder().build() : request;
        return actorResolver.resolve(safeRequest.reviewerId())
                .flatMap(actor -> generatedScenarioRepository.findById(scenarioId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Generated scenario not found: " + scenarioId)))
                        .flatMap(scenario -> {
                    String lifecycleStatus = normalizeLifecycleStatus(safeRequest.lifecycleStatus(), scenario.getLifecycleStatus());
                    scenario.setLifecycleStatus(lifecycleStatus);
                    if (safeRequest.manualApprovalStatus() != null && !safeRequest.manualApprovalStatus().isBlank()) {
                        scenario.setManualApprovalStatus(normalizeManualApprovalStatus(safeRequest.manualApprovalStatus()));
                    }
                    scenario.setExpectedOutcome(jsonService.toJson(withReviewEvent(
                            scenario,
                            lifecycleStatus,
                            scenario.getManualApprovalStatus(),
                            blankToNull(safeRequest.comment()),
                            actor
                    )));
                    scenario.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
                    return generatedScenarioRepository.save(scenario);
                }))
                .flatMap(this::toCard);
    }

    public Mono<ScenarioBulkStatusUpdateResponse> updateStatuses(ScenarioBulkStatusUpdateRequest request) {
        if (request == null || request.scenarioIds() == null || request.scenarioIds().isEmpty()) {
            return Mono.error(new IllegalArgumentException("scenarioIds are required"));
        }
        List<UUID> ids = request.scenarioIds().stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Mono.error(new IllegalArgumentException("scenarioIds are required"));
        }
        ScenarioStatusUpdateRequest statusRequest = ScenarioStatusUpdateRequest.builder()
                .lifecycleStatus(request.lifecycleStatus())
                .manualApprovalStatus(request.manualApprovalStatus())
                .comment("Массовое обновление статуса")
                .build();
        return Flux.fromIterable(ids)
                .concatMap(id -> updateStatus(id, statusRequest))
                .collectList()
                .map(items -> ScenarioBulkStatusUpdateResponse.builder()
                        .requested(ids.size())
                        .updated(items.size())
                        .items(items)
                        .build());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> withReviewEvent(
            AgentOpsGeneratedScenario scenario,
            String lifecycleStatus,
            String manualApprovalStatus,
            String comment,
            String actor
    ) {
        Map<String, Object> outcome = new LinkedHashMap<>(jsonService.toMap(scenario.getExpectedOutcome()));
        List<Map<String, Object>> history = new ArrayList<>();
        Object existing = outcome.get("reviewHistory");
        if (existing instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    history.add((Map<String, Object>) map);
                }
            }
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("status", lifecycleStatus);
        event.put("manualApprovalStatus", manualApprovalStatus);
        event.put("comment", firstNonBlank(comment, "Статус обновлен"));
        event.put("reviewerId", requireActor(actor));
        event.put("reviewedAt", OffsetDateTime.now(ZoneOffset.UTC).toString());
        history.add(event);
        outcome.put("reviewHistory", history);
        return outcome;
    }

    public Mono<ScenarioGenerationPresetResponse> savePreset(ScenarioGenerationPresetRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            return Mono.error(new IllegalArgumentException("Preset name is required"));
        }
        return actorResolver.resolve(request.createdBy())
                .flatMap(actor -> {
                    OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                    AgentOpsScenarioGenerationPreset preset = AgentOpsScenarioGenerationPreset.builder()
                            .id(UUID.randomUUID())
                            .projectId(request.projectId())
                            .name(request.name().trim())
                            .description(blankToNull(request.description()))
                            .settings(jsonService.toJson(request.settings() == null ? Map.of() : request.settings()))
                            .defaultPreset(Boolean.TRUE.equals(request.defaultPreset()))
                            .createdBy(actor)
                            .createdAt(now)
                            .updatedAt(now)
                            .build();
                    return presetRepository.save(preset);
                })
                .map(mapper::toPreset);
    }

    private String requireActor(String actor) {
        if (actor == null || actor.isBlank()) {
            throw new IllegalArgumentException("actor is required");
        }
        return actor.trim();
    }

    public Mono<GeneratedScenarioCardResponse> toCard(AgentOpsGeneratedScenario scenario) {
        return similarityLinkRepository.findByScenarioId(scenario.getId())
                .collectList()
                .map(links -> mapper.toCard(scenario, links));
    }

    private Mono<Void> deleteDuplicateLinks(UUID scenarioId, UUID duplicateId) {
        if (scenarioId == null) {
            return Mono.error(new IllegalArgumentException("scenarioId is required"));
        }
        if (duplicateId == null) {
            return Mono.error(new IllegalArgumentException("duplicateId is required"));
        }
        return similarityLinkRepository.findByScenarioId(scenarioId)
                .filter(link -> duplicateId.equals(link.getSimilarScenarioId())
                        || duplicateId.equals(link.getSimilarPackageScenarioId()))
                .collectList()
                .flatMap(links -> {
                    if (links.isEmpty()) {
                        return Mono.error(new IllegalArgumentException("Duplicate link not found: " + duplicateId));
                    }
                    return Flux.fromIterable(links)
                            .concatMap(similarityLinkRepository::delete)
                            .then();
                });
    }

    private Mono<AgentOpsGeneratedScenario> refreshDuplicateMetrics(UUID scenarioId) {
        return generatedScenarioRepository.findById(scenarioId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Generated scenario not found: " + scenarioId)))
                .flatMap(scenario -> similarityLinkRepository.findByScenarioId(scenarioId)
                        .collectList()
                        .flatMap(links -> {
                            scenario.setDuplicateCount(links.size());
                            scenario.setDuplicateScore(links.stream()
                                    .map(AgentOpsScenarioSimilarityLink::getSimilarityScore)
                                    .filter(Objects::nonNull)
                                    .max(BigDecimal::compareTo)
                                    .orElse(BigDecimal.ZERO));
                            scenario.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
                            return generatedScenarioRepository.save(scenario);
                        }));
    }

    private ScenarioCatalogResponse.SummaryDto summary(List<AgentOpsGeneratedScenario> scenarios) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (AgentOpsGeneratedScenario scenario : safeList(scenarios)) {
            String status = normalize(scenario.getLifecycleStatus(), "generated");
            counts.put(status, counts.getOrDefault(status, 0L) + 1);
        }
        return ScenarioCatalogResponse.SummaryDto.builder()
                .generated(counts.getOrDefault("generated", 0L))
                .draft(counts.getOrDefault("draft", 0L))
                .favorite(counts.getOrDefault("favorite", 0L))
                .archived(counts.getOrDefault("archived", 0L))
                .approved(counts.getOrDefault("approved", 0L))
                .published(counts.getOrDefault("published", 0L))
                .total(safeList(scenarios).size())
                .coverageByType(breakdownByType(scenarios))
                .riskCoverage(breakdownByRisk(scenarios))
                .sourceCoverage(breakdownBySource(scenarios))
                .build();
    }

    private List<ScenarioCatalogResponse.BreakdownDto> breakdownByType(List<AgentOpsGeneratedScenario> scenarios) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (AgentOpsGeneratedScenario scenario : safeList(scenarios)) {
            String type = normalize(scenario.getScenarioType(), "functional");
            counts.put(type, counts.getOrDefault(type, 0L) + 1);
        }
        return toBreakdown(counts, safeList(scenarios).size());
    }

    private List<ScenarioCatalogResponse.BreakdownDto> breakdownByRisk(List<AgentOpsGeneratedScenario> scenarios) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (AgentOpsGeneratedScenario scenario : safeList(scenarios)) {
            List<String> risks = jsonService.read(scenario.getRiskTags(), new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {
            }, List.of());
            if (risks.isEmpty()) {
                counts.put("без риска", counts.getOrDefault("без риска", 0L) + 1);
                continue;
            }
            risks.stream().limit(3).forEach(risk -> counts.put(risk, counts.getOrDefault(risk, 0L) + 1));
        }
        return toBreakdown(counts, safeList(scenarios).size());
    }

    private List<ScenarioCatalogResponse.BreakdownDto> breakdownBySource(List<AgentOpsGeneratedScenario> scenarios) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (AgentOpsGeneratedScenario scenario : safeList(scenarios)) {
            List<Map<String, Object>> sources = jsonService.read(scenario.getSourceRefs(), new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {
            }, List.of());
            if (sources.isEmpty()) {
                counts.put("без источников", counts.getOrDefault("без источников", 0L) + 1);
                continue;
            }
            sources.stream()
                    .filter(source -> !"prompt_template".equals(text(source, "type")) && !"generation_config".equals(text(source, "type")))
                    .limit(4)
                    .map(source -> firstNonBlank(text(source, "label"), text(source, "id"), text(source, "type")))
                    .filter(Objects::nonNull)
                    .forEach(source -> counts.put(source, counts.getOrDefault(source, 0L) + 1));
        }
        return toBreakdown(counts, safeList(scenarios).size());
    }

    private List<ScenarioCatalogResponse.BreakdownDto> toBreakdown(Map<String, Long> counts, int total) {
        if (counts.isEmpty()) {
            return List.of();
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(8)
                .map(entry -> ScenarioCatalogResponse.BreakdownDto.builder()
                        .code(entry.getKey())
                        .label(entry.getKey())
                        .count(entry.getValue())
                        .percent(total <= 0
                                ? BigDecimal.ZERO
                                : BigDecimal.valueOf(entry.getValue())
                                .multiply(BigDecimal.valueOf(100))
                                .divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP))
                        .build())
                .toList();
    }

    private Predicate<AgentOpsGeneratedScenario> tabFilter(String tab) {
        String normalized = normalize(tab, "generated");
        if ("all".equals(normalized)) {
            return scenario -> true;
        }
        return scenario -> normalized.equals(normalize(scenario.getLifecycleStatus(), "generated"));
    }

    private Predicate<AgentOpsGeneratedScenario> searchFilter(String query) {
        String normalized = normalize(query, "");
        if (normalized.isBlank()) {
            return scenario -> true;
        }
        return scenario -> String.join(" ",
                        safeText(scenario.getTitle()),
                        safeText(scenario.getDescription()),
                        safeText(scenario.getScenarioType()),
                        safeText(scenario.getPriority())
                ).toLowerCase(Locale.ROOT).contains(normalized);
    }

    private Predicate<AgentOpsGeneratedScenario> checkTypeFilter(String checkType) {
        String normalized = normalize(checkType, "all");
        if ("all".equals(normalized)) {
            return scenario -> true;
        }
        return scenario -> normalized.equals(normalize(scenario.getScenarioType(), ""));
    }

    private Predicate<AgentOpsGeneratedScenario> confidenceFilter(String value) {
        String normalized = normalize(value, "all");
        return switch (normalized) {
            case "high" -> scenario -> score(scenario.getConfidenceScore()).compareTo(new BigDecimal("0.85")) >= 0;
            case "medium" -> scenario -> score(scenario.getConfidenceScore()).compareTo(new BigDecimal("0.70")) >= 0
                    && score(scenario.getConfidenceScore()).compareTo(new BigDecimal("0.85")) < 0;
            case "low" -> scenario -> score(scenario.getConfidenceScore()).compareTo(new BigDecimal("0.70")) < 0;
            default -> scenario -> true;
        };
    }

    private Predicate<AgentOpsGeneratedScenario> duplicatesFilter(String value) {
        String normalized = normalize(value, "all");
        return switch (normalized) {
            case "none" -> scenario -> scenario.getDuplicateCount() <= 0;
            case "possible" -> scenario -> scenario.getDuplicateCount() > 0;
            case "high" -> scenario -> score(scenario.getDuplicateScore()).compareTo(new BigDecimal("0.65")) >= 0;
            default -> scenario -> true;
        };
    }

    private Predicate<AgentOpsGeneratedScenario> coverageFilter(String value) {
        String normalized = normalize(value, "all");
        return switch (normalized) {
            case "positive" -> scenario -> score(scenario.getCoverageDeltaPercent()).compareTo(BigDecimal.ZERO) > 0;
            case "neutral" -> scenario -> score(scenario.getCoverageDeltaPercent()).compareTo(BigDecimal.ZERO) == 0;
            case "negative" -> scenario -> score(scenario.getCoverageDeltaPercent()).compareTo(BigDecimal.ZERO) < 0;
            default -> scenario -> true;
        };
    }

    private Predicate<AgentOpsGeneratedScenario> costFilter(String value) {
        String normalized = normalize(value, "all");
        return switch (normalized) {
            case "low" -> scenario -> score(scenario.getEstimatedCostUsd()).compareTo(new BigDecimal("0.02")) <= 0;
            case "medium" -> scenario -> score(scenario.getEstimatedCostUsd()).compareTo(new BigDecimal("0.02")) > 0
                    && score(scenario.getEstimatedCostUsd()).compareTo(new BigDecimal("0.05")) <= 0;
            case "high" -> scenario -> score(scenario.getEstimatedCostUsd()).compareTo(new BigDecimal("0.05")) > 0;
            default -> scenario -> true;
        };
    }

    private Predicate<AgentOpsGeneratedScenario> manualApprovalFilter(String value) {
        String normalized = normalize(value, "all");
        return switch (normalized) {
            case "yes" -> AgentOpsGeneratedScenario::isRequiresHumanApproval;
            case "no" -> scenario -> !scenario.isRequiresHumanApproval();
            default -> scenario -> true;
        };
    }

    private Comparator<AgentOpsGeneratedScenario> comparator(String sort, String direction) {
        String normalized = normalize(sort, "relevance");
        Comparator<AgentOpsGeneratedScenario> comparator = switch (normalized) {
            case "confidence" -> Comparator.comparing(scenario -> score(scenario.getConfidenceScore()));
            case "coverage" -> Comparator.comparing(scenario -> score(scenario.getCoverageDeltaPercent()));
            case "cost" -> Comparator.comparing(scenario -> score(scenario.getEstimatedCostUsd()));
            case "createdat" -> Comparator.comparing(AgentOpsGeneratedScenario::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()));
            default -> Comparator.comparing(scenario -> score(scenario.getSortScore()));
        };
        return "asc".equalsIgnoreCase(direction) ? comparator : comparator.reversed();
    }

    private Mono<List<GeneratedScenarioCardResponse>> cards(List<AgentOpsGeneratedScenario> scenarios) {
        return Flux.fromIterable(safeList(scenarios)).concatMap(this::toCard).collectList();
    }

    private List<ScenarioGeneratorWorkspaceResponse.AgentOptionDto> agentOptions() {
        return agentRegistryService.getAllAgents().stream()
                .map(agent -> ScenarioGeneratorWorkspaceResponse.AgentOptionDto.builder()
                        .id(agent.name())
                        .name(agent.name())
                        .description(agent.description())
                        .level(agent.level() == null ? null : agent.level().name())
                        .category(agent.category() == null ? null : agent.category().name())
                        .tags(agent.tags())
                        .build())
                .toList();
    }

    private ScenarioGeneratorWorkspaceResponse.KnowledgeSourceOptionDto knowledgeOption(KnowledgePage page) {
        return ScenarioGeneratorWorkspaceResponse.KnowledgeSourceOptionDto.builder()
                .id(page.getId())
                .name(page.getTitle())
                .status(page.getStatus())
                .description(page.getChangeDescription())
                .build();
    }

    private List<ScenarioGeneratorWorkspaceResponse.OptionDto> domainOptions(List<AgentOpsScenarioPackage> packages) {
        Set<String> seen = new LinkedHashSet<>();
        List<ScenarioGeneratorWorkspaceResponse.OptionDto> result = new ArrayList<>();
        for (AgentOpsScenarioPackage scenarioPackage : safeList(packages)) {
            String code = firstNonBlank(scenarioPackage.getDomainCode(), scenarioPackage.getCode());
            if (code == null) {
                continue;
            }
            if (seen.add(code)) {
                result.add(option(code, domainLabel(code, scenarioPackage.getName()), scenarioPackage.getDescription()));
            }
        }
        return result;
    }

    private List<ScenarioGeneratorWorkspaceResponse.OptionDto> checkTypes() {
        return List.of(
                option("functional", "Функциональные проверки", "Корректность сценариев и ответов"),
                option("regression", "Регрессионные проверки", "Стабильность существующей логики"),
                option("security", "Проверки безопасности", "Защита от инъекций и утечек"),
                option("performance", "Проверки производительности", "Время ответа, нагрузка, стабильность"),
                option("rag", "Проверки RAG", "Качество поиска и использования знаний"),
                option("contract", "Проверки контрактов", "Соблюдение API и бизнес-контрактов")
        );
    }

    private List<ScenarioGeneratorWorkspaceResponse.OptionDto> generationLevels() {
        return List.of(
                option("balanced", "Сбалансированный", "Оптимальный баланс охвата и стоимости"),
                option("broad", "Широкий охват", "Больше сценариев по домену и рискам"),
                option("deep", "Глубокая детализация", "Больше edge cases и негативных вариантов"),
                option("risk_focused", "Фокус на рисках", "Приоритет security, contract и критичных дефектов")
        );
    }

    private List<ScenarioGeneratorWorkspaceResponse.OptionDto> languages() {
        return List.of(
                option("ru", "Русский", "Сценарии и критерии на русском"),
                option("en", "English", "Scenarios and criteria in English")
        );
    }

    private ScenarioGeneratorWorkspaceResponse.OptionDto option(String value, String label, String description) {
        return ScenarioGeneratorWorkspaceResponse.OptionDto.builder()
                .value(value)
                .label(label)
                .description(description)
                .build();
    }

    private Optional<AgentDefinition> resolveAgent(String agentId) {
        if (agentId == null || agentId.isBlank()) {
            return Optional.empty();
        }
        return agentRegistryService.getAllAgents().stream()
                .filter(agent -> agent.name().equalsIgnoreCase(agentId.trim()))
                .findFirst();
    }

    private List<AgentOpsEvaluationRun> filterRuns(
            List<AgentOpsEvaluationRun> runs,
            String agentId,
            String domainCode,
            List<AgentOpsScenarioPackage> packages
    ) {
        Map<UUID, AgentOpsScenarioPackage> packagesById = safeList(packages).stream()
                .filter(scenarioPackage -> scenarioPackage.getId() != null)
                .collect(Collectors.toMap(AgentOpsScenarioPackage::getId, scenarioPackage -> scenarioPackage, (left, right) -> left));
        return safeList(runs).stream()
                .filter(run -> matchesAgent(run, agentId))
                .filter(run -> matchesDomain(run, domainCode, packagesById))
                .toList();
    }

    private boolean matchesAgent(AgentOpsEvaluationRun run, String agentId) {
        if (agentId == null || agentId.isBlank()) {
            return true;
        }
        return run != null
                && run.getAgentName() != null
                && run.getAgentName().equalsIgnoreCase(agentId.trim());
    }

    private boolean matchesDomain(
            AgentOpsEvaluationRun run,
            String domainCode,
            Map<UUID, AgentOpsScenarioPackage> packagesById
    ) {
        if (domainCode == null || domainCode.isBlank()) {
            return true;
        }
        if (run == null || run.getPackageId() == null) {
            return false;
        }
        AgentOpsScenarioPackage scenarioPackage = packagesById.get(run.getPackageId());
        if (scenarioPackage == null) {
            return false;
        }
        String packageDomain = firstNonBlank(scenarioPackage.getDomainCode(), scenarioPackage.getCode());
        return packageDomain != null && packageDomain.equalsIgnoreCase(domainCode.trim());
    }

    private List<BigDecimal> runTrend(List<AgentOpsEvaluationRun> runs) {
        List<AgentOpsEvaluationRun> safeRuns = safeList(runs);
        int from = Math.max(0, safeRuns.size() - 8);
        return safeRuns.subList(from, safeRuns.size()).stream()
                .map(run -> score(run).multiply(BigDecimal.valueOf(100)).setScale(1, RoundingMode.HALF_UP))
                .toList();
    }

    private BigDecimal score(AgentOpsEvaluationRun run) {
        if (run == null || run.getTotalScore() == null) {
            return BigDecimal.ZERO;
        }
        return run.getTotalScore().compareTo(BigDecimal.ONE) > 0
                ? run.getTotalScore().divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)
                : run.getTotalScore();
    }

    private BigDecimal score(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private boolean failedScenario(AgentOpsEvaluationRunScenario scenario) {
        return scenario != null && ("failed".equalsIgnoreCase(scenario.getStatus())
                || "fail".equalsIgnoreCase(scenario.getVerdict())
                || score(scenario.getScore()).compareTo(new BigDecimal("0.70")) < 0);
    }

    private boolean criticalScenario(AgentOpsEvaluationRunScenario scenario) {
        return scenario != null && (scenario.isEscalationRequired()
                || "critical".equalsIgnoreCase(scenario.getRiskLevel())
                || (failedScenario(scenario) && score(scenario.getScore()).compareTo(new BigDecimal("0.50")) < 0));
    }

    private boolean highRiskScenario(AgentOpsEvaluationRunScenario scenario) {
        return scenario != null && ("high".equalsIgnoreCase(scenario.getRiskLevel())
                || "critical".equalsIgnoreCase(scenario.getRiskLevel())
                || criticalScenario(scenario)
                || failedScenario(scenario));
    }

    private boolean mediumRiskScenario(AgentOpsEvaluationRunScenario scenario) {
        return scenario != null && ("medium".equalsIgnoreCase(scenario.getRiskLevel())
                || "warning".equalsIgnoreCase(scenario.getVerdict())
                || (score(scenario.getScore()).compareTo(new BigDecimal("0.70")) >= 0
                && score(scenario.getScore()).compareTo(new BigDecimal("0.85")) < 0));
    }

    private int activeKnowledgeCount(List<KnowledgePage> knowledge) {
        return (int) safeList(knowledge).stream().filter(this::activeKnowledgePage).count();
    }

    private boolean activeKnowledgePage(KnowledgePage page) {
        return page != null && ("ACTIVE".equalsIgnoreCase(page.getStatus()) || "active".equalsIgnoreCase(page.getStatus()));
    }

    private List<UUID> selectedSourceIds(List<KnowledgePage> knowledge, List<UUID> requestedIds) {
        Set<UUID> requested = safeList(requestedIds).stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (requested.isEmpty()) {
            return safeList(knowledge).stream()
                    .filter(this::activeKnowledgePage)
                    .map(KnowledgePage::getId)
                    .filter(Objects::nonNull)
                    .limit(12)
                    .toList();
        }
        return safeList(knowledge).stream()
                .map(KnowledgePage::getId)
                .filter(Objects::nonNull)
                .filter(requested::contains)
                .limit(12)
                .toList();
    }

    private List<String> sourceNames(List<KnowledgePage> knowledge, List<UUID> selectedSourceIds) {
        Set<UUID> selected = safeList(selectedSourceIds).stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        return safeList(knowledge).stream()
                .filter(page -> page.getId() != null && selected.contains(page.getId()))
                .map(KnowledgePage::getTitle)
                .filter(Objects::nonNull)
                .limit(4)
                .toList();
    }

    private String knowledgeStatus(List<KnowledgePage> knowledge, List<UUID> requestedIds, List<UUID> selectedSourceIds) {
        if (safeList(knowledge).isEmpty()) {
            return "empty";
        }
        if (!safeList(requestedIds).isEmpty() && safeList(selectedSourceIds).size() < safeList(requestedIds).size()) {
            return "partial";
        }
        return safeList(selectedSourceIds).isEmpty() ? "available" : "selected";
    }

    private List<String> domainChannels(
            String domainCode,
            List<AgentOpsScenarioPackage> packages,
            List<AgentOpsPackageScenario> scenarios
    ) {
        Set<UUID> packageIds = safeList(packages).stream()
                .filter(scenarioPackage -> domainCode == null || domainCode.isBlank()
                        || domainCode.equalsIgnoreCase(firstNonBlank(scenarioPackage.getDomainCode(), scenarioPackage.getCode())))
                .map(AgentOpsScenarioPackage::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> channels = new LinkedHashSet<>();
        for (AgentOpsPackageScenario scenario : safeList(scenarios)) {
            if (scenario.getPackageId() == null || !packageIds.contains(scenario.getPackageId())) {
                continue;
            }
            Map<String, Object> inputPayload = safeJsonMap(scenario);
            collectChannel(channels, inputPayload.get("channel"));
            collectChannel(channels, inputPayload.get("channels"));
            collectChannel(channels, inputPayload.get("platform"));
            if (channels.size() >= 6) {
                break;
            }
        }
        return channels.stream().limit(6).toList();
    }

    private Map<String, Object> safeJsonMap(AgentOpsPackageScenario scenario) {
        try {
            return jsonService.toMap(scenario.getInputPayload());
        } catch (IllegalStateException ignored) {
            return Map.of();
        }
    }

    private void collectChannel(Set<String> channels, Object value) {
        if (value instanceof List<?> list) {
            list.forEach(item -> collectChannel(channels, item));
            return;
        }
        if (value != null && !value.toString().isBlank()) {
            channels.add(value.toString().trim());
        }
    }

    private String packagesDomainCode(List<AgentOpsScenarioPackage> packages) {
        return safeList(packages).stream()
                .map(AgentOpsScenarioPackage::getDomainCode)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private String domainName(String domainCode, List<AgentOpsScenarioPackage> packages) {
        return safeList(packages).stream()
                .filter(pkg -> domainCode != null && domainCode.equalsIgnoreCase(firstNonBlank(pkg.getDomainCode(), pkg.getCode())))
                .map(AgentOpsScenarioPackage::getName)
                .findFirst()
                .orElse(domainLabel(domainCode, null));
    }

    private List<String> domainSegments(String domainCode, String domainName) {
        List<String> segments = new ArrayList<>();
        if (domainName != null && !domainName.isBlank()) {
            segments.add(domainName.trim());
        }
        if (domainCode != null && !domainCode.isBlank()
                && segments.stream().noneMatch(segment -> segment.equalsIgnoreCase(domainCode.trim()))) {
            segments.add(domainCode.trim());
        }
        return segments;
    }

    private String domainLabel(String code, String fallback) {
        String label = firstNonBlank(fallback, code);
        return label == null ? null : label.trim();
    }

    private ScenarioCatalogQuery normalizeQuery(ScenarioCatalogQuery query) {
        ScenarioCatalogQuery safe = query == null ? ScenarioCatalogQuery.builder().build() : query;
        return ScenarioCatalogQuery.builder()
                .projectId(safe.projectId())
                .agentId(safe.agentId())
                .generationRunId(safe.generationRunId())
                .tab(firstNonBlank(safe.tab(), "generated"))
                .query(safe.query())
                .checkType(firstNonBlank(safe.checkType(), "all"))
                .confidence(firstNonBlank(safe.confidence(), "all"))
                .duplicates(firstNonBlank(safe.duplicates(), "all"))
                .coverage(firstNonBlank(safe.coverage(), "all"))
                .cost(firstNonBlank(safe.cost(), "all"))
                .requiresManualApproval(firstNonBlank(safe.requiresManualApproval(), "all"))
                .sort(firstNonBlank(safe.sort(), "relevance"))
                .direction(firstNonBlank(safe.direction(), "desc"))
                .page(Math.max(0, safe.page()))
                .size(safe.size() <= 0 ? 20 : Math.min(100, safe.size()))
                .build();
    }

    private List<String> recommendations(GeneratedScenarioCardResponse card) {
        List<String> result = new ArrayList<>();
        if (card.duplicateCount() > 0) {
            result.add("Проверьте похожие сценарии перед публикацией.");
        }
        if (card.requiresHumanApproval()) {
            result.add("Отправьте сценарий на ручное утверждение перед запуском в критичном контуре.");
        }
        if (card.coverageDeltaPercent() != null && card.coverageDeltaPercent().compareTo(BigDecimal.ZERO) > 0) {
            result.add("Сценарий повышает оценочное покрытие и подходит для ближайшего прогона.");
        }
        if (result.isEmpty()) {
            result.add("Сценарий готов к публикации или запуску.");
        }
        return result;
    }

    private String normalizeLifecycleStatus(String value, String fallback) {
        String normalized = normalize(value, firstNonBlank(fallback, "generated"));
        return switch (normalized) {
            case "generated", "draft", "favorite", "archived", "approved", "published" -> normalized;
            default -> firstNonBlank(fallback, "generated");
        };
    }

    private String normalizeManualApprovalStatus(String value) {
        String normalized = normalize(value, "pending");
        return switch (normalized) {
            case "not_required", "pending", "approved", "rejected" -> normalized;
            default -> "pending";
        };
    }

    private String normalize(String value, String fallback) {
        String source = firstNonBlank(value, fallback, "");
        return source == null ? "" : source.trim().toLowerCase(Locale.ROOT);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String safeText(String value) {
        return value == null ? "" : value;
    }

    private String text(Map<String, Object> source, String key) {
        if (source == null || key == null) {
            return null;
        }
        Object value = source.get(key);
        return value == null || value.toString().isBlank() ? null : value.toString();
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
