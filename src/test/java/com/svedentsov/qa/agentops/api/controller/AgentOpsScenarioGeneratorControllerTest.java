package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.GeneratedScenarioCardResponse;
import com.svedentsov.qa.agentops.api.dto.response.GeneratedScenarioDetailsResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBulkStatusUpdateResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationEstimateResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationPreviewResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.AgentOpsScenarioCatalogService;
import com.svedentsov.qa.agentops.application.service.AgentOpsScenarioGeneratorService;
import com.svedentsov.qa.agentops.application.service.AgentOpsScenarioSelectionRunService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsScenarioGeneratorControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private AgentOpsScenarioCatalogService catalogService;

    @Mock
    private AgentOpsScenarioGeneratorService generatorService;

    @Mock
    private AgentOpsScenarioSelectionRunService selectionRunService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        lenient().when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new AgentOpsScenarioGeneratorController(
                        catalogService,
                        generatorService,
                        selectionRunService,
                        permissionService
                ))
                .build();
    }

    @Test
    void shouldBulkUpdateScenarioStatuses() {
        UUID scenarioId = UUID.randomUUID();
        when(catalogService.updateStatuses(any()))
                .thenReturn(Mono.just(ScenarioBulkStatusUpdateResponse.builder()
                        .requested(1)
                        .updated(1)
                        .items(List.of(GeneratedScenarioCardResponse.builder()
                                .id(scenarioId)
                                .title("Проверка возврата")
                                .scenarioType("functional")
                                .priority("medium")
                                .lifecycleStatus("approved")
                                .confidenceScore(new BigDecimal("0.91"))
                                .duplicateCount(0)
                                .requiresHumanApproval(false)
                                .negativeVariantsCount(1)
                                .edgeCasesCount(1)
                                .tags(List.of())
                                .riskTags(List.of())
                                .sourceRefs(List.of())
                                .similarities(List.of())
                                .build()))
                        .build()));

        webTestClient.patch()
                .uri("/api/v1/agentops/scenario-generator/scenarios/status")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"scenarioIds":["%s"],"lifecycleStatus":"approved","manualApprovalStatus":"approved"}
                        """.formatted(scenarioId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.requested").isEqualTo(1)
                .jsonPath("$.updated").isEqualTo(1)
                .jsonPath("$.items[0].lifecycleStatus").isEqualTo("approved");

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(catalogService).updateStatuses(any());
    }

    @Test
    void shouldReturnGenerationEstimate() {
        when(generatorService.estimate(any()))
                .thenReturn(Mono.just(ScenarioGenerationEstimateResponse.builder()
                        .currency("USD")
                        .estimatedCostUsd(new BigDecimal("1.80"))
                        .estimatedDurationMinutes(new BigDecimal("6.0"))
                        .estimatedScenarioCount(100)
                        .riskLevel("medium")
                        .warnings(List.of("Нет выбранных источников знаний"))
                        .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/scenario-generator/estimate")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"agentId":"support-agent","goal":"Проверить ответы","checkTypes":["functional"],"scenarioCount":100}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.currency").isEqualTo("USD")
                .jsonPath("$.estimatedScenarioCount").isEqualTo(100)
                .jsonPath("$.riskLevel").isEqualTo("medium");

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(generatorService).estimate(any());
    }

    @Test
    void shouldReturnGenerationPreview() {
        when(generatorService.preview(any()))
                .thenReturn(Mono.just(ScenarioGenerationPreviewResponse.builder()
                        .estimate(ScenarioGenerationEstimateResponse.builder()
                                .currency("USD")
                                .estimatedCostUsd(new BigDecimal("1.20"))
                                .estimatedDurationMinutes(new BigDecimal("4.0"))
                                .estimatedScenarioCount(20)
                                .riskLevel("low")
                                .warnings(List.of())
                                .build())
                        .readinessStatus("ready")
                        .readyToGenerate(true)
                        .warnings(List.of())
                        .blockers(List.of())
                        .contextNotes(List.of("Агент: support-agent"))
                        .promptTemplateVersion("agentops-scenario-generator-prompt-v2")
                        .generationConfigVersion("agentops-scenario-generator-config-v2")
                        .promptPreview("prompt")
                        .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/scenario-generator/generation-runs/preview")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"agentId":"support-agent","goal":"Проверить ответы","checkTypes":["functional"],"scenarioCount":20,"includePromptPreview":true}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.readyToGenerate").isEqualTo(true)
                .jsonPath("$.estimate.estimatedScenarioCount").isEqualTo(20)
                .jsonPath("$.promptPreview").isEqualTo("prompt");

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(generatorService).preview(any());
    }

    @Test
    void shouldNotExposeDeterministicSmokeSeedEndpoint() {
        webTestClient.post()
                .uri("/api/v1/agentops/scenario-generator/generation-runs/seed-smoke-data")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"agentId":"support-agent","goal":"Проверить ответы","checkTypes":["functional"],"scenarioCount":20}
                        """)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void shouldDismissDuplicateLink() {
        UUID scenarioId = UUID.randomUUID();
        UUID duplicateId = UUID.randomUUID();
        GeneratedScenarioCardResponse scenario = GeneratedScenarioCardResponse.builder()
                .id(scenarioId)
                .title("Проверка перевода")
                .scenarioType("security")
                .priority("high")
                .lifecycleStatus("draft")
                .confidenceScore(new BigDecimal("0.91"))
                .duplicateCount(0)
                .requiresHumanApproval(true)
                .negativeVariantsCount(1)
                .edgeCasesCount(1)
                .tags(List.of())
                .riskTags(List.of("financial_operation"))
                .sourceRefs(List.of())
                .similarities(List.of())
                .build();
        when(catalogService.dismissDuplicate(scenarioId, duplicateId))
                .thenReturn(Mono.just(GeneratedScenarioDetailsResponse.builder()
                        .scenario(scenario)
                        .similarities(List.of())
                        .recommendations(List.of())
                        .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/scenario-generator/scenarios/{scenarioId}/duplicates/{duplicateId}/dismiss", scenarioId, duplicateId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.scenario.id").isEqualTo(scenarioId.toString())
                .jsonPath("$.scenario.duplicateCount").isEqualTo(0);

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
        verify(catalogService).dismissDuplicate(scenarioId, duplicateId);
    }
}
