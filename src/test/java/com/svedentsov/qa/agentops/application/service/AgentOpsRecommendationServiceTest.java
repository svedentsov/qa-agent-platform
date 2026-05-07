package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.RecommendationRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import com.svedentsov.qa.agentops.domain.recommendation.entity.AgentOpsRecommendation;
import com.svedentsov.qa.agentops.domain.recommendation.repository.AgentOpsRecommendationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsRecommendationServiceTest {

    @Mock
    private AgentOpsRecommendationRepository recommendationRepository;

    @Mock
    private AgentOpsAuditService auditService;

    private AgentOpsRecommendationService service;

    @BeforeEach
    void setUp() {
        service = new AgentOpsRecommendationService(
                recommendationRepository,
                new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules()),
                auditService
        );
    }

    @Test
    void shouldCreateRecommendationWithDefaultsAndTrimmedFields() {
        UUID recommendationId = UUID.randomUUID();
        RecommendationRequest request = RecommendationRequest.builder()
                .title("  Reduce drift  ")
                .description("  Refresh baseline data  ")
                .expectedImpact(Map.of("scoreDelta", 8))
                .build();
        when(recommendationRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsRecommendation recommendation = invocation.getArgument(0);
            recommendation.setId(recommendationId);
            recommendation.setCreatedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"));
            recommendation.setUpdatedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"));
            return Mono.just(recommendation);
        });
        when(auditService.record(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());

        StepVerifier.create(service.createRecommendation(request))
                .assertNext(response -> {
                    assertEquals(recommendationId, response.id());
                    assertEquals("Reduce drift", response.title());
                    assertEquals("Refresh baseline data", response.description());
                    assertEquals("medium", response.priority());
                    assertEquals("open", response.status());
                    assertEquals(8, response.expectedImpact().get("scoreDelta"));
                })
                .verifyComplete();

        ArgumentCaptor<AgentOpsRecommendation> captor = ArgumentCaptor.forClass(AgentOpsRecommendation.class);
        verify(recommendationRepository).save(captor.capture());
        assertEquals("Reduce drift", captor.getValue().getTitle());
        assertEquals("open", captor.getValue().getStatus());
    }

    @Test
    void shouldRejectBlankTitle() {
        RecommendationRequest request = RecommendationRequest.builder()
                .title(" ")
                .description("Valid description")
                .build();

        StepVerifier.create(service.createRecommendation(request))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void shouldClampRecommendationLimit() {
        UUID projectId = UUID.randomUUID();
        AgentOpsRecommendation recommendation = AgentOpsRecommendation.builder()
                .id(UUID.randomUUID())
                .projectId(projectId)
                .agentName("support-agent")
                .priority("high")
                .title("Fix latency")
                .description("Reduce p95")
                .expectedImpact(new AgentOpsJsonService(new ObjectMapper()).toJson(Map.of()))
                .status("open")
                .build();
        when(recommendationRepository.findRecommendations(eq(projectId), eq("support-agent"), eq("open"), eq(1)))
                .thenReturn(Flux.just(recommendation));

        StepVerifier.create(service.getRecommendations(projectId, "support-agent", "open", 0).collectList())
                .assertNext(responses -> assertEquals(1, responses.size()))
                .verifyComplete();
    }

    @Test
    void shouldPersistAutoRecommendationWithExpectedImpactWhenMissing() {
        UUID projectId = UUID.randomUUID();
        UUID recommendationId = UUID.randomUUID();
        AgentMetricsDashboardResponse.RecommendedActionDto action = AgentMetricsDashboardResponse.RecommendedActionDto.builder()
                .code("auto_failure_count_l2")
                .title("Optimize L2 fallback")
                .description("Failures increased")
                .priority("high")
                .agentLevel("L2")
                .metricCode("failure_count")
                .sourceRiskTitle("L2 failures")
                .build();
        when(recommendationRepository.findOpenByProjectAgentAndTitle(projectId, null, "Optimize L2 fallback"))
                .thenReturn(Mono.empty());
        when(recommendationRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsRecommendation recommendation = invocation.getArgument(0);
            recommendation.setId(recommendationId);
            return Mono.just(recommendation);
        });
        when(auditService.record(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());

        StepVerifier.create(service.ensureAutoRecommendations(projectId, java.util.List.of(action)))
                .assertNext(responses -> {
                    assertEquals(1, responses.size());
                    assertEquals(recommendationId, responses.getFirst().id());
                    assertEquals("failure_count", responses.getFirst().expectedImpact().get("metricCode"));
                    assertEquals("L2", responses.getFirst().expectedImpact().get("agentLevel"));
                    assertEquals("L2 failures", responses.getFirst().expectedImpact().get("sourceRiskTitle"));
                    assertEquals("agent_metrics_dashboard", responses.getFirst().expectedImpact().get("source"));
                })
                .verifyComplete();
    }

    @Test
    void shouldReuseExistingAutoRecommendation() {
        UUID projectId = UUID.randomUUID();
        AgentMetricsDashboardResponse.RecommendedActionDto action = AgentMetricsDashboardResponse.RecommendedActionDto.builder()
                .code("auto_p95_latency_sec_l6")
                .title("Inspect L6 latency")
                .description("Latency increased")
                .priority("medium")
                .agentLevel("L6")
                .metricCode("p95_latency_sec")
                .build();
        AgentOpsRecommendation existing = AgentOpsRecommendation.builder()
                .id(UUID.randomUUID())
                .projectId(projectId)
                .title("Inspect L6 latency")
                .description("Latency increased")
                .priority("medium")
                .status("open")
                .expectedImpact(new AgentOpsJsonService(new ObjectMapper()).toJson(Map.of("metricCode", "p95_latency_sec")))
                .build();
        when(recommendationRepository.findOpenByProjectAgentAndTitle(projectId, null, "Inspect L6 latency"))
                .thenReturn(Mono.just(existing));

        StepVerifier.create(service.ensureAutoRecommendations(projectId, java.util.List.of(action)))
                .assertNext(responses -> assertEquals(1, responses.size()))
                .verifyComplete();

        verify(recommendationRepository, never()).save(any());
    }
}
