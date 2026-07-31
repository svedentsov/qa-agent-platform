package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.response.AgentOpsEvaluationAlertsDashboardResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsEvaluationAlertsDashboardService;
import com.svedentsov.qa.agentops.application.service.AgentOpsIncidentService;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.AgentOpsProjectScopeAuthorizer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsEvaluationAlertsDashboardControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private AgentOpsEvaluationAlertsDashboardService dashboardService;

    @Mock
    private AgentOpsIncidentService incidentService;

    @Mock
    private AgentOpsPermissionService permissionService;

    @Mock
    private AgentOpsProjectScopeAuthorizer projectScopeAuthorizer;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToController(
                new AgentOpsEvaluationAlertsDashboardController(
                        dashboardService,
                        incidentService,
                        permissionService,
                        projectScopeAuthorizer
                )
        ).build();
    }

    @Test
    void shouldReturnDashboardAndCheckPermission() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        when(projectScopeAuthorizer.requireProjectAccess(projectId))
                .thenReturn(Mono.empty());
        when(dashboardService.getDashboard(
                eq(projectId),
                eq(modelVersionId),
                eq("15m"),
                eq(null),
                eq(null),
                eq("critical"),
                eq("accuracy"),
                eq("Legal"),
                eq("prod"),
                eq("legal-pack"),
                eq("L2"),
                eq("active"),
                eq("Анна"),
                eq(0),
                eq(25)
        )).thenReturn(Mono.just(response()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/evaluation-alerts/dashboard")
                        .queryParam("projectId", projectId)
                        .queryParam("modelVersionId", modelVersionId)
                        .queryParam("period", "15m")
                        .queryParam("severity", "critical")
                        .queryParam("domain", "accuracy")
                        .queryParam("agentName", "Legal")
                        .queryParam("environment", "prod")
                        .queryParam("scenarioPackageCode", "legal-pack")
                        .queryParam("escalationStage", "L2")
                        .queryParam("status", "active")
                        .queryParam("responsible", "Анна")
                        .queryParam("limit", 25)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.periodLabel").isEqualTo("15м")
                .jsonPath("$.kpis[0].key").isEqualTo("critical")
                .jsonPath("$.activeAlerts[0].metricCode").isEqualTo("hallucination_risk")
                .jsonPath("$.escalationRoute.steps[0].stage").isEqualTo("L1");

        verify(projectScopeAuthorizer).requireProjectAccess(projectId);
        verify(permissionService, never()).require("AGENTOPS_VIEW");
    }

    @Test
    void shouldRequireGlobalPermissionWhenProjectScopeIsAbsent() {
        when(permissionService.require("AGENTOPS_VIEW"))
                .thenReturn(Mono.empty());
        when(dashboardService.getDashboard(
                null,
                null,
                "15m",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                0,
                25
        )).thenReturn(Mono.just(response()));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/evaluation-alerts/dashboard")
                        .queryParam("period", "15m")
                        .build())
                .exchange()
                .expectStatus().isOk();

        verify(permissionService).require("AGENTOPS_VIEW");
        verify(projectScopeAuthorizer, never())
                .requireProjectAccess(any());
    }

    @Test
    void shouldCreateIncidentAndCheckManagePermission() {
        UUID alertId = UUID.randomUUID();
        when(permissionService.require("AGENTOPS_MANAGE"))
                .thenReturn(Mono.empty());
        when(incidentService.createFromAlert(eq(alertId), any()))
                .thenReturn(Mono.just(AgentOpsEvaluationAlertsDashboardResponse.IncidentDto.builder()
                        .code("INC-20260517-0001")
                        .alertId(alertId)
                        .severity("critical")
                        .status("open")
                        .title("Критичный алерт")
                        .ageSeconds(0)
                        .openedAt(OffsetDateTime.now(ZoneOffset.UTC))
                        .build()));

        webTestClient.post()
                .uri("/api/v1/agentops/evaluation-alerts/alerts/{alertId}/incident", alertId)
                .bodyValue(Map.of("actor", "qa-owner", "comment", "Создать инцидент"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.code").isEqualTo("INC-20260517-0001")
                .jsonPath("$.alertId").isEqualTo(alertId.toString());

        verify(permissionService).require("AGENTOPS_MANAGE");
    }

    private AgentOpsEvaluationAlertsDashboardResponse response() {
        OffsetDateTime now = OffsetDateTime.of(2026, 5, 16, 9, 0, 0, 0, ZoneOffset.UTC);
        return AgentOpsEvaluationAlertsDashboardResponse.builder()
                .generatedAt(now)
                .periodStart(now.minusMinutes(15))
                .periodEnd(now)
                .periodLabel("15м")
                .live(true)
                .refreshIntervalSeconds(15)
                .kpis(List.of(AgentOpsEvaluationAlertsDashboardResponse.KpiDto.builder()
                        .key("critical")
                        .label("Критичные")
                        .value(2)
                        .deltaDirection("up")
                        .deltaLabel("+100% за 15м")
                        .tone("critical")
                        .build()))
                .activeAlerts(List.of(AgentOpsEvaluationAlertsDashboardResponse.ActiveAlertDto.builder()
                        .id(UUID.randomUUID())
                        .alertType("evaluation_metric_rule")
                        .severity("critical")
                        .metricCode("hallucination_risk")
                        .metricName("Hallucination risk")
                        .escalationStage("L2")
                        .status("active")
                        .confirmationRequired(true)
                        .hardGate(false)
                        .ageSeconds(90)
                        .build()))
                .escalationRoute(AgentOpsEvaluationAlertsDashboardResponse.EscalationRouteDto.builder()
                        .chainName("QA-цепочка")
                        .steps(List.of(AgentOpsEvaluationAlertsDashboardResponse.EscalationRouteStepDto.builder()
                                .level(1)
                                .stage("L1")
                                .title("Первая линия")
                                .waitMinutes(15)
                                .queuedAlerts(1)
                                .state("active")
                                .build()))
                        .build())
                .recentIncidents(List.of())
                .autoCloseRules(List.of())
                .deduplication(AgentOpsEvaluationAlertsDashboardResponse.DeduplicationPolicyDto.builder()
                        .keyPattern("метрика + агент + среда + пакет сценариев")
                        .window("5 минут")
                        .similarityThresholdPercent(85)
                        .action("Объединять")
                        .build())
                .trend(List.of())
                .domainDistribution(List.of())
                .recentAcknowledgements(List.of())
                .filters(AgentOpsEvaluationAlertsDashboardResponse.FiltersDto.builder()
                        .severities(List.of())
                        .statuses(List.of())
                        .domains(List.of())
                        .agents(List.of())
                        .environments(List.of())
                        .scenarioPackages(List.of())
                        .escalationStages(List.of())
                        .responsibles(List.of())
                        .build())
                .pageMeta(AgentOpsEvaluationAlertsDashboardResponse.PageMetaDto.builder()
                        .offset(0)
                        .limit(25)
                        .total(1)
                        .hasMore(false)
                        .build())
                .build();
    }
}
