package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsRunLineageEventRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RunLineagePersistenceServiceTest {

    @Mock
    private AgentOpsRunLineageEventRepository lineageEventRepository;

    @Mock
    private AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;

    @Mock
    private AgentOpsEvidenceLinkRepository evidenceLinkRepository;

    private AgentOpsJsonService jsonService;
    private RunLineagePersistenceService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new RunLineagePersistenceService(lineageEventRepository, evidenceArtifactRepository, evidenceLinkRepository, jsonService);
    }

    @Test
    void shouldPersistEvidenceArtifactAndLineageEventFromProvenance() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        AgentOpsScorecard scorecard = AgentOpsScorecard.builder()
                .id(scorecardId)
                .runId(runId)
                .calculatedAt(OffsetDateTime.parse("2026-04-28T10:00:00Z"))
                .build();
        ScoringSimulationResponse.MetricScoreDto score = ScoringSimulationResponse.MetricScoreDto.builder()
                .metricCode("trace_coverage")
                .metricName("Trace Coverage")
                .groupCode("quality")
                .groupName("Quality")
                .rawValue(BigDecimal.valueOf(0.7))
                .weightPercent(BigDecimal.valueOf(7))
                .effectiveWeightPercent(BigDecimal.valueOf(7))
                .contribution(BigDecimal.valueOf(4.9))
                .status("pass")
                .build();
        CollectedMetricValue provenance = new CollectedMetricValue(
                "trace_coverage",
                BigDecimal.valueOf(0.7),
                "traceability",
                BigDecimal.valueOf(0.95),
                null,
                Map.of(
                        "rawSignalCode", "trace_links",
                        "rawValue", 7,
                        "derivedSignalCode", "trace_coverage",
                        "transformationRule", "links / 10",
                        "sourceObjectId", "obj_123",
                        "sourceObjectType", "trace"
                )
        );

        when(evidenceArtifactRepository.save(any())).thenAnswer(invocation -> {
            AgentOpsEvidenceArtifact artifact = invocation.getArgument(0);
            artifact.setId(artifactId);
            return Mono.just(artifact);
        });
        when(lineageEventRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(evidenceLinkRepository.findByRunIdAndMetricCodeAndObjectRef(runId, "trace_coverage", "obj_123"))
                .thenReturn(Flux.empty());
        when(evidenceLinkRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        service.persistScorecardLineage(scorecard, List.of(score), Map.of("trace_coverage", provenance)).block();

        ArgumentCaptor<AgentOpsEvidenceArtifact> artifactCaptor = ArgumentCaptor.forClass(AgentOpsEvidenceArtifact.class);
        verify(evidenceArtifactRepository).save(artifactCaptor.capture());
        assertEquals(runId, artifactCaptor.getValue().getRunId());
        assertEquals("trace", artifactCaptor.getValue().getArtifactType());
        assertEquals("agentops://evidence/obj_123", artifactCaptor.getValue().getUri());
        assertEquals("trace_coverage", jsonService.toMap(artifactCaptor.getValue().getMetadata()).get("metricCode"));

        ArgumentCaptor<AgentOpsRunLineageEvent> eventCaptor = ArgumentCaptor.forClass(AgentOpsRunLineageEvent.class);
        verify(lineageEventRepository).save(eventCaptor.capture());
        AgentOpsRunLineageEvent event = eventCaptor.getValue();
        assertEquals(runId, event.getRunId());
        assertEquals(scorecardId, event.getScorecardId());
        assertEquals(artifactId, event.getEvidenceArtifactId());
        assertEquals("trace_links", event.getRawSignalCode());
        assertEquals("links / 10", event.getTransformationRule());
        assertEquals("trace_coverage", event.getDerivedSignalCode());
        assertEquals("trace_coverage", event.getMetricCode());
        assertNotNull(event.getPayload());

        ArgumentCaptor<AgentOpsEvidenceLink> linkCaptor = ArgumentCaptor.forClass(AgentOpsEvidenceLink.class);
        verify(evidenceLinkRepository).save(linkCaptor.capture());
        AgentOpsEvidenceLink link = linkCaptor.getValue();
        assertEquals(runId, link.getRunId());
        assertEquals(scorecardId, link.getScorecardId());
        assertEquals(artifactId, link.getEvidenceArtifactId());
        assertEquals("trace_coverage", link.getMetricCode());
        assertEquals("trace_links", link.getSignalCode());
        assertEquals("trace", link.getObjectType());
        assertEquals("obj_123", link.getObjectRef());
        assertEquals("partial", link.getRelationStatus());
        assertEquals(new BigDecimal("70.00"), link.getCoveragePercent());
    }

    @Test
    void shouldNotTreatFormulaDependencySignalCodeAsRawObservation() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        AgentOpsScorecard scorecard = AgentOpsScorecard.builder()
                .id(scorecardId)
                .runId(runId)
                .calculatedAt(OffsetDateTime.parse("2026-04-28T10:00:00Z"))
                .build();
        ScoringSimulationResponse.MetricScoreDto score = ScoringSimulationResponse.MetricScoreDto.builder()
                .metricCode("reliability_error_score")
                .rawValue(BigDecimal.ONE)
                .weightPercent(BigDecimal.ONE)
                .effectiveWeightPercent(BigDecimal.ONE)
                .contribution(BigDecimal.ONE)
                .status("pass")
                .build();
        CollectedMetricValue provenance = new CollectedMetricValue(
                "reliability_error_score",
                BigDecimal.ONE,
                "run_signal_derivation",
                null,
                null,
                Map.of(
                        "signalCode", "error_rate",
                        "formula", "1 - error_rate"
                )
        );

        when(evidenceArtifactRepository.save(any())).thenAnswer(invocation ->
                Mono.just(invocation.getArgument(0)));
        when(lineageEventRepository.save(any())).thenAnswer(invocation ->
                Mono.just(invocation.getArgument(0)));
        when(evidenceLinkRepository.findByRunIdAndMetricCodeAndObjectRef(any(), any(), any()))
                .thenReturn(Flux.empty());
        when(evidenceLinkRepository.save(any())).thenAnswer(invocation ->
                Mono.just(invocation.getArgument(0)));

        service.persistScorecardLineage(scorecard, List.of(score), Map.of(score.metricCode(), provenance)).block();

        ArgumentCaptor<AgentOpsRunLineageEvent> eventCaptor = ArgumentCaptor.forClass(AgentOpsRunLineageEvent.class);
        verify(lineageEventRepository).save(eventCaptor.capture());
        AgentOpsRunLineageEvent event = eventCaptor.getValue();
        assertNull(event.getRawSignalCode());
        assertEquals("reliability_error_score", event.getDerivedSignalCode());
        assertEquals(BigDecimal.ONE, event.getDerivedValue());
    }
}
