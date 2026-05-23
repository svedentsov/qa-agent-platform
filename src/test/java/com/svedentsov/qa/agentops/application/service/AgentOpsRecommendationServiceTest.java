package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.RecommendationRequest;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsRecommendationServiceTest {

    @Mock
    private AgentOpsRecommendationRepository recommendationRepository;

    @Mock
    private AgentOpsAuditService auditService;

    @Mock
    private AgentOpsActorResolver actorResolver;

    private AgentOpsRecommendationService service;

    @BeforeEach
    void setUp() {
        service = new AgentOpsRecommendationService(
                recommendationRepository,
                new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules()),
                auditService,
                actorResolver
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
        when(actorResolver.resolve(null)).thenReturn(Mono.just("security-user"));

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

}
