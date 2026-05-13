package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentEvaluationOverviewServiceTest {

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    private AgentEvaluationOverviewService service;

    @BeforeEach
    void setUp() {
        service = new AgentEvaluationOverviewService(scorecardRepository);
    }

    @Test
    void shouldReturnLatestAgentRowsAndVerdictSummary() {
        UUID projectId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        Instant start = Instant.parse("2026-04-01T00:00:00Z");
        Instant end = Instant.parse("2026-04-24T00:00:00Z");
        when(scorecardRepository.findLatestPerAgent(
                eq(projectId),
                eq(versionId),
                eq(OffsetDateTime.ofInstant(start, ZoneOffset.UTC)),
                eq(OffsetDateTime.ofInstant(end, ZoneOffset.UTC)),
                eq(11)
        )).thenReturn(Flux.just(
                scorecard("support-agent", "L3", "pass", BigDecimal.valueOf(91)),
                scorecard("content-agent", "L2", "warn", BigDecimal.valueOf(72)),
                scorecard("research-agent", "L2", "fail", BigDecimal.valueOf(48)),
                scorecard("security-agent", "L4", "blocked", BigDecimal.valueOf(10))
        ));

        StepVerifier.create(service.getOverview(projectId, versionId, start, end, 10))
                .assertNext(response -> {
                    assertEquals(4, response.summary().totalAgents());
                    assertEquals(1, response.summary().passCount());
                    assertEquals(1, response.summary().warnCount());
                    assertEquals(1, response.summary().failCount());
                    assertEquals(1, response.summary().blockedCount());
                    assertEquals("support-agent", response.agents().getFirst().agentName());
                })
                .verifyComplete();
    }

    @Test
    void shouldPassNullDateFiltersThroughRepository() {
        when(scorecardRepository.findLatestPerAgent(eq(null), eq(null), eq(null), eq(null), eq(6)))
                .thenReturn(Flux.empty());

        StepVerifier.create(service.getOverview(null, null, null, null, 5))
                .assertNext(response -> assertEquals(0, response.summary().totalAgents()))
                .verifyComplete();

        ArgumentCaptor<Integer> limitCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(scorecardRepository).findLatestPerAgent(eq(null), eq(null), eq(null), eq(null), limitCaptor.capture());
        assertEquals(6, limitCaptor.getValue());
    }

    private AgentOpsScorecard scorecard(String agentName, String level, String verdict, BigDecimal score) {
        return AgentOpsScorecard.builder()
                .id(UUID.randomUUID())
                .runId(UUID.randomUUID())
                .projectId(UUID.randomUUID())
                .agentName(agentName)
                .agentLevel(level)
                .totalScore(score)
                .verdict(verdict)
                .calculatedAt(OffsetDateTime.parse("2026-04-24T10:00:00Z"))
                .build();
    }
}
