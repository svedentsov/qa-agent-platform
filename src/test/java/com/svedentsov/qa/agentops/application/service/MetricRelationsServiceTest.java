package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metricrelations.entity.AgentOpsMetricRelation;
import com.svedentsov.qa.agentops.domain.metricrelations.repository.AgentOpsMetricRelationRepository;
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
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MetricRelationsServiceTest {

    @Mock
    private AgentOpsMetricRelationRepository relationRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    @Mock
    private AgentOpsMetricGroupRepository groupRepository;

    @Mock
    private AgentOpsScorecardRepository scorecardRepository;

    @Mock
    private ScorecardService scorecardService;

    @Mock
    private EvaluationModelVersionResolver modelVersionResolver;

    private AgentOpsJsonService jsonService;
    private MetricRelationsService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper());
        service = new MetricRelationsService(
                relationRepository,
                metricDefinitionRepository,
                groupRepository,
                scorecardRepository,
                scorecardService,
                modelVersionResolver,
                jsonService
        );
    }

    @Test
    void shouldBuildRelationsGraphWithoutScorecardData() {
        UUID versionId = UUID.randomUUID();
        AgentOpsMetricGroup quality = group("quality", "Quality");
        AgentOpsMetricGroup safety = group("safety", "Safety");
        AgentOpsMetricDefinition citation = metric("citation_coverage", "Citation Coverage", quality.getId());
        AgentOpsMetricDefinition hallucination = metric("hallucination_risk", "Hallucination Risk", safety.getId());
        AgentOpsMetricRelation relation = relation(citation.getId(), hallucination.getId(), "negative", true);

        when(modelVersionResolver.resolvePublished(versionId, null))
                .thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder().id(versionId).build()));
        when(relationRepository.findActiveByFilters(eq("all"), eq("all"), eq(false))).thenReturn(Flux.just(relation));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(citation, hallucination));
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(quality, safety));
        when(scorecardRepository.findLatestForAgentLevel(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());

        var response = service.getMetricRelations(
                versionId,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                null,
                null,
                null,
                null,
                "citation_coverage",
                "hallucination_risk"
        ).block();

        assertNotNull(response);
        assertEquals("relations-only", response.headerMeta().dataFreshness());
        assertEquals(2, response.nodes().size());
        assertEquals(1, response.edges().size());
        assertEquals("negative", response.edges().getFirst().relationType());
        assertEquals(1, response.matrix().size());
        assertNotNull(response.selectedRelation());
        assertEquals("citation_coverage", response.selectedRelation().source().metricCode());
        assertEquals("hallucination_risk", response.selectedRelation().target().metricCode());
        assertFalse(response.rules().isEmpty());
    }

    @Test
    void shouldEnrichRelationsWithScorecardDataAndRules() {
        UUID versionId = UUID.randomUUID();
        AgentOpsMetricGroup quality = group("quality", "Quality");
        AgentOpsMetricDefinition drift = metric("baseline_drift", "Baseline Drift", quality.getId());
        AgentOpsMetricDefinition accuracy = metric("accuracy", "Accuracy", quality.getId());
        AgentOpsMetricRelation relation = relation(drift.getId(), accuracy.getId(), "negative", true);
        AgentOpsScorecard currentCard = AgentOpsScorecard.builder().id(UUID.randomUUID()).build();
        AgentOpsScorecard compareCard = AgentOpsScorecard.builder().id(UUID.randomUUID()).build();

        when(modelVersionResolver.resolvePublished(versionId, null))
                .thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder().id(versionId).build()));
        when(relationRepository.findActiveByFilters(eq("negative"), eq("direct"), eq(true))).thenReturn(Flux.just(relation));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.just(drift, accuracy));
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(quality));
        when(scorecardRepository.findLatestForAgentLevel(any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.just(currentCard), Mono.just(compareCard));
        when(scorecardService.mapScorecard(currentCard)).thenReturn(scorecard(
                score(drift.getId(), "baseline_drift", "Baseline Drift", BigDecimal.valueOf(0.2), BigDecimal.valueOf(0.2), "WARN"),
                score(accuracy.getId(), "accuracy", "Accuracy", BigDecimal.valueOf(0.7), BigDecimal.valueOf(0.7), "WARN")
        ));
        when(scorecardService.mapScorecard(compareCard)).thenReturn(scorecard(
                score(drift.getId(), "baseline_drift", "Baseline Drift", BigDecimal.valueOf(0.1), BigDecimal.valueOf(0.1), "PASS"),
                score(accuracy.getId(), "accuracy", "Accuracy", BigDecimal.valueOf(0.85), BigDecimal.valueOf(0.85), "PASS")
        ));

        var response = service.getMetricRelations(
                versionId,
                null,
                null,
                "L3",
                null,
                "negative",
                "direct",
                true,
                Instant.parse("2026-04-20T00:00:00Z"),
                Instant.parse("2026-04-26T23:59:59Z"),
                Instant.parse("2026-04-13T00:00:00Z"),
                Instant.parse("2026-04-19T23:59:59Z"),
                "baseline_drift",
                "accuracy"
        ).block();

        assertNotNull(response);
        assertEquals("scorecard", response.headerMeta().dataFreshness());
        assertEquals(1, response.edges().size());
        assertEquals("baseline_drift", response.selectedRelation().source().metricCode());
        assertEquals(BigDecimal.valueOf(-0.15), response.selectedRelation().target().scoreDelta());
        assertTrue(response.rules().stream()
                .anyMatch(rule -> "relation_baseline_drift__accuracy".equals(rule.code()) && rule.active()));
        assertFalse(response.recommendations().isEmpty());
    }

    @Test
    void shouldApplyRelationFiltersAndSelectRequestedRelation() {
        UUID versionId = UUID.randomUUID();
        AgentOpsMetricGroup quality = group("quality", "Quality");
        AgentOpsMetricDefinition citation = metric("citation_coverage", "Citation Coverage", quality.getId());
        AgentOpsMetricDefinition hallucination = metric("hallucination_risk", "Hallucination Risk", quality.getId());
        AgentOpsMetricDefinition accuracy = metric("accuracy", "Accuracy", quality.getId());
        AgentOpsMetricDefinition traceability = metric("traceability_completeness", "Traceability Completeness", quality.getId());
        AgentOpsMetricRelation negativeCritical = relation(citation.getId(), hallucination.getId(), "negative", "direct", true);
        AgentOpsMetricRelation positiveIndirect = relation(traceability.getId(), citation.getId(), "positive", "indirect", false);
        AgentOpsMetricRelation positiveCriticalDirect = relation(citation.getId(), accuracy.getId(), "positive", "direct", true);

        when(modelVersionResolver.resolvePublished(versionId, null))
                .thenReturn(Mono.just(AgentOpsEvaluationModelVersion.builder().id(versionId).build()));
        when(relationRepository.findActiveByFilters(eq("positive"), eq("direct"), eq(true)))
                .thenReturn(Flux.just(negativeCritical, positiveIndirect, positiveCriticalDirect));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc())
                .thenReturn(Flux.just(citation, hallucination, accuracy, traceability));
        when(groupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(quality));
        when(scorecardRepository.findLatestForAgentLevel(any(), any(), any(), any(), any(), any())).thenReturn(Mono.empty());

        var response = service.getMetricRelations(
                versionId,
                null,
                null,
                null,
                null,
                "positive",
                "direct",
                true,
                null,
                null,
                null,
                null,
                "citation_coverage",
                "accuracy"
        ).block();

        assertNotNull(response);
        assertEquals(1, response.edges().size());
        assertEquals("positive", response.edges().getFirst().relationType());
        assertEquals("direct", response.edges().getFirst().influenceType());
        assertTrue(response.edges().getFirst().critical());
        assertEquals("citation_coverage", response.selectedRelation().source().metricCode());
        assertEquals("accuracy", response.selectedRelation().target().metricCode());
        verify(relationRepository).findActiveByFilters("positive", "direct", true);
    }

    private AgentOpsMetricGroup group(String code, String name) {
        return AgentOpsMetricGroup.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(name)
                .displayNameEn(name)
                .displayNameRu(name)
                .color("#2563eb")
                .active(true)
                .build();
    }

    private AgentOpsMetricDefinition metric(String code, String name, UUID groupId) {
        return AgentOpsMetricDefinition.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(name)
                .groupId(groupId)
                .direction("higher_is_better")
                .defaultHardGate(false)
                .domains(jsonService.toJson(java.util.List.of("answer_quality")))
                .profiles(jsonService.toJson(java.util.List.of("prod-quality")))
                .tags(jsonService.toJson(java.util.List.of(code)))
                .active(true)
                .build();
    }

    private AgentOpsMetricRelation relation(UUID sourceId, UUID targetId, String type, boolean critical) {
        return relation(sourceId, targetId, type, "direct", critical);
    }

    private AgentOpsMetricRelation relation(UUID sourceId, UUID targetId, String type, String influenceType, boolean critical) {
        return AgentOpsMetricRelation.builder()
                .id(UUID.randomUUID())
                .sourceMetricId(sourceId)
                .targetMetricId(targetId)
                .relationType(type)
                .influenceType(influenceType)
                .strength(BigDecimal.valueOf(0.9))
                .confidence(BigDecimal.valueOf(0.8))
                .critical(critical)
                .conflictRisk("high")
                .sharedSignals(jsonService.toJson(java.util.List.of("Supported Claims")))
                .aggregationImpact("Reduces risk.")
                .explanation("Citation coverage reduces unsupported claims.")
                .whyItMatters(jsonService.toJson(java.util.List.of("Trust")))
                .recommendations(jsonService.toJson(java.util.List.of("Keep citation coverage high.")))
                .active(true)
                .build();
    }

    private ScorecardResponse scorecard(ScoringSimulationResponse.MetricScoreDto... scores) {
        return ScorecardResponse.builder()
                .id(UUID.randomUUID())
                .metricScores(List.of(scores))
                .hardGateResults(List.of())
                .groupScores(Map.of())
                .build();
    }

    private ScoringSimulationResponse.MetricScoreDto score(
            UUID metricId,
            String code,
            String name,
            BigDecimal rawValue,
            BigDecimal normalizedScore,
            String status
    ) {
        return ScoringSimulationResponse.MetricScoreDto.builder()
                .metricId(metricId)
                .metricCode(code)
                .metricName(name)
                .groupCode("quality")
                .groupName("Quality")
                .rawValue(rawValue)
                .normalizedScore(normalizedScore)
                .weightPercent(BigDecimal.TEN)
                .contribution(normalizedScore.multiply(BigDecimal.TEN))
                .status(status)
                .hardGate(false)
                .build();
    }
}
