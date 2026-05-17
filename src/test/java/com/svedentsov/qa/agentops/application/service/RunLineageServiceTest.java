package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.SignalMetricMappingResponse;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsRunLineageEventRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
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
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RunLineageServiceTest {

    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;

    @Mock
    private AgentOpsRunLineageEventRepository lineageEventRepository;

    @Mock
    private AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;

    @Mock
    private AgentOpsEvaluationModelVersionRepository modelVersionRepository;

    @Mock
    private SignalMetricMappingService signalMetricMappingService;

    private AgentOpsJsonService jsonService;
    private RunLineageService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new RunLineageService(
                runReadModelRepository,
                scorecardRepository,
                metricResultRepository,
                lineageEventRepository,
                evidenceArtifactRepository,
                modelVersionRepository,
                new ScoreVerdictThresholdService(
                        jsonService,
                        BigDecimal.valueOf(80),
                        BigDecimal.valueOf(60),
                        BigDecimal.valueOf(40)
                ),
                signalMetricMappingService,
                jsonService
        );
    }

    @Test
    void shouldBuildFallbackLineageFromMetricResultProvenance() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.parse("2026-04-28T10:00:00Z");

        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .agentName("Research Analyst")
                .agentLevel("L3")
                .status("completed")
                .startedAt(now.minusMinutes(2))
                .durationMs(127000L)
                .inputPayload(jsonService.toJson(Map.of("scenario", "Competitive Analysis")))
                .outputResult(jsonService.toJson(Map.of("verdict", "PASS")))
                .build();
        AgentOpsScorecard scorecard = AgentOpsScorecard.builder()
                .id(scorecardId)
                .runId(runId)
                .agentName("Research Analyst")
                .agentLevel("L3")
                .totalScore(BigDecimal.valueOf(87))
                .verdict("PASS")
                .calculatedAt(now)
                .build();
        AgentOpsMetricResult metricResult = AgentOpsMetricResult.builder()
                .id(UUID.randomUUID())
                .scorecardId(scorecardId)
                .metricCode("trace_coverage")
                .metricName("Trace Coverage")
                .groupCode("quality")
                .groupName("Quality")
                .rawValue(BigDecimal.valueOf(0.70))
                .normalizedScore(BigDecimal.valueOf(70))
                .weightPercent(BigDecimal.valueOf(7))
                .contribution(BigDecimal.valueOf(4.9))
                .status("pass")
                .collectorType("traceability")
                .provenance(jsonService.toJson(Map.of(
                        "rawSignalCode", "trace_links",
                        "rawValue", 7,
                        "derivedSignalCode", "trace_coverage",
                        "transformationRule", "links / 10"
                )))
                .calculatedAt(now)
                .build();

        when(runReadModelRepository.findRunById(runId, null)).thenReturn(Mono.just(run));
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.just(scorecard));
        when(metricResultRepository.findByScorecardId(scorecardId)).thenReturn(Flux.just(metricResult));
        when(lineageEventRepository.findByScorecardIdOrderByEventTimeAsc(scorecardId)).thenReturn(Flux.empty());
        when(evidenceArtifactRepository.findByRunIdOrderByCreatedAtAsc(runId)).thenReturn(Flux.empty());
        when(signalMetricMappingService.getMappings(
                null, null, null, null, false, null, runId, null, "Research Analyst", "L3", null, 0, 10_000, "metric"
        )).thenReturn(Mono.just(emptyMappings()));

        var response = service.getRunLineage(runId, null, null, "trace_coverage", null).block();

        assertNotNull(response);
        assertEquals(runId, response.runHeader().runId());
        assertEquals("Competitive Analysis", response.runHeader().scenario());
        assertEquals("PASS", response.runHeader().verdict());
        assertEquals(1, response.eventRows().size());
        assertEquals("trace_links", response.eventRows().get(0).rawSignalCode());
        assertEquals("trace_coverage", response.selectedSignal().selectedCode());
        assertEquals("derived_signal", response.selectedSignal().selectedType());
        assertTrue(response.selectedSignal().chain().stream().anyMatch(step -> "metric".equals(step.type())));
        assertEquals(1, response.summary().metrics());
    }

    @Test
    void shouldReturnEmptyValidResponseWithoutScorecard() {
        UUID runId = UUID.randomUUID();
        when(runReadModelRepository.findRunById(runId, null)).thenReturn(Mono.empty());
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.empty());
        when(lineageEventRepository.findByRunIdOrderByEventTimeAsc(runId)).thenReturn(Flux.empty());
        when(evidenceArtifactRepository.findByRunIdOrderByCreatedAtAsc(runId)).thenReturn(Flux.empty());
        when(signalMetricMappingService.getMappings(
                null, null, null, null, false, null, runId, null, null, null, null, 0, 10_000, "metric"
        )).thenReturn(Mono.just(emptyMappings()));

        var response = service.getRunLineage(runId, null, null, null, null).block();

        assertNotNull(response);
        assertEquals(runId, response.runHeader().runId());
        assertNull(response.runHeader().status());
        assertEquals(0, response.summary().runEvents());
        assertEquals("NO_DATA", response.selectedSignal().status());
    }

    @Test
    void shouldEnrichFallbackRowsWithSignalMetricMappingWhenProvenanceIsSparse() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .agentName("Research Analyst")
                .agentLevel("L3")
                .status("completed")
                .inputPayload(jsonService.toJson(Map.of()))
                .outputResult(jsonService.toJson(Map.of()))
                .build();
        AgentOpsScorecard scorecard = AgentOpsScorecard.builder()
                .id(scorecardId)
                .runId(runId)
                .totalScore(BigDecimal.valueOf(87))
                .verdict("PASS")
                .build();
        AgentOpsMetricResult metricResult = AgentOpsMetricResult.builder()
                .id(UUID.randomUUID())
                .scorecardId(scorecardId)
                .metricCode("trace_coverage")
                .metricName("Trace Coverage")
                .groupCode("quality")
                .groupName("Quality")
                .rawValue(BigDecimal.valueOf(0.70))
                .weightPercent(BigDecimal.valueOf(7))
                .contribution(BigDecimal.valueOf(4.9))
                .status("pass")
                .provenance(jsonService.toJson(Map.of("sourceObjectId", "obj_123")))
                .build();

        when(runReadModelRepository.findRunById(runId, null)).thenReturn(Mono.just(run));
        when(scorecardRepository.findLatestByRunId(runId)).thenReturn(Mono.just(scorecard));
        when(metricResultRepository.findByScorecardId(scorecardId)).thenReturn(Flux.just(metricResult));
        when(lineageEventRepository.findByScorecardIdOrderByEventTimeAsc(scorecardId)).thenReturn(Flux.empty());
        when(evidenceArtifactRepository.findByRunIdOrderByCreatedAtAsc(runId)).thenReturn(Flux.empty());
        when(signalMetricMappingService.getMappings(
                null, null, null, null, false, null, runId, null, "Research Analyst", "L3", null, 0, 10_000, "metric"
        )).thenReturn(Mono.just(SignalMetricMappingResponse.builder()
                .items(java.util.List.of(SignalMetricMappingResponse.SignalMetricMappingRowDto.builder()
                        .rawSignals(java.util.List.of(SignalMetricMappingResponse.SignalNodeDto.builder()
                                .id(UUID.randomUUID())
                                .code("trace_links")
                                .displayName("Trace Links")
                                .build()))
                        .transformation(SignalMetricMappingResponse.TransformationDto.builder()
                                .label("coverage.trace")
                                .operator("ratio")
                                .build())
                        .derivedSignal(SignalMetricMappingResponse.SignalNodeDto.builder()
                                .id(UUID.randomUUID())
                                .code("trace_coverage_norm")
                                .displayName("Trace Coverage Norm")
                                .build())
                        .finalMetric(SignalMetricMappingResponse.MetricNodeDto.builder()
                                .id(UUID.randomUUID())
                                .code("trace_coverage")
                                .name("Trace Coverage")
                                .build())
                        .metricGroup(SignalMetricMappingResponse.MetricGroupDto.builder()
                                .id(UUID.randomUUID())
                                .code("quality")
                                .name("Quality")
                                .build())
                        .build()))
                .build()));

        var response = service.getRunLineage(runId, null, null, null, "trace_coverage").block();

        assertNotNull(response);
        assertEquals("trace_links", response.eventRows().get(0).rawSignalCode());
        assertEquals("coverage.trace", response.eventRows().get(0).transformationRule());
        assertEquals("trace_coverage", response.eventRows().get(0).derivedSignalCode());
        assertEquals("metric", response.selectedSignal().selectedType());
        assertEquals("trace_coverage", response.selectedSignal().selectedCode());
    }

    private SignalMetricMappingResponse emptyMappings() {
        return SignalMetricMappingResponse.builder()
                .items(java.util.List.of())
                .build();
    }
}
