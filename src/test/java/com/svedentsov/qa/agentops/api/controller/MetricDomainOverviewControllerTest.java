package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.ScoringSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.response.MetricDomainOverviewResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.MetricDomainOverviewService;
import com.svedentsov.qa.agentops.application.service.MetricDomainSimulationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MetricDomainOverviewControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private MetricDomainOverviewService overviewService;

    @Mock
    private MetricDomainSimulationService simulationService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @BeforeEach
    void setUp() {
        when(permissionService.require(any())).thenReturn(Mono.empty());
        webTestClient = WebTestClient.bindToController(new MetricDomainOverviewController(
                overviewService,
                simulationService,
                permissionService
        )).build();
    }

    @Test
    void shouldReturnOverviewAndRequireViewPermission() {
        UUID projectId = UUID.randomUUID();
        MetricDomainOverviewResponse response = MetricDomainOverviewResponse.builder()
                .selectedDomainCode("customer-support")
                .domains(List.of(MetricDomainOverviewResponse.MetricDomainRowDto.builder()
                        .domainId(UUID.randomUUID())
                        .domainCode("customer-support")
                        .domainName("Customer Support")
                        .domainType("business")
                        .domainTypeLabel("Бизнес")
                        .status("active")
                        .build()))
                .summary(MetricDomainOverviewResponse.MetricDomainSummaryDto.builder()
                        .totalDomains(1)
                        .activeDomains(1)
                        .businessDomains(1)
                        .build())
                .filters(MetricDomainOverviewResponse.MetricDomainFiltersDto.builder()
                        .domainTypes(List.of("business", "technical", "internal"))
                        .statuses(List.of("active"))
                        .environments(List.of())
                        .profileKinds(List.of("profile"))
                        .build())
                .build();

        when(overviewService.getOverview(projectId, "customer-support", "support", "active", "business", "profile", "prod", 0, 20))
                .thenReturn(Mono.just(response));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/metric-domains")
                        .queryParam("projectId", projectId)
                        .queryParam("domainCode", "customer-support")
                        .queryParam("query", "support")
                        .queryParam("status", "active")
                        .queryParam("type", "business")
                        .queryParam("profileKind", "profile")
                        .queryParam("environment", "prod")
                        .queryParam("offset", 0)
                        .queryParam("limit", 20)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.selectedDomainCode").isEqualTo("customer-support")
                .jsonPath("$.domains[0].domainTypeLabel").isEqualTo("Бизнес")
                .jsonPath("$.summary.totalDomains").isEqualTo(1);

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(overviewService).getOverview(projectId, "customer-support", "support", "active", "business", "profile", "prod", 0, 20);
    }

    @Test
    void shouldRunDomainSimulationThroughBackendService() {
        UUID projectId = UUID.randomUUID();
        ScoringSimulationResponse response = ScoringSimulationResponse.builder()
                .modelVersionId(UUID.randomUUID())
                .totalScore(java.math.BigDecimal.valueOf(91))
                .verdict("pass")
                .build();

        when(simulationService.simulate(org.mockito.ArgumentMatchers.eq("customer-support"), any(ScoringSimulationRequest.class)))
                .thenReturn(Mono.just(response));

        webTestClient.post()
                .uri("/api/v1/agentops/metric-domains/customer-support/simulate")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "projectId": "%s",
                          "includeDecisionSummary": true,
                          "includeFormulaExplanation": true,
                          "createdBy": "qa-owner"
                        }
                        """.formatted(projectId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalScore").isEqualTo(91)
                .jsonPath("$.verdict").isEqualTo("pass");

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(simulationService).simulate(org.mockito.ArgumentMatchers.eq("customer-support"), any(ScoringSimulationRequest.class));
    }
}
