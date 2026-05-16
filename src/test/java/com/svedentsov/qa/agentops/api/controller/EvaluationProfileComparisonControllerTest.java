package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationProfileComparisonResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.EvaluationProfileComparisonService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvaluationProfileComparisonControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private EvaluationProfileComparisonService comparisonService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient
                .bindToController(new EvaluationProfileComparisonController(comparisonService, permissionService))
                .build();
    }

    @Test
    void shouldBindRepeatedModelVersionIdsAndReturnComparison() {
        UUID projectId = UUID.fromString("95000000-0000-0000-0000-000000000001");
        UUID leftVersionId = UUID.fromString("93000000-0000-0000-0000-000000000002");
        UUID rightVersionId = UUID.fromString("93000000-0000-0000-0000-000000000004");
        UUID runId = UUID.fromString("95000000-0000-0000-0000-000000000002");

        when(comparisonService.compare(
                eq(projectId),
                eq(List.of(leftVersionId, rightVersionId)),
                eq(leftVersionId),
                eq(runId),
                eq("prod"),
                eq(true),
                eq(false)
        )).thenReturn(Mono.just(EvaluationProfileComparisonResponse.builder()
                .generatedAt(OffsetDateTime.parse("2026-05-14T09:00:00Z"))
                .baselineModelVersionId(leftVersionId)
                .environment("prod")
                .differencesOnly(true)
                .profiles(List.of(EvaluationProfileComparisonResponse.ProfileCardDto.builder()
                        .modelVersionId(leftVersionId)
                        .name("Агент безопасности")
                        .selected(true)
                        .baseline(true)
                        .supportedAgentTypes(List.of())
                        .badges(List.of())
                        .build()))
                .sections(List.of())
                .keyDifferences(List.of())
                .scores(List.of(EvaluationProfileComparisonResponse.ProfileScoreDto.builder()
                        .modelVersionId(leftVersionId)
                        .totalScore(BigDecimal.valueOf(91.2))
                        .chips(List.of())
                        .hardGates(List.of())
                        .keyMetricDeltas(List.of())
                        .build()))
                .warnings(List.of())
                .build()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/evaluation-profiles/compare")
                        .queryParam("projectId", projectId)
                        .queryParam("modelVersionIds", leftVersionId)
                        .queryParam("modelVersionIds", rightVersionId)
                        .queryParam("baselineModelVersionId", leftVersionId)
                        .queryParam("runId", runId)
                        .queryParam("environment", "prod")
                        .queryParam("differencesOnly", true)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.baselineModelVersionId").isEqualTo(leftVersionId.toString())
                .jsonPath("$.profiles[0].name").isEqualTo("Агент безопасности")
                .jsonPath("$.scores[0].totalScore").isEqualTo(91.2);
    }
}
