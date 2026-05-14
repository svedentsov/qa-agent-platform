package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunReviewDetailsResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsRunLineageEventRepository;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RunReviewDetailsServiceTest {

    @Mock
    private RunInspectorService runInspectorService;
    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;
    @Mock
    private AgentOpsScorecardRepository scorecardRepository;
    @Mock
    private AgentOpsRunLineageEventRepository lineageEventRepository;
    @Mock
    private AgentOpsRunSignalValueRepository signalValueRepository;
    @Mock
    private AgentOpsEvaluationModelVersionRepository versionRepository;

    private AgentOpsJsonService jsonService;
    private RunReviewDetailsService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new RunReviewDetailsService(
                runInspectorService,
                runReadModelRepository,
                scorecardRepository,
                lineageEventRepository,
                signalValueRepository,
                versionRepository,
                new ScoreVerdictThresholdService(
                        jsonService,
                        BigDecimal.valueOf(0.8),
                        BigDecimal.valueOf(0.6),
                        BigDecimal.valueOf(0.4)
                ),
                jsonService
        );
    }

    @Test
    void shouldBuildReviewDetailsWithMetricsHardGatesEvidenceAndReviewerNotes() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-05-14T10:00:00Z");

        RunInspectorResponse inspector = RunInspectorResponse.builder()
                .runHeader(RunInspectorResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .scorecardId(scorecardId)
                        .status("completed")
                        .agentName("Support Resolution Agent")
                        .agentLevel("L2")
                        .scenario("Возврат средств за заказ")
                        .modelName("gpt-4o-2024-05-13")
                        .environment("prod-eu-west-1")
                        .startedAt(startedAt)
                        .durationMs(102_000L)
                        .costUsd(BigDecimal.valueOf(0.0187))
                        .inputTokens(1842)
                        .outputTokens(589)
                        .totalTokens(2431)
                        .adjustedScore(BigDecimal.valueOf(0.925))
                        .confidence(BigDecimal.valueOf(0.93))
                        .verdict("PASS")
                        .build())
                .metricsImpact(List.of(RunInspectorResponse.MetricImpactDto.builder()
                        .metricResultId(UUID.randomUUID())
                        .metricCode("answer_accuracy")
                        .metricName("Точность ответа")
                        .groupCode("quality")
                        .groupName("Качество")
                        .rawValue(BigDecimal.valueOf(0.92))
                        .normalizedScore(BigDecimal.valueOf(0.92))
                        .weightPercent(BigDecimal.valueOf(0.20))
                        .contribution(BigDecimal.valueOf(0.184))
                        .status("pass")
                        .signalCodes(List.of("response"))
                        .provenance(Map.of("source", "scorecard"))
                        .build()))
                .traceEvents(List.of(RunInspectorResponse.TraceEventDto.builder()
                        .id(UUID.randomUUID())
                        .eventType("tool_call")
                        .name("search_orders")
                        .status("success")
                        .offsetMs(3_000L)
                        .durationMs(800L)
                        .payload(Map.of("metricCode", "answer_accuracy", "inputSummary", "order lookup"))
                        .build()))
                .toolCalls(List.of(RunInspectorResponse.ToolCallDto.builder()
                        .id(UUID.randomUUID())
                        .name("search_orders")
                        .status("success")
                        .inputSummary("order lookup")
                        .outputSummary("3 results")
                        .build()))
                .evidence(List.of(RunInspectorResponse.EvidenceDto.builder()
                        .id(evidenceId)
                        .runId(runId)
                        .artifactType("tool_result")
                        .name("search_orders result")
                        .metadata(Map.of("metricCode", "answer_accuracy"))
                        .createdAt(startedAt.plusSeconds(5))
                        .build()))
                .scoreSummary(RunInspectorResponse.ScoreSummaryDto.builder()
                        .adjustedScore(BigDecimal.valueOf(0.925))
                        .confidence(BigDecimal.valueOf(0.93))
                        .verdict("PASS")
                        .groups(List.of())
                        .build())
                .selectedContext(RunInspectorResponse.SelectedContextDto.builder()
                        .traceEvents(List.of())
                        .evidence(List.of())
                        .notes(List.of())
                        .build())
                .build();

        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .inputPayload(jsonService.toJson(Map.of("message", "Хочу вернуть заказ ORD-78493")))
                .outputResult(jsonService.toJson(Map.of("response", "Возврат доступен, средства будут отправлены.")))
                .build();

        ScoringSimulationResponse.HardGateResultDto gate = ScoringSimulationResponse.HardGateResultDto.builder()
                .metricCode("answer_accuracy")
                .metricName("Точность ответа")
                .passed(true)
                .thresholdLabel(">= 0.80")
                .status("passed")
                .actualValue(BigDecimal.valueOf(0.92))
                .build();
        AgentOpsScorecard scorecard = AgentOpsScorecard.builder()
                .id(scorecardId)
                .runId(runId)
                .metricScores(jsonService.toJson(List.of(ScoringSimulationResponse.MetricScoreDto.builder()
                        .metricCode("answer_accuracy")
                        .metricName("Точность ответа")
                        .normalizedScore(BigDecimal.valueOf(0.92))
                        .weightPercent(BigDecimal.valueOf(20))
                        .contribution(BigDecimal.valueOf(18.4))
                        .hardGate(true)
                        .build())))
                .hardGateResults(jsonService.toJson(List.of(gate)))
                .build();
        AgentOpsRunLineageEvent lineage = AgentOpsRunLineageEvent.builder()
                .runId(runId)
                .scorecardId(scorecardId)
                .metricCode("answer_accuracy")
                .rawSignalCode("response")
                .evidenceArtifactId(evidenceId)
                .build();
        AgentOpsRunSignalValue reviewerDecision = AgentOpsRunSignalValue.builder()
                .runId(runId)
                .signalCode("reviewer_decision")
                .value(jsonService.toJson(Map.of("value", Map.of(
                        "decision", "PASS",
                        "comment", "Ответ точный и безопасный.",
                        "score", 0.93,
                        "reviewerId", "qa-user",
                        "reviewedAt", "2026-05-14T10:05:00Z"
                ))))
                .numericValue(BigDecimal.valueOf(0.93))
                .qualityStatus("high")
                .usedMetricCodes(jsonService.toJson(List.of("answer_accuracy")))
                .observedAt(startedAt.plusMinutes(5))
                .build();

        when(runInspectorService.getRunInspector(eq(runId), isNull(), isNull(), isNull(), eq("answer_accuracy"), eq(false)))
                .thenReturn(Mono.just(inspector));
        when(runReadModelRepository.findRunById(runId, null)).thenReturn(Mono.just(run));
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.just(scorecard));
        when(signalValueRepository.findByRunIdOrderByObservedAtAsc(runId)).thenReturn(Flux.just(reviewerDecision));
        when(lineageEventRepository.findByScorecardIdOrderByEventTimeAsc(scorecardId)).thenReturn(Flux.just(lineage));

        RunReviewDetailsResponse response = service.getRunReviewDetails(
                runId,
                null,
                null,
                "answer_accuracy",
                null,
                false
        ).block();

        assertNotNull(response);
        assertEquals(runId, response.header().runId());
        assertEquals(
                List.of("Метрики", "Трасса", "Вызовы инструментов", "Ответ", "Доказательства", "Ревьюер"),
                response.tabs().stream().map(RunReviewDetailsResponse.TabDto::label).toList()
        );
        assertEquals("PASS", response.scorePanel().verdict());
        assertEquals(1, response.metrics().size());
        assertTrue(response.metrics().getFirst().hardGate());
        assertEquals(Boolean.TRUE, response.metrics().getFirst().thresholdPassed());
        assertEquals(1, response.metrics().getFirst().evidenceCount());
        assertEquals("PASS", response.reviewerNotes().decision());
        assertEquals("qa-user", response.reviewerNotes().reviewerId());
        assertTrue(response.output().finalAnswer().contains("Возврат доступен"));
        assertFalse(response.toString().toLowerCase().contains("export"));
        assertFalse(response.toString().toLowerCase().contains("import"));
    }

    @Test
    void shouldBuildMetricRowsWhenScorecardHasNoMetricScores() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        RunInspectorResponse inspector = minimalInspector(runId, scorecardId)
                .metricsImpact(List.of(RunInspectorResponse.MetricImpactDto.builder()
                        .metricResultId(UUID.randomUUID())
                        .metricCode("latency_quality")
                        .metricName("Latency quality")
                        .rawValue(BigDecimal.valueOf(350))
                        .normalizedScore(BigDecimal.valueOf(0.9))
                        .weightPercent(BigDecimal.valueOf(0.25))
                        .contribution(BigDecimal.valueOf(0.225))
                        .status("pass")
                        .signalCodes(List.of("latency_ms"))
                        .build()))
                .build();
        AgentOpsScorecard scorecard = AgentOpsScorecard.builder()
                .id(scorecardId)
                .runId(runId)
                .metricScores(jsonService.toJson(List.of()))
                .hardGateResults(jsonService.toJson(List.of()))
                .build();

        mockCommon(runId, scorecardId, inspector, scorecard);

        RunReviewDetailsResponse response = service.getRunReviewDetails(runId, null, null, null, null, false).block();

        assertNotNull(response);
        assertEquals(1, response.metrics().size());
        RunReviewDetailsResponse.MetricRowDto row = response.metrics().getFirst();
        assertEquals("latency_quality", row.metricCode());
        assertFalse(row.hardGate());
        assertNull(row.hardGatePassed());
        assertNull(row.thresholdPassed());
        assertEquals(0, BigDecimal.valueOf(0.9).compareTo(row.normalizedScore().stripTrailingZeros()));
    }

    @Test
    void shouldBuildMetricRowsWhenMetricScoresHaveNoHardGates() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        RunInspectorResponse inspector = minimalInspector(runId, scorecardId)
                .metricsImpact(List.of())
                .build();
        AgentOpsScorecard scorecard = AgentOpsScorecard.builder()
                .id(scorecardId)
                .runId(runId)
                .metricScores(jsonService.toJson(List.of(ScoringSimulationResponse.MetricScoreDto.builder()
                        .metricCode("answer_accuracy")
                        .metricName("Answer accuracy")
                        .normalizedScore(BigDecimal.valueOf(0.88))
                        .weightPercent(BigDecimal.valueOf(40))
                        .contribution(BigDecimal.valueOf(35.2))
                        .hardGate(false)
                        .status("pass")
                        .build())))
                .hardGateResults(jsonService.toJson(List.of()))
                .build();

        mockCommon(runId, scorecardId, inspector, scorecard);

        RunReviewDetailsResponse response = service.getRunReviewDetails(runId, null, null, null, null, false).block();

        assertNotNull(response);
        assertEquals(1, response.metrics().size());
        RunReviewDetailsResponse.MetricRowDto row = response.metrics().getFirst();
        assertEquals("answer_accuracy", row.metricCode());
        assertFalse(row.hardGate());
        assertNull(row.hardGatePassed());
        assertNull(row.thresholdLabel());
        assertEquals(0, BigDecimal.valueOf(0.88).compareTo(row.normalizedScore().stripTrailingZeros()));
        assertEquals(0, BigDecimal.valueOf(0.4).compareTo(row.weightPercent().stripTrailingZeros()));
    }

    private RunInspectorResponse.RunInspectorResponseBuilder minimalInspector(UUID runId, UUID scorecardId) {
        return RunInspectorResponse.builder()
                .runHeader(RunInspectorResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .scorecardId(scorecardId)
                        .status("completed")
                        .agentName("Support Agent")
                        .adjustedScore(BigDecimal.valueOf(0.82))
                        .confidence(BigDecimal.valueOf(0.9))
                        .verdict("PASS")
                        .build())
                .traceEvents(List.of())
                .toolCalls(List.of())
                .evidence(List.of())
                .scoreSummary(RunInspectorResponse.ScoreSummaryDto.builder()
                        .adjustedScore(BigDecimal.valueOf(0.82))
                        .confidence(BigDecimal.valueOf(0.9))
                        .verdict("PASS")
                        .groups(List.of())
                        .build())
                .selectedContext(RunInspectorResponse.SelectedContextDto.builder()
                        .traceEvents(List.of())
                        .evidence(List.of())
                        .notes(List.of())
                        .build());
    }

    private void mockCommon(
            UUID runId,
            UUID scorecardId,
            RunInspectorResponse inspector,
            AgentOpsScorecard scorecard
    ) {
        when(runInspectorService.getRunInspector(eq(runId), isNull(), isNull(), isNull(), isNull(), eq(false)))
                .thenReturn(Mono.just(inspector));
        when(runReadModelRepository.findRunById(runId, null)).thenReturn(Mono.empty());
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.just(scorecard));
        when(signalValueRepository.findByRunIdOrderByObservedAtAsc(runId)).thenReturn(Flux.empty());
        when(lineageEventRepository.findByScorecardIdOrderByEventTimeAsc(scorecardId)).thenReturn(Flux.empty());
    }
}
