package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunTraceEventRepository;
import com.svedentsov.qa.agentops.domain.scenariobuilder.entity.AgentOpsScenarioDraft;
import com.svedentsov.qa.agentops.domain.scenariobuilder.repository.AgentOpsScenarioDraftRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentOpsScenarioOverviewServiceTest {

    @Test
    void shouldBuildBaselineComparisonFromRealScorecardsAndMetricResults() {
        UUID draftId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID currentScorecardId = UUID.randomUUID();
        UUID baselineScorecardId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.parse("2026-05-23T10:00:00Z");

        AgentRegistryService agentRegistryService = mock(AgentRegistryService.class);
        AgentOpsScenarioDraftRepository draftRepository = mock(AgentOpsScenarioDraftRepository.class);
        AgentOpsEvaluationRunRepository runRepository = mock(AgentOpsEvaluationRunRepository.class);
        AgentOpsEvaluationRunScenarioRepository runScenarioRepository = mock(AgentOpsEvaluationRunScenarioRepository.class);
        AgentOpsScorecardRepository scorecardRepository = mock(AgentOpsScorecardRepository.class);
        AgentOpsMetricResultRepository metricResultRepository = mock(AgentOpsMetricResultRepository.class);
        AgentOpsRunTraceEventRepository traceEventRepository = mock(AgentOpsRunTraceEventRepository.class);
        AgentOpsScenarioOverviewService service = new AgentOpsScenarioOverviewService(
                agentRegistryService,
                draftRepository,
                runRepository,
                runScenarioRepository,
                scorecardRepository,
                metricResultRepository,
                traceEventRepository,
                new AgentOpsJsonService(new ObjectMapper())
        );

        AgentOpsScenarioDraft draft = AgentOpsScenarioDraft.builder()
                .id(draftId)
                .projectId(projectId)
                .qualityThreshold(BigDecimal.valueOf(90))
                .compareWithBaseline(true)
                .baselineId(baselineScorecardId)
                .build();
        AgentOpsEvaluationRun run = AgentOpsEvaluationRun.builder()
                .id(runId)
                .scenarioBuilderDraftId(draftId)
                .status("completed")
                .build();
        AgentOpsScorecard current = scorecard(currentScorecardId, runId, projectId, modelVersionId, "agent-1", BigDecimal.valueOf(0.90), now);
        AgentOpsScorecard baseline = scorecard(baselineScorecardId, UUID.randomUUID(), projectId, modelVersionId, "agent-1", BigDecimal.valueOf(0.80), now.minusDays(3));
        AgentOpsScorecard oldOne = scorecard(UUID.randomUUID(), UUID.randomUUID(), projectId, modelVersionId, "agent-1", BigDecimal.valueOf(0.82), now.minusDays(2));
        AgentOpsScorecard oldTwo = scorecard(UUID.randomUUID(), UUID.randomUUID(), projectId, modelVersionId, "agent-1", BigDecimal.valueOf(0.86), now.minusDays(1));

        when(draftRepository.findById(draftId)).thenReturn(Mono.just(draft));
        when(runRepository.findLatestByScenarioBuilderDraftId(draftId)).thenReturn(Mono.just(run));
        when(runRepository.findRecentByScenarioBuilderDraftId(draftId, 5)).thenReturn(Flux.just(run));
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.just(current));
        when(runScenarioRepository.findByRunId(runId)).thenReturn(Flux.just(
                AgentOpsEvaluationRunScenario.builder().runId(runId).status("completed").verdict("PASS").build()
        ));
        when(traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(runId)).thenReturn(Flux.empty());
        when(metricResultRepository.findByScorecardId(currentScorecardId)).thenReturn(Flux.just(metric(currentScorecardId, "matching_quality", BigDecimal.valueOf(0.90), null)));
        when(scorecardRepository.findById(baselineScorecardId)).thenReturn(Mono.just(baseline));
        when(metricResultRepository.findByScorecardId(baselineScorecardId)).thenReturn(Flux.just(metric(baselineScorecardId, "matching_quality", BigDecimal.valueOf(0.80), "passed")));
        when(scorecardRepository.findRecentComparable(projectId, modelVersionId, "agent-1", currentScorecardId, 7))
                .thenReturn(Flux.just(oldTwo, oldOne));

        StepVerifier.create(service.getDraftOverview(draftId))
                .assertNext(overview -> {
                    assertThat(overview.baselineComparison().baselineFound()).isTrue();
                    assertThat(overview.baselineComparison().deltaPercent()).isEqualByComparingTo("12.5");
                    assertThat(overview.baselineComparison().metricDeltas()).hasSize(1);
                    assertThat(overview.baselineComparison().series()).hasSize(3);
                    assertThat(overview.qualityGate()).isNotNull();
                    assertThat(overview.runHistory()).singleElement().satisfies(history -> assertThat(history.runId()).isEqualTo(runId));
                    assertThat(overview.criteria()).singleElement().satisfies(row -> {
                        assertThat(row.code()).isEqualTo("matching_quality");
                        assertThat(row.metricCode()).isEqualTo("matching_quality");
                        assertThat(row.status()).isEqualTo("passed");
                    });
                })
                .verifyComplete();
    }

    private AgentOpsScorecard scorecard(
            UUID id,
            UUID runId,
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            BigDecimal score,
            OffsetDateTime calculatedAt
    ) {
        return AgentOpsScorecard.builder()
                .id(id)
                .runId(runId)
                .projectId(projectId)
                .modelVersionId(modelVersionId)
                .agentName(agentName)
                .totalScore(score)
                .calculatedAt(calculatedAt)
                .build();
    }

    private AgentOpsMetricResult metric(UUID scorecardId, String code, BigDecimal score, String status) {
        return AgentOpsMetricResult.builder()
                .scorecardId(scorecardId)
                .metricCode(code)
                .metricName(code)
                .normalizedScore(score)
                .weightPercent(BigDecimal.ONE)
                .status(status)
                .build();
    }
}
