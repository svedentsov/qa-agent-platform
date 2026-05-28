package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioBuilderDraftRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderDraftResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderEstimateResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderLaunchResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderOverviewResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderSimulationResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.AgentOpsScenarioBuilderService;
import com.svedentsov.qa.agentops.application.service.AgentOpsScenarioOverviewService;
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
class AgentOpsScenarioBuilderControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private AgentOpsScenarioBuilderService scenarioBuilderService;
    @Mock
    private AgentOpsScenarioOverviewService scenarioOverviewService;
    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        lenient().when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new AgentOpsScenarioBuilderController(
                scenarioBuilderService,
                scenarioOverviewService,
                permissionService
        )).build();
    }

    @Test
    void shouldReturnDraftOverview() {
        UUID draftId = UUID.randomUUID();
        when(scenarioOverviewService.getDraftOverview(draftId)).thenReturn(Mono.just(ScenarioBuilderOverviewResponse.builder()
                .draftId(draftId)
                .scoreSummary(ScenarioBuilderOverviewResponse.ScoreSummaryDto.builder()
                        .score(BigDecimal.valueOf(0.91))
                        .threshold(BigDecimal.valueOf(0.90))
                        .status("passed")
                        .build())
                .criteria(List.of(ScenarioBuilderOverviewResponse.CriteriaScoreDto.builder()
                        .code("accuracy")
                        .name("Точность")
                        .metricCode("accuracy")
                        .score(BigDecimal.valueOf(0.91))
                        .threshold(BigDecimal.valueOf(0.90))
                        .status("passed")
                        .build()))
                .qualityGate(ScenarioBuilderOverviewResponse.QualityGateExplanationDto.builder()
                        .status("passed")
                        .title("Quality Gate пройден")
                        .summary("Скор выше порога.")
                        .reasons(List.of("Текущий скор выше или равен порогу качества."))
                        .nextActions(List.of("Повторить запуск для подтверждения стабильности."))
                        .build())
                .risks(List.of())
                .runHistory(List.of())
                .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/scenario-builder/drafts/{draftId}/overview", draftId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.draftId").isEqualTo(draftId.toString())
                .jsonPath("$.qualityGate.title").isEqualTo("Quality Gate пройден")
                .jsonPath("$.criteria[0].metricCode").isEqualTo("accuracy");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldSimulateDraftWithoutLaunchingRun() {
        when(scenarioBuilderService.simulate(any())).thenReturn(Mono.just(ScenarioBuilderSimulationResponse.builder()
                .validation(ScenarioBuilderDraftResponse.ValidationDto.builder()
                        .valid(false)
                        .errors(List.of(ScenarioBuilderDraftResponse.FieldErrorDto.builder()
                                .field("name")
                                .message("Укажите название сценария.")
                                .build()))
                        .warnings(List.of())
                        .build())
                .estimate(ScenarioBuilderEstimateResponse.builder()
                        .currency("USD")
                        .estimatedCostUsd(BigDecimal.valueOf(0.12))
                        .risks(List.of())
                        .build())
                .plannedSteps(List.of())
                .blockingReasons(List.of("Укажите название сценария."))
                .warnings(List.of())
                .launchReady(false)
                .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/scenario-builder/simulate")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(ScenarioBuilderDraftRequest.builder().name("").build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.launchReady").isEqualTo(false)
                .jsonPath("$.blockingReasons[0]").isEqualTo("Укажите название сценария.");

        verify(permissionService).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldReturnServerOwnedRunDetailPathAfterLaunch() {
        UUID draftId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        String runDetailPath = "/agentops/run-inspector?runId=" + runId + "&draftId=" + draftId;
        when(scenarioBuilderService.launch(any())).thenReturn(Mono.just(ScenarioBuilderLaunchResponse.builder()
                .draftId(draftId)
                .runId(runId)
                .status("completed")
                .runDetailPath(runDetailPath)
                .inspectorUrl(runDetailPath)
                .dashboardUrl("/agentops/support-quality")
                .steps(List.of())
                .plannedSteps(List.of())
                .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/scenario-builder/launch")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(ScenarioBuilderDraftRequest.builder().name("Launch scenario").build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.draftId").isEqualTo(draftId.toString())
                .jsonPath("$.runId").isEqualTo(runId.toString())
                .jsonPath("$.runDetailPath").isEqualTo(runDetailPath)
                .jsonPath("$.inspectorUrl").isEqualTo(runDetailPath);

        verify(permissionService).require("AGENTOPS_MODEL_EDIT");
    }
}
