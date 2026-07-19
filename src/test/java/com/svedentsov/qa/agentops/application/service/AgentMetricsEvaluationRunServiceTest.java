package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.AgentMetricsEvaluationRunRequest;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.ACTOR_ID;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.authenticatedActorResolver;

@ExtendWith(MockitoExtension.class)
class AgentMetricsEvaluationRunServiceTest {

    @Mock
    private AgentMetricsDashboardService dashboardService;

    @Mock
    private SupportQualityService supportQualityService;

    @Mock
    private AgentOpsEvaluationRunRepository evaluationRunRepository;

    private AgentMetricsEvaluationRunService service;

    @BeforeEach
    void setUp() {
        service = new AgentMetricsEvaluationRunService(
                dashboardService, supportQualityService, evaluationRunRepository, authenticatedActorResolver()
        );
    }

    @Test
    void shouldStartRunsForDashboardAgentsAndSkipAlreadyRunningRuns() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        Instant start = Instant.parse("2026-04-15T00:00:00Z");
        Instant end = Instant.parse("2026-04-22T00:00:00Z");
        AgentMetricsEvaluationRunRequest request = AgentMetricsEvaluationRunRequest.builder()
                .projectId(projectId)
                .modelVersionId(modelVersionId)
                .packageCode("support")
                .environment("prod")
                .agentLevel("L2")
                .start(start)
                .end(end)
                .limit(10)
                .build();

        when(dashboardService.getDashboard(
                eq(projectId), eq(modelVersionId), eq(start), eq(end), eq(null), eq(null),
                eq("L2"), eq(null), eq(null), eq(null), eq(null), eq(0), eq(10)
        )).thenReturn(Mono.just(AgentMetricsDashboardResponse.builder()
                .agents(List.of(
                        agent("new-agent", "L2", "gpt-4.1"),
                        agent("running-agent", "L2", "gpt-4.1")
                ))
                .build()));
        when(evaluationRunRepository.findRunning(projectId, modelVersionId, "prod", "new-agent"))
                .thenReturn(Mono.empty());
        when(evaluationRunRepository.findRunning(projectId, modelVersionId, "prod", "running-agent"))
                .thenReturn(Mono.just(AgentOpsEvaluationRun.builder().id(UUID.randomUUID()).build()));
        when(supportQualityService.startRun(any())).thenReturn(Mono.just(SupportQualityRunStartResponse.builder()
                .runId(runId)
                .scorecardId(scorecardId)
                .status("completed")
                .build()));

        StepVerifier.create(service.startFromDashboard(request))
                .assertNext(response -> {
                    assertEquals(2, response.requestedAgents());
                    assertEquals(1, response.createdRuns());
                    assertEquals(1, response.skippedAgents());
                    assertEquals(0, response.failedAgents());
                })
                .verifyComplete();

        ArgumentCaptor<SupportQualityRunRequest> captor = ArgumentCaptor.forClass(SupportQualityRunRequest.class);
        verify(supportQualityService).startRun(captor.capture());
        assertEquals("new-agent", captor.getValue().agentName());
        assertEquals("gpt-4.1", captor.getValue().modelName());
        assertEquals("support", captor.getValue().packageCode());
        assertEquals(ACTOR_ID, captor.getValue().createdBy());
    }

    @Test
    void shouldSkipAgentWhenModelNameIsUnavailable() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        AgentMetricsEvaluationRunRequest request = AgentMetricsEvaluationRunRequest.builder()
                .projectId(projectId)
                .modelVersionId(modelVersionId)
                .packageCode("support")
                .environment("prod")
                .limit(10)
                .build();

        when(dashboardService.getDashboard(
                eq(projectId), eq(modelVersionId), eq(null), eq(null), eq(null), eq(null),
                eq(null), eq(null), eq(null), eq(null), eq(null), eq(0), eq(10)
        )).thenReturn(Mono.just(AgentMetricsDashboardResponse.builder()
                .agents(List.of(agent("new-agent", "L2", null)))
                .build()));

        StepVerifier.create(service.startFromDashboard(request))
                .assertNext(response -> {
                    assertEquals(1, response.requestedAgents());
                    assertEquals(0, response.createdRuns());
                    assertEquals(1, response.skippedAgents());
                    assertEquals("modelName is missing; provide modelName or collect runs with model metadata", response.items().getFirst().reason());
                })
                .verifyComplete();
    }

    private AgentMetricsDashboardResponse.AgentMetricsRowDto agent(String name, String level, String modelName) {
        return AgentMetricsDashboardResponse.AgentMetricsRowDto.builder()
                .agentName(name)
                .agentLevel(level)
                .modelName(modelName)
                .build();
    }
}
