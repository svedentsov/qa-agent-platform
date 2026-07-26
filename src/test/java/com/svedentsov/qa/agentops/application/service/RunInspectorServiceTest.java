package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalMetricMappingResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsRunLineageEventRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunTraceEventRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RunInspectorServiceTest {

    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;
    @Mock
    private AgentOpsEvaluationRunRepository evaluationRunRepository;
    @Mock
    private AgentOpsScorecardRepository scorecardRepository;
    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;
    @Mock
    private AgentOpsRunLineageEventRepository lineageEventRepository;
    @Mock
    private AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;
    @Mock
    private SignalMetricMappingService signalMetricMappingService;
    @Mock
    private AgentOpsRunSignalValueRepository runSignalValueRepository;
    @Mock
    private AgentOpsRunTraceEventRepository traceEventRepository;
    @Mock
    private AgentOpsRawSignalRepository rawSignalRepository;
    @Mock
    private AgentOpsRawSignalMetricLinkRepository signalMetricLinkRepository;
    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    @Mock
    private SignalQualityCheckService signalQualityCheckService;
    @Mock
    private SourceDataCollectionService sourceDataCollectionService;

    private AgentOpsJsonService jsonService;
    private RunInspectorService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        RunSignalValueService signalValueService = new RunSignalValueService(
                runSignalValueRepository,
                rawSignalRepository,
                metricDefinitionRepository,
                jsonService,
                sourceDataCollectionService
        );
        RunTraceEventService traceEventService = new RunTraceEventService(traceEventRepository, jsonService);
        MissingSignalService missingSignalService = new MissingSignalService(
                rawSignalRepository,
                signalMetricLinkRepository,
                metricDefinitionRepository
        );
        service = new RunInspectorService(
                runReadModelRepository,
                evaluationRunRepository,
                scorecardRepository,
                metricResultRepository,
                lineageEventRepository,
                evidenceArtifactRepository,
                signalMetricMappingService,
                signalValueService,
                traceEventService,
                new RunAnomalyService(),
                missingSignalService,
                new RunImpactService(),
                new RunInspectorRecommendationService(),
                new RunExtractedSignalRowService(),
                new RunSuspiciousValueService(),
                new RunTriggeredCheckService(jsonService),
                jsonService,
                signalQualityCheckService
        );
        lenient().when(evaluationRunRepository.findById(any(UUID.class))).thenReturn(Mono.empty());
    }

    @Test
    void shouldBuildAggregatedInspectorResponse() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        UUID scenarioBuilderDraftId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-04-28T10:00:00Z");

        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .agentName("SupportAgent")
                .agentLevel("L3")
                .status("completed")
                .startedAt(startedAt)
                .durationMs(1450L)
                .modelName("gpt-4o")
                .inputTokens(1243)
                .outputTokens(586)
                .totalTokens(1829)
                .costUsd(0.0187)
                .inputPayload(jsonService.toJson(Map.of("scenario", "Возврат товара")))
                .outputResult(jsonService.toJson(Map.of("confidence_score", 0.82)))
                .build();
        AgentOpsScorecard scorecard = AgentOpsScorecard.builder()
                .id(scorecardId)
                .runId(runId)
                .agentName("SupportAgent")
                .agentLevel("L3")
                .totalScore(BigDecimal.valueOf(78))
                .verdict("WARN")
                .calculatedAt(startedAt.plusSeconds(4))
                .build();
        AgentOpsMetricResult metricResult = AgentOpsMetricResult.builder()
                .id(UUID.randomUUID())
                .scorecardId(scorecardId)
                .metricCode("responsiveness")
                .metricName("Responsiveness")
                .groupCode("quality")
                .groupName("Quality")
                .rawValue(BigDecimal.valueOf(0.71))
                .normalizedScore(BigDecimal.valueOf(71))
                .weightPercent(BigDecimal.valueOf(20))
                .contribution(BigDecimal.valueOf(14.2))
                .status("warn")
                .collectorType("scoring")
                .provenance(jsonService.toJson(Map.of(
                        "rawSignalCode", "response_time",
                        "rawValue", 1450,
                        "derivedSignalCode", "responsiveness_score"
                )))
                .build();
        AgentOpsRunLineageEvent lineageEvent = AgentOpsRunLineageEvent.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .scorecardId(scorecardId)
                .eventTime(startedAt.plus(Duration.ofMillis(900)))
                .eventType("tool_call")
                .eventStatus("success")
                .rawSignalCode("response_time")
                .rawValue(jsonService.toJson(Map.of("value", 1450)))
                .derivedSignalCode("responsiveness_score")
                .derivedValue(BigDecimal.valueOf(0.71))
                .metricCode("responsiveness")
                .payload(jsonService.toJson(Map.of("toolName", "get_order_info", "durationMs", 412)))
                .build();

        when(runReadModelRepository.findRunById(runId, null)).thenReturn(Mono.just(run));
        when(evaluationRunRepository.findById(runId)).thenReturn(Mono.just(AgentOpsEvaluationRun.builder()
                .id(runId)
                .scenarioBuilderDraftId(scenarioBuilderDraftId)
                .environment("stage")
                .build()));
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.just(scorecard));
        when(metricResultRepository.findByScorecardId(scorecardId)).thenReturn(Flux.just(metricResult));
        when(lineageEventRepository.findByScorecardIdOrderByEventTimeAsc(scorecardId)).thenReturn(Flux.just(lineageEvent));
        when(evidenceArtifactRepository.findByRunIdOrderByCreatedAtAsc(runId)).thenReturn(Flux.empty());
        when(signalMetricMappingService.getMappings(
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                eq(false),
                nullable(UUID.class),
                eq(runId),
                nullable(UUID.class),
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                eq(0),
                eq(10_000),
                eq("metric")
        )).thenReturn(Mono.just(emptyMappings()));
        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(
                rawSignal("response_time", true, "runtime"),
                rawSignal("user_satisfaction", true, "post-run survey")
        ));
        when(runSignalValueRepository.findByRunIdOrderByObservedAtAsc(runId)).thenReturn(Flux.empty());
        when(traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(runId)).thenReturn(Flux.empty());
        when(signalQualityCheckService.getLatestCheck(any(UUID.class))).thenReturn(Mono.empty());
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(signalMetricLinkRepository.findBySignalIds(org.mockito.ArgumentMatchers.any(UUID[].class))).thenReturn(Flux.empty());

        RunInspectorResponse response = service.getRunInspector(runId, null, null, "response_time", "responsiveness", false).block();

        assertNotNull(response);
        assertEquals(runId, response.runHeader().runId());
        assertEquals(scenarioBuilderDraftId, response.runHeader().scenarioBuilderDraftId());
        assertEquals("/ai-agent-testing/scenarios/new?draftId=" + scenarioBuilderDraftId, response.runHeader().scenarioBuilderUrl());
        assertEquals("Возврат товара", response.runHeader().scenario());
        assertTrue(response.rawSignals().stream().anyMatch(signal -> "response_time".equals(signal.code())));
        assertTrue(response.derivedSignals().stream().anyMatch(signal -> "responsiveness_score".equals(signal.code())));
        assertEquals(1, response.metricsImpact().size());
        assertTrue(response.extractedSignals().stream().anyMatch(signal -> "response_time".equals(signal.signalCode())));
        assertNotNull(response.scoreSummary());
        assertTrue(response.anomalies().stream().anyMatch(anomaly -> "metric_responsiveness_risk".equals(anomaly.code())));
        assertFalse(response.missingSignals().stream().anyMatch(signal -> "user_satisfaction".equals(signal.signalCode())));
        assertEquals("response_time", response.selectedContext().selectedSignalCode());
        assertEquals("responsiveness", response.selectedContext().selectedMetricCode());
        assertNotNull(response.selectedContext().signal());
        assertNotNull(response.scoreImpact());
        assertNotNull(response.confidenceImpact());
    }

    @Test
    void shouldPopulateRuntimeOnlyRunInspector() {
        UUID runId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-05-04T19:15:41Z");
        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .agentName("test-detail")
                .status("SUCCESS")
                .startedAt(startedAt)
                .durationMs(9288L)
                .inputPayload(jsonService.toJson(Map.of("scenario", "detail-generation")))
                .outputResult(jsonService.toJson(Map.of("confidence_score", 0.91)))
                .build();

        when(runReadModelRepository.findRunById(runId, null)).thenReturn(Mono.just(run));
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.empty());
        when(lineageEventRepository.findByRunIdOrderByEventTimeAsc(runId)).thenReturn(Flux.empty());
        when(evidenceArtifactRepository.findByRunIdOrderByCreatedAtAsc(runId)).thenReturn(Flux.empty());
        when(signalMetricMappingService.getMappings(
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                eq(false),
                nullable(UUID.class),
                eq(runId),
                nullable(UUID.class),
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                eq(0),
                eq(10_000),
                eq("metric")
        )).thenReturn(Mono.just(emptyMappings()));
        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(
                rawSignal("response_time", false, "runtime"),
                rawSignal("resolution_status", false, "runtime"),
                rawSignal("confidence_score", false, "runtime")
        ));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(runSignalValueRepository.findByRunIdOrderByObservedAtAsc(runId)).thenReturn(Flux.empty());
        when(traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(runId)).thenReturn(Flux.empty());
        when(signalQualityCheckService.getLatestCheck(any(UUID.class))).thenReturn(Mono.empty());

        RunInspectorResponse response = service.getRunInspector(runId, null, null, null, null, false).block();

        assertNotNull(response);
        assertEquals("test-detail", response.runHeader().agentName());
        assertEquals("pass", response.runHeader().verdict());
        assertEquals("detail-generation", response.runHeader().scenario());
        assertNotNull(response.scoreSummary());
        assertTrue(response.extractedSignals().stream().anyMatch(signal -> "prompt".equals(signal.signalCode())));
        assertTrue(response.extractedSignals().stream().anyMatch(signal -> "response".equals(signal.signalCode())));
        assertTrue(response.rawSignals().stream().anyMatch(signal -> "response_time".equals(signal.code())));
        assertTrue(response.rawSignals().stream().anyMatch(signal -> "resolution_status".equals(signal.code())));
        assertTrue(response.traceEvents().isEmpty());
    }

    private AgentOpsRawSignal rawSignal(String code, boolean required, String frequency) {
        return AgentOpsRawSignal.builder()
                .id(UUID.randomUUID())
                .code(code)
                .displayName(code)
                .signalType("raw")
                .required(required)
                .frequency(frequency)
                .description(frequency)
                .qualityStatus("high")
                .build();
    }

    private SignalMetricMappingResponse emptyMappings() {
        return SignalMetricMappingResponse.builder()
                .items(List.of())
                .build();
    }
}
