package com.svedentsov.qa.agentops.e2e;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.dashboard.domain.AgentMetricsService;
import com.svedentsov.qa.agent.dashboard.domain.AlertService;
import com.svedentsov.qa.agent.dashboard.domain.AnomalyDetectionService;
import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import com.svedentsov.qa.agent.dashboard.model.AlertDto;
import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryService;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agentops.api.controller.ObservabilityController;
import com.svedentsov.qa.agentops.application.mapper.ObservabilityResponseMapper;
import com.svedentsov.qa.agentops.application.query.CostPerformanceQueryValidator;
import com.svedentsov.qa.agentops.application.service.ObservabilityDashboardService;
import com.svedentsov.qa.agentops.application.service.ObservabilitySnapshotService;
import com.svedentsov.qa.agentops.domain.budget.service.BudgetComplianceService;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsDashboardSnapshotRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.metrics.service.SlaMetricsCalculator;
import com.svedentsov.qa.agentops.domain.recommendation.service.EfficiencyRecommendationService;
import com.svedentsov.qa.shared.metrics.MetricService;
import com.svedentsov.qa.testsupport.DataR2dbcSliceSupportConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.data.r2dbc.DataR2dbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

@DataR2dbcTest
@Import({ObservabilitySnapshotService.class, DataR2dbcSliceSupportConfig.class})
@Testcontainers(disabledWithoutDocker = true)
class ObservabilityEndpointDbSmokeTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () ->
                "r2dbc:postgresql://%s:%d/%s".formatted(
                        postgres.getHost(), postgres.getFirstMappedPort(), postgres.getDatabaseName()));
        registry.add("spring.r2dbc.username", postgres::getUsername);
        registry.add("spring.r2dbc.password", postgres::getPassword);
    }

    @Autowired
    private AgentOpsDashboardSnapshotRepository snapshotRepository;

    @Autowired
    private ObservabilitySnapshotService snapshotService;

    @Autowired
    private DatabaseClient databaseClient;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS agentops_dashboard_snapshots
                (
                    id UUID PRIMARY KEY,
                    dashboard_type VARCHAR(100) NOT NULL,
                    period_start TIMESTAMP WITH TIME ZONE NOT NULL,
                    period_end TIMESTAMP WITH TIME ZONE NOT NULL,
                    project_id UUID,
                    granularity VARCHAR(512) NOT NULL,
                    payload_json JSONB NOT NULL,
                    generated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
                    expires_at TIMESTAMP WITH TIME ZONE
                )
                """).then().block();
        databaseClient.sql("DELETE FROM agentops_dashboard_snapshots").then().block();
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS llm_usage_log
                (
                    id UUID PRIMARY KEY,
                    model_name VARCHAR(160),
                    prompt_tokens BIGINT NOT NULL DEFAULT 0,
                    completion_tokens BIGINT NOT NULL DEFAULT 0,
                    total_tokens BIGINT NOT NULL DEFAULT 0,
                    created_at TIMESTAMP WITH TIME ZONE NOT NULL
                )
                """).then().block();
        databaseClient.sql("DELETE FROM llm_usage_log").then().block();
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS push_semantic_stage_attempts
                (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    input_tokens INTEGER NOT NULL DEFAULT 0,
                    output_tokens INTEGER NOT NULL DEFAULT 0,
                    latency_millis BIGINT NOT NULL DEFAULT 0,
                    started_at TIMESTAMP WITH TIME ZONE NOT NULL
                )
                """).then().block();
        databaseClient.sql("DELETE FROM push_semantic_stage_attempts").then().block();

        AgentMetricsService agentMetricsService = Mockito.mock(AgentMetricsService.class);
        AlertService alertService = Mockito.mock(AlertService.class);
        AnomalyDetectionService anomalyDetectionService = Mockito.mock(AnomalyDetectionService.class);
        AgentExecutionHistoryService historyService = Mockito.mock(AgentExecutionHistoryService.class);
        AgentOpsRunReadModelRepository runReadModelRepository = Mockito.mock(AgentOpsRunReadModelRepository.class);
        AgentRegistryService agentRegistryService = Mockito.mock(AgentRegistryService.class);

        AgentMetricsSummary summary = AgentMetricsSummary.builder()
                .avgDurationMs(1200)
                .successRate(92)
                .failedExecutions(3)
                .modelMetrics(java.util.Map.of())
                .build();
        CostMetricsDto cost = CostMetricsDto.builder()
                .totalCostUsd(100)
                .avgCostPerExecution(0.1)
                .totalTokens(200000)
                .inputTokens(100000)
                .outputTokens(100000)
                .dailyCosts(List.of())
                .costByAgent(List.of())
                .build();

        when(agentMetricsService.getMetricsSummary(any(), any(), any())).thenReturn(Mono.just(summary));
        when(agentMetricsService.getCostMetrics(any(), any())).thenReturn(Mono.just(cost));
        when(agentMetricsService.getActiveExecutions()).thenReturn(List.of());
        when(anomalyDetectionService.checkAllAgentsForAnomalies(any())).thenReturn(Mono.just(List.of()));
        when(alertService.getAlerts(any(), any(), any(), anyInt()))
                .thenReturn(Mono.just(new AlertDto.AlertListResponse(List.of(), 0, 0, 0, 0)));
        when(historyService.getExecutionsBetween(any(), any(), anyInt())).thenReturn(Flux.empty());
        when(historyService.getProjectHistory(any(), anyInt(), anyInt())).thenReturn(Flux.empty());
        when(runReadModelRepository.findRuns(any(), any(), any(), anyInt())).thenReturn(Flux.empty());
        when(agentRegistryService.getDefinitionMap()).thenReturn(java.util.Map.of());

        MetricService metricService = new MetricService(new SimpleMeterRegistry());
        ObservabilityDashboardService dashboardService = new ObservabilityDashboardService(
                agentMetricsService,
                alertService,
                anomalyDetectionService,
                historyService,
                new ObservabilityResponseMapper(),
                new CostPerformanceQueryValidator(),
                new BudgetComplianceService(5_000.0, 1_000_000L, 85.0, 95.0),
                new EfficiencyRecommendationService(),
                new SlaMetricsCalculator(),
                snapshotService,
                metricService,
                runReadModelRepository,
                agentRegistryService,
                databaseClient
        );
        ReflectionTestUtils.setField(dashboardService, "inputCostPer1kDefault", 0.001d);
        ReflectionTestUtils.setField(dashboardService, "outputCostPer1kDefault", 0.003d);

        ObservabilityController controller = new ObservabilityController(dashboardService, metricService);
        this.webTestClient = WebTestClient.bindToController(controller).build();
    }

    @Test
    void shouldServeEndpointAndPersistSnapshot() {
        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/cost-performance")
                        .queryParam("start", "2026-04-01T00:00:00Z")
                        .queryParam("end", "2026-04-08T00:00:00Z")
                        .build())
                .exchange()
                .expectStatus().isOk();

        assertNotNull(snapshotRepository.findAll().blockFirst());
    }

    @Test
    void shouldDeriveProjectCostTrendFromPushSemanticTokens() {
        UUID projectId = UUID.randomUUID();
        databaseClient.sql("""
                INSERT INTO push_semantic_stage_attempts(
                    id, project_id, input_tokens, output_tokens,
                    latency_millis, started_at
                ) VALUES
                    (:firstId, :projectId, 1000, 1000, 2000, :firstDay),
                    (:secondId, :projectId, 2000, 0, 4000, :secondDay)
                """)
                .bind("firstId", UUID.randomUUID())
                .bind("secondId", UUID.randomUUID())
                .bind("projectId", projectId)
                .bind("firstDay", Instant.parse("2026-04-03T10:02:00Z"))
                .bind("secondDay", Instant.parse("2026-04-03T10:07:00Z"))
                .then()
                .block();

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/observability/cost-performance")
                        .queryParam("start", "2026-04-01T00:00:00Z")
                        .queryParam("end", "2026-04-08T00:00:00Z")
                        .queryParam("granularity", "5m")
                        .queryParam("projectId", projectId)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.kpis[?(@.key == 'total_cost')].value").isEqualTo(0.006)
                .jsonPath("$.costTrend.length()").isEqualTo(2)
                .jsonPath("$.costTrend[0].value").isEqualTo(0.004)
                .jsonPath("$.costTrend[1].value").isEqualTo(0.002)
                .jsonPath("$.semanticUsageTrend.length()").isEqualTo(2)
                .jsonPath("$.semanticUsageTrend[0].calls").isEqualTo(1)
                .jsonPath("$.semanticUsageTrend[0].tokens").isEqualTo(2000)
                .jsonPath("$.latencyTrend.length()").isEqualTo(2)
                .jsonPath("$.latencyTrend[0].value").isEqualTo(2.0)
                .jsonPath("$.latencyTrend[1].secondaryValue").isEqualTo(4.0);
    }
}
