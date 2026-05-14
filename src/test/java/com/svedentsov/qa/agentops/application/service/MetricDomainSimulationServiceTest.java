package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScoringSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MetricDomainSimulationServiceTest {

    @Mock
    private AgentOpsEvaluationModelRepository modelRepository;

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private ScoringSimulationService scoringSimulationService;

    private MetricDomainSimulationService service;

    @BeforeEach
    void setUp() {
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules());
        service = new MetricDomainSimulationService(modelRepository, scorecardRepository, scoringSimulationService, jsonService);
    }

    @Test
    void shouldUseLatestScorecardValuesWhenRequestHasNoMetricValues() {
        UUID projectId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        ScoringSimulationResponse response = ScoringSimulationResponse.builder()
                .modelVersionId(versionId)
                .totalScore(BigDecimal.valueOf(91))
                .verdict("pass")
                .build();

        when(modelRepository.findDomainProfiles(projectId, "customer-support"))
                .thenReturn(Flux.just(AgentOpsEvaluationModel.builder()
                        .status("active")
                        .publishedVersionId(versionId)
                        .build()));
        when(scorecardRepository.findLatestForAgentLevel(versionId, projectId, null, null, null, null))
                .thenReturn(Mono.just(AgentOpsScorecard.builder()
                        .projectId(projectId)
                        .agentName("support-agent")
                        .agentLevel("L3")
                        .runId(runId)
                        .metricScores(Json.of("""
                                [
                                  {"metricCode":"accuracy","rawValue":0.95},
                                  {"metricCode":"tone","rawValue":0.90}
                                ]
                                """))
                        .build()));
        when(scoringSimulationService.simulate(eq(versionId), any(ScoringSimulationRequest.class)))
                .thenReturn(Mono.just(response));

        StepVerifier.create(service.simulate("customer-support", ScoringSimulationRequest.builder()
                        .projectId(projectId)
                        .includeDecisionSummary(true)
                        .createdBy("qa-owner")
                        .build()))
                .expectNext(response)
                .verifyComplete();

        ArgumentCaptor<ScoringSimulationRequest> captor = ArgumentCaptor.forClass(ScoringSimulationRequest.class);
        verify(scoringSimulationService).simulate(eq(versionId), captor.capture());
        ScoringSimulationRequest delegated = captor.getValue();
        assertEquals(BigDecimal.valueOf(0.95).stripTrailingZeros(), delegated.metricValues().get("accuracy").stripTrailingZeros());
        assertEquals(BigDecimal.valueOf(0.90).stripTrailingZeros(), delegated.metricValues().get("tone").stripTrailingZeros());
        assertEquals("support-agent", delegated.agentName());
        assertEquals("L3", delegated.agentLevel());
        assertEquals("qa-owner", delegated.createdBy());
        assertFalse(delegated.metricValues().isEmpty());
    }

    @Test
    void shouldFailWhenDomainHasNoRunnableProfile() {
        UUID projectId = UUID.randomUUID();
        when(modelRepository.findDomainProfiles(projectId, "unknown")).thenReturn(Flux.empty());

        StepVerifier.create(service.simulate("unknown", ScoringSimulationRequest.builder().projectId(projectId).build()))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("нет профиля"))
                .verify();
    }
}
