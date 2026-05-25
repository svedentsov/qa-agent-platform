package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioCatalogQuery;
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
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsScenarioCatalogServiceTest {

    @Mock
    private AgentRegistryService agentRegistryService;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    @Mock
    private AgentOpsScenarioPackageRepository packageRepository;

    @Mock
    private AgentOpsEvaluationRunRepository runRepository;

    @Mock
    private AgentOpsEvaluationRunScenarioRepository runScenarioRepository;

    @Mock
    private AgentOpsPackageScenarioRepository packageScenarioRepository;

    @Mock
    private AgentOpsGeneratedScenarioRepository generatedScenarioRepository;

    @Mock
    private AgentOpsScenarioSimilarityLinkRepository similarityLinkRepository;

    @Mock
    private AgentOpsScenarioGenerationPresetRepository presetRepository;

    @Mock
    private AgentOpsScenarioGeneratorMapper mapper;

    @Mock
    private AgentOpsJsonService jsonService;

    @Mock
    private AgentOpsActorResolver actorResolver;

    private AgentOpsScenarioCatalogService service;

    @BeforeEach
    void setUp() {
        service = new AgentOpsScenarioCatalogService(
                agentRegistryService,
                knowledgePageRepository,
                packageRepository,
                runRepository,
                runScenarioRepository,
                packageScenarioRepository,
                generatedScenarioRepository,
                similarityLinkRepository,
                presetRepository,
                mapper,
                jsonService,
                actorResolver
        );
    }

    @Test
    void shouldReturnEmptyCatalogWhenQueryParameterIsBlank() {
        when(generatedScenarioRepository.findCatalogBase(isNull(), any(), isNull(), anyInt()))
                .thenReturn(Flux.empty());

        ScenarioCatalogQuery query = ScenarioCatalogQuery.builder()
                .agentId("accessibility-auditor")
                .tab("generated")
                .query("")
                .checkType("all")
                .confidence("all")
                .duplicates("all")
                .coverage("all")
                .cost("all")
                .requiresManualApproval("all")
                .sort("relevance")
                .direction("desc")
                .page(0)
                .size(20)
                .build();

        StepVerifier.create(service.getCatalog(query))
                .expectNextMatches(response -> response.totalElements() == 0
                        && response.totalPages() == 0
                        && response.items().isEmpty())
                .verifyComplete();
    }

    @Test
    void shouldBuildGeneratorContextFromSelectedGoalSourcesAndRealRunResults() {
        UUID projectId = UUID.randomUUID();
        UUID packageId = UUID.randomUUID();
        UUID completedRunId = UUID.randomUUID();
        UUID failedRunId = UUID.randomUUID();
        UUID selectedSourceId = UUID.randomUUID();
        UUID ignoredSourceId = UUID.randomUUID();

        when(agentRegistryService.getAllAgents()).thenReturn(List.of(
                new AgentDefinition("support-agent", "Реальный агент поддержки", "SupportAgent", AgentLevel.L3)
        ));
        when(knowledgePageRepository.findAllByOrderByUpdatedAtDesc()).thenReturn(Flux.just(
                KnowledgePage.builder()
                        .id(selectedSourceId)
                        .title("Политика возвратов")
                        .status("ACTIVE")
                        .build(),
                KnowledgePage.builder()
                        .id(ignoredSourceId)
                        .title("Архивный регламент")
                        .status("ARCHIVED")
                        .build()
        ));
        when(packageRepository.findByActiveTrueOrderBySortOrderAsc()).thenReturn(Flux.just(
                AgentOpsScenarioPackage.builder()
                        .id(packageId)
                        .code("support")
                        .domainCode("support")
                        .name("Поддержка клиентов")
                        .build()
        ));
        when(packageScenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(packageId)).thenReturn(Flux.just(
                AgentOpsPackageScenario.builder()
                        .id(UUID.randomUUID())
                        .packageId(packageId)
                        .inputPayload(Json.of("{\"channel\":\"web\"}"))
                        .build()
        ));
        when(jsonService.toMap(any(Json.class))).thenReturn(java.util.Map.of("channel", "web"));
        when(runRepository.findForCoverage(eq(projectId), isNull(), any(OffsetDateTime.class), any(OffsetDateTime.class), eq(100)))
                .thenReturn(Flux.just(
                        AgentOpsEvaluationRun.builder()
                                .id(completedRunId)
                                .projectId(projectId)
                                .packageId(packageId)
                                .agentName("support-agent")
                                .status("completed")
                                .totalScore(new BigDecimal("0.91"))
                                .build(),
                        AgentOpsEvaluationRun.builder()
                                .id(failedRunId)
                                .projectId(projectId)
                                .packageId(packageId)
                                .agentName("support-agent")
                                .status("failed")
                                .totalScore(new BigDecimal("0.42"))
                                .build()
                ));
        when(runScenarioRepository.findByRunId(completedRunId)).thenReturn(Flux.just(
                AgentOpsEvaluationRunScenario.builder()
                        .id(UUID.randomUUID())
                        .runId(completedRunId)
                        .status("completed")
                        .riskLevel("medium")
                        .score(new BigDecimal("0.78"))
                        .build()
        ));
        when(runScenarioRepository.findByRunId(failedRunId)).thenReturn(Flux.just(
                AgentOpsEvaluationRunScenario.builder()
                        .id(UUID.randomUUID())
                        .runId(failedRunId)
                        .status("failed")
                        .verdict("fail")
                        .riskLevel("critical")
                        .score(new BigDecimal("0.40"))
                        .escalationRequired(true)
                        .build()
        ));

        StepVerifier.create(service.getContext(
                        projectId,
                        "support-agent",
                        "support",
                        30,
                        "Проверить возвраты по выбранной политике",
                        List.of(selectedSourceId)
                ))
                .assertNext(context -> {
                    assertThat(context.testingGoal().title()).isEqualTo("Проверить возвраты по выбранной политике");
                    assertThat(context.knowledgeSources().selectedSourceIds()).containsExactly(selectedSourceId);
                    assertThat(context.knowledgeSources().sourceNames()).containsExactly("Политика возвратов");
                    assertThat(context.domain().channels()).containsExactly("web");
                    assertThat(context.recentRuns().totalRuns()).isEqualTo(2);
                    assertThat(context.recentRuns().successRate()).isEqualByComparingTo("50.0");
                    assertThat(context.defectHistory().openCount()).isEqualTo(1);
                    assertThat(context.defectHistory().criticalCount()).isEqualTo(1);
                    assertThat(context.risks().highCount()).isGreaterThan(0);
                    assertThat(context.risks().mediumCount()).isGreaterThan(0);
                })
                .verifyComplete();
    }
}
