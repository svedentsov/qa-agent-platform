package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.AgentEvaluationOverviewResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.AgentEvaluationOverviewService;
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
class AgentEvaluationControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private AgentEvaluationOverviewService overviewService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new AgentEvaluationController(overviewService, permissionService)).build();
    }

    @Test
    void shouldReturnAgentEvaluationOverview() {
        UUID projectId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        when(overviewService.getOverview(eq(projectId), eq(versionId), any(), any(), any(), any(), eq(0), eq(10)))
                .thenReturn(Mono.just(AgentEvaluationOverviewResponse.builder()
                        .summary(AgentEvaluationOverviewResponse.SummaryDto.builder()
                                .totalAgents(1)
                                .passCount(1)
                                .build())
                        .agents(List.of(AgentEvaluationOverviewResponse.AgentRowDto.builder()
                                .scorecardId(UUID.randomUUID())
                                .runId(runId)
                                .projectId(projectId)
                                .agentName("support-agent")
                                .agentLevel("L3")
                                .score(BigDecimal.valueOf(91.2))
                                .verdict("PASS")
                                .lastCalculatedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                                .build()))
                        .build()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/agents/evaluation-overview")
                        .queryParam("projectId", projectId)
                        .queryParam("modelVersionId", versionId)
                        .queryParam("start", "2026-04-24T00:00:00Z")
                        .queryParam("end", "2026-04-24T23:59:59Z")
                        .queryParam("limit", "10")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.summary.totalAgents").isEqualTo(1)
                .jsonPath("$.agents[0].runId").isEqualTo(runId.toString())
                .jsonPath("$.agents[0].agentName").isEqualTo("support-agent")
                .jsonPath("$.agents[0].score").isEqualTo(91.2);
    }
}
