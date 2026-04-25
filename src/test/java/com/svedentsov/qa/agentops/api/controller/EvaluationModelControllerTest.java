package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelCommandService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelHistoryService;
import com.svedentsov.qa.agentops.application.service.EvaluationModelQueryService;
import com.svedentsov.qa.agentops.application.service.ScorecardService;
import com.svedentsov.qa.agentops.application.service.ScoringSimulationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvaluationModelControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private EvaluationModelQueryService queryService;

    @Mock
    private EvaluationModelCommandService commandService;

    @Mock
    private ScoringSimulationService scoringSimulationService;

    @Mock
    private ScorecardService scorecardService;

    @Mock
    private EvaluationModelHistoryService historyService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        EvaluationModelController controller = new EvaluationModelController(
                queryService,
                commandService,
                scoringSimulationService,
                scorecardService,
                historyService,
                permissionService
        );
        this.webTestClient = WebTestClient.bindToController(controller).build();
    }

    @Test
    void shouldReturnSimulationResult() {
        UUID versionId = UUID.randomUUID();
        ScoringSimulationResponse response = ScoringSimulationResponse.builder()
                .modelVersionId(versionId)
                .modelVersion("1.0.0")
                .totalScore(BigDecimal.valueOf(92.50))
                .verdict("pass")
                .metricScores(List.of())
                .hardGateResults(List.of())
                .build();

        when(scoringSimulationService.simulate(eq(versionId), any())).thenReturn(Mono.just(response));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/simulate", versionId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "metricValues": {
                            "accuracy": 0.92,
                            "hallucination_risk": 0.08
                          }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.modelVersionId").isEqualTo(versionId.toString())
                .jsonPath("$.modelVersion").isEqualTo("1.0.0")
                .jsonPath("$.totalScore").isEqualTo(92.5)
                .jsonPath("$.verdict").isEqualTo("pass");
    }

    @Test
    void shouldReturnBadRequestWhenSimulationIsInvalid() {
        UUID versionId = UUID.randomUUID();
        when(scoringSimulationService.simulate(eq(versionId), any()))
                .thenReturn(Mono.error(new IllegalArgumentException("metricValues must contain at least one metric")));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/simulate", versionId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"metricValues\":{}}")
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void shouldReturnModelVersionRules() {
        UUID versionId = UUID.randomUUID();
        UUID ruleId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        when(queryService.getRules(versionId)).thenReturn(Flux.just(EvaluationModelRuleResponse.builder()
                .id(ruleId)
                .modelVersionId(versionId)
                .metricId(metricId)
                .groupId(groupId)
                .weightPercent(BigDecimal.valueOf(100))
                .targetValue(BigDecimal.valueOf(0.90))
                .warnThreshold(BigDecimal.valueOf(0.80))
                .failThreshold(BigDecimal.valueOf(0.60))
                .aggregation("average")
                .included(true)
                .sortOrder(1)
                .build()));

        webTestClient.get()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/rules", versionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id").isEqualTo(ruleId.toString())
                .jsonPath("$[0].metricId").isEqualTo(metricId.toString())
                .jsonPath("$[0].weightPercent").isEqualTo(100);
    }

    @Test
    void shouldReturnBadRequestWhenPublishingInvalidVersion() {
        UUID versionId = UUID.randomUUID();
        when(commandService.publish(versionId))
                .thenReturn(Mono.error(new IllegalArgumentException("Model version is invalid")));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-models/versions/{modelVersionId}/publish", versionId)
                .exchange()
                .expectStatus().isBadRequest();
    }
}
