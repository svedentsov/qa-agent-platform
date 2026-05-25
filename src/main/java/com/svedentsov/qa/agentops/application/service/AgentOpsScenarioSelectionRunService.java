package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioSelectionRunRequest;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.GeneratedScenarioCardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioSelectionRunResponse;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsGeneratedScenario;
import com.svedentsov.qa.agentops.domain.scenariogenerator.repository.AgentOpsGeneratedScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsPackageScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsScenarioSelectionRunService {

    private final AgentOpsGeneratedScenarioRepository generatedScenarioRepository;
    private final AgentOpsScenarioPackageRepository packageRepository;
    private final AgentOpsPackageScenarioRepository packageScenarioRepository;
    private final AgentOpsScenarioCatalogService catalogService;
    private final SupportQualityService supportQualityService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<GeneratedScenarioCardResponse> publish(UUID scenarioId) {
        if (scenarioId == null) {
            return Mono.error(new IllegalArgumentException("scenarioId is required"));
        }
        return actorResolver.resolve(null)
                .flatMap(actor -> generatedScenarioRepository.findById(scenarioId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Generated scenario not found: " + scenarioId)))
                        .flatMap(scenario -> ensurePublishedPackage(scenario)
                                .flatMap(scenarioPackage -> createPackageScenario(scenarioPackage, scenario, actor)
                                        .flatMap(packageScenario -> {
                                            scenario.setPackageScenarioId(packageScenario.getId());
                                            scenario.setLifecycleStatus("published");
                                            if (scenario.isRequiresHumanApproval()
                                                    && !"approved".equalsIgnoreCase(scenario.getManualApprovalStatus())) {
                                                scenario.setManualApprovalStatus("approved");
                                            }
                                            scenario.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
                                            return generatedScenarioRepository.save(scenario);
                                        }))))
                .flatMap(catalogService::toCard);
    }

    public Mono<ScenarioSelectionRunResponse> runSelected(ScenarioSelectionRunRequest request) {
        ScenarioSelectionRunRequest safeRequest = request == null ? ScenarioSelectionRunRequest.builder().build() : request;
        if (safeRequest.scenarioIds() == null || safeRequest.scenarioIds().isEmpty()) {
            return Mono.error(new IllegalArgumentException("At least one scenario is required"));
        }
        return generatedScenarioRepository.findAllById(safeRequest.scenarioIds())
                .collectList()
                .filter(scenarios -> scenarios.size() == safeRequest.scenarioIds().size())
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Some generated scenarios were not found")))
                .flatMap(scenarios -> actorResolver.resolve(safeRequest.createdBy())
                        .flatMap(actor -> createRunPackage(scenarios, actor)
                                .flatMap(scenarioPackage -> Flux.fromIterable(scenarios)
                                        .index()
                                        .concatMap(indexed -> createPackageScenario(
                                                scenarioPackage,
                                                indexed.getT2(),
                                                actor,
                                                indexed.getT1().intValue() + 1
                                        ))
                                        .collectList()
                .flatMap(packageScenarios -> startRun(safeRequest, scenarios, scenarioPackage, packageScenarios, actor)))));
    }

    private Mono<ScenarioSelectionRunResponse> startRun(
            ScenarioSelectionRunRequest request,
            List<AgentOpsGeneratedScenario> generatedScenarios,
            AgentOpsScenarioPackage scenarioPackage,
            List<AgentOpsPackageScenario> packageScenarios,
            String actor
    ) {
        AgentOpsGeneratedScenario firstScenario = generatedScenarios.getFirst();
        String agentName = firstNonBlank(request.agentId(), firstScenario.getAgentName(), firstScenario.getAgentId());
        if (agentName == null) {
            return Mono.error(new IllegalArgumentException("Для запуска сценариев нужен агент"));
        }
        String language = firstNonBlank(request.language(), "ru");
        SupportQualityRunRequest runRequest = SupportQualityRunRequest.builder()
                .projectId(request.projectId() == null ? firstScenario.getProjectId() : request.projectId())
                .packageCode(scenarioPackage.getCode())
                .modelVersionId(request.modelVersionId())
                .environment(firstNonBlank(request.environment()))
                .agentName(agentName)
                .agentLevel(firstNonBlank(firstScenario.getAgentLevel()))
                .language(language)
                .modelName(firstNonBlank(request.modelName()))
                .temperature(request.temperature())
                .parallelism(1)
                .retryCount(0)
                .stopOnCriticalFailure(false)
                .runMode("generated_selection")
                .createdBy(actor)
                .build();
        return supportQualityService.startRun(runRequest)
                .map(run -> ScenarioSelectionRunResponse.builder()
                        .runId(run.runId())
                        .status(run.status())
                        .scorecardId(run.scorecardId())
                        .inspectorUrl("/agentops/run-inspector?runId=" + run.runId())
                        .dashboardUrl("/agentops/support-quality")
                        .scenarioCount(packageScenarios.size())
                        .build());
    }

    private Mono<AgentOpsScenarioPackage> ensurePublishedPackage(AgentOpsGeneratedScenario scenario) {
        String code = "generated-" + normalizeCode(firstNonBlank(scenario.getAgentId(), scenario.getAgentName(), "agent"));
        return packageRepository.findByCode(code)
                .switchIfEmpty(Mono.defer(() -> {
                    OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                    AgentOpsScenarioPackage scenarioPackage = AgentOpsScenarioPackage.builder()
                            .id(UUID.randomUUID())
                            .code(code)
                            .name("Сценарии генератора: " + firstNonBlank(scenario.getAgentName(), scenario.getAgentId(), "агент"))
                            .domainCode("generated")
                            .description("Опубликованные сценарии из генератора AgentOps")
                            .icon("sparkles")
                            .color("#4f46e5")
                            .scenarioCountCache(0)
                            .active(true)
                            .sortOrder(900)
                            .createdAt(now)
                            .updatedAt(now)
                            .build();
                    return packageRepository.save(scenarioPackage);
                }));
    }

    private Mono<AgentOpsScenarioPackage> createRunPackage(List<AgentOpsGeneratedScenario> scenarios, String actor) {
        AgentOpsGeneratedScenario first = scenarios.getFirst();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        AgentOpsScenarioPackage scenarioPackage = AgentOpsScenarioPackage.builder()
                .id(UUID.randomUUID())
                .code("generated-selection-" + UUID.randomUUID().toString().substring(0, 8))
                .name("Пакет выбранных сценариев " + now.toLocalDateTime())
                .domainCode("generated")
                .description("Пакет сформирован из выбранных сценариев генератора AgentOps для агента "
                        + firstNonBlank(first.getAgentName(), first.getAgentId(), "не указан"))
                .icon("play")
                .color("#4f46e5")
                .scenarioCountCache(scenarios.size())
                .active(true)
                .sortOrder(950)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return packageRepository.save(scenarioPackage);
    }

    private Mono<AgentOpsPackageScenario> createPackageScenario(
            AgentOpsScenarioPackage scenarioPackage,
            AgentOpsGeneratedScenario scenario,
            String actor
    ) {
        return packageScenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(scenarioPackage.getId())
                .count()
                .flatMap(count -> createPackageScenario(scenarioPackage, scenario, actor, Math.toIntExact(count) + 1));
    }

    private Mono<AgentOpsPackageScenario> createPackageScenario(
            AgentOpsScenarioPackage scenarioPackage,
            AgentOpsGeneratedScenario scenario,
            String actor,
            int sortOrder
    ) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        AgentOpsPackageScenario packageScenario = AgentOpsPackageScenario.builder()
                .id(UUID.randomUUID())
                .packageId(scenarioPackage.getId())
                .code("generated-" + scenario.getId().toString().substring(0, 8) + "-" + sortOrder)
                .name(scenario.getTitle())
                .description(firstNonBlank(scenario.getDescription(), "Сценарий генератора AgentOps"))
                .locale("ru")
                .inputPayload(scenario.getInputPayload())
                .expectedOutcome(scenario.getExpectedOutcome())
                .riskTags(scenario.getRiskTags())
                .active(true)
                .sortOrder(sortOrder)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return packageScenarioRepository.save(packageScenario)
                .flatMap(saved -> refreshPackageCount(scenarioPackage).thenReturn(saved));
    }

    private Mono<Void> refreshPackageCount(AgentOpsScenarioPackage scenarioPackage) {
        return packageScenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(scenarioPackage.getId())
                .count()
                .flatMap(count -> {
                    scenarioPackage.setScenarioCountCache(Math.toIntExact(count));
                    scenarioPackage.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
                    return packageRepository.save(scenarioPackage);
                })
                .then();
    }

    private String normalizeCode(String value) {
        String normalized = firstNonBlank(value, "agent").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]+", "-");
        return normalized.isBlank() ? "agent" : normalized;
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
}
