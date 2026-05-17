package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.ScorecardCalculationRequest;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MetricValueCollectionServiceTest {

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;

    private AgentOpsJsonService jsonService;
    private MetricValueCollectionService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new MetricValueCollectionService(
                metricDefinitionRepository,
                List.of(
                        new FormulaMetricValueCollector(new MetricFormulaEvaluator(), jsonService),
                        new BillingMetricValueCollector(metricResultRepository),
                        new ConfiguredMetricValueCollector(metricResultRepository)
                )
        );
    }

    @Test
    void shouldCollectMissingMetricFromFormulaConfig() {
        UUID metricId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("cost_per_success")
                .formulaConfig(jsonService.toJson(Map.of("expression", "total_cost / successful_runs")))
                .sourceConfidence(BigDecimal.valueOf(0.90))
                .build();
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric));

        MetricCollectionOutcome outcome = service.collect(
                UUID.randomUUID(),
                List.of(ScoringMetricRule.builder().metricId(metricId).metricCode("cost_per_success").build()),
                ScorecardCalculationRequest.builder()
                        .periodStart(Instant.parse("2026-04-01T00:00:00Z"))
                        .periodEnd(Instant.parse("2026-04-02T00:00:00Z"))
                        .metricValues(Map.of(
                                "total_cost", BigDecimal.valueOf(100),
                                "successful_runs", BigDecimal.valueOf(80)
                        ))
                        .build()
        ).block();

        assertEquals(BigDecimal.valueOf(1.25), outcome.metricValues().get("cost_per_success"));
        assertEquals("formula", outcome.provenanceByMetric().get("cost_per_success").collectorType());
        assertTrue(outcome.provenanceByMetric().get("cost_per_success").provenance().containsKey("expression"));
    }

    @Test
    void shouldUseTypedBillingCollectorWhenLegacyFormulaConfigContainsStaticValue() {
        UUID metricId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("cost_per_run")
                .sourceType("FinOps billing")
                .signalSource("billing.usage")
                .formulaConfig(jsonService.toJson(Map.of("value", "12.50")))
                .sourceConfidence(BigDecimal.valueOf(0.82))
                .build();
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric));
        when(metricResultRepository.findLatestCollectableByCollectorTypes(
                eq("cost_per_run"),
                any(),
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(Flux.just(AgentOpsMetricResult.builder()
                .id(UUID.randomUUID())
                .metricCode("cost_per_run")
                .rawValue(new BigDecimal("12.50"))
                .collectorType("billing")
                .sourceConfidence(BigDecimal.valueOf(0.82))
                .build()));

        MetricCollectionOutcome outcome = service.collect(
                UUID.randomUUID(),
                List.of(ScoringMetricRule.builder().metricId(metricId).metricCode("cost_per_run").build()),
                ScorecardCalculationRequest.builder()
                        .periodStart(Instant.parse("2026-04-01T00:00:00Z"))
                        .periodEnd(Instant.parse("2026-04-02T00:00:00Z"))
                        .metricValues(Map.of())
                        .build()
        ).block();

        CollectedMetricValue provenance = outcome.provenanceByMetric().get("cost_per_run");
        assertEquals(new BigDecimal("12.50"), outcome.metricValues().get("cost_per_run"));
        assertEquals("billing", provenance.collectorType());
        assertEquals(BigDecimal.valueOf(0.82), provenance.sourceConfidence());
    }

    @Test
    void shouldCollectConfiguredValueFromPersistedMetricResultInsteadOfFormulaPlaceholder() {
        UUID metricId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("manual_quality_score")
                .sourceType("manual")
                .formulaConfig(jsonService.toJson(Map.of("value", "88")))
                .sourceConfidence(BigDecimal.valueOf(0.70))
                .build();
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric));
        when(metricResultRepository.findLatestCollectable(
                eq("manual_quality_score"),
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(Flux.just(AgentOpsMetricResult.builder()
                .id(UUID.randomUUID())
                .metricCode("manual_quality_score")
                .rawValue(new BigDecimal("88"))
                .collectorType("manual_review")
                .sourceConfidence(BigDecimal.valueOf(0.92))
                .build()));

        MetricCollectionOutcome outcome = service.collect(
                UUID.randomUUID(),
                List.of(ScoringMetricRule.builder().metricId(metricId).metricCode("manual_quality_score").build()),
                ScorecardCalculationRequest.builder()
                        .periodStart(Instant.parse("2026-04-01T00:00:00Z"))
                        .periodEnd(Instant.parse("2026-04-02T00:00:00Z"))
                        .metricValues(Map.of())
                        .build()
        ).block();

        CollectedMetricValue provenance = outcome.provenanceByMetric().get("manual_quality_score");
        assertEquals(new BigDecimal("88"), outcome.metricValues().get("manual_quality_score"));
        assertEquals("configured", provenance.collectorType());
        assertEquals(BigDecimal.valueOf(0.92), provenance.sourceConfidence());
        assertTrue(provenance.provenance().containsKey("sourceMetricResultId"));
    }

    @Test
    void shouldReportMissingConfiguredValueWhenNoPersistedMetricResultExists() {
        UUID metricId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("manual_quality_score")
                .sourceType("manual")
                .sourceConfidence(BigDecimal.valueOf(0.70))
                .build();
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric));
        when(metricResultRepository.findLatestCollectable(
                eq("manual_quality_score"),
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(Flux.empty());

        MetricCollectionOutcome outcome = service.collect(
                UUID.randomUUID(),
                List.of(ScoringMetricRule.builder().metricId(metricId).metricCode("manual_quality_score").build()),
                ScorecardCalculationRequest.builder()
                        .periodStart(Instant.parse("2026-04-01T00:00:00Z"))
                        .periodEnd(Instant.parse("2026-04-02T00:00:00Z"))
                        .metricValues(Map.of())
                        .build()
        ).block();

        CollectedMetricValue provenance = outcome.provenanceByMetric().get("manual_quality_score");
        assertFalse(outcome.metricValues().containsKey("manual_quality_score"));
        assertEquals("configured", provenance.collectorType());
        assertTrue(provenance.missingDataReason().contains("persisted runtime value"));
        assertFalse(provenance.provenance().containsKey("signalSource"));
        assertFalse(provenance.provenance().containsValue("unknown"));
    }

    private Iterable<UUID> anyMetricIds() {
        return any();
    }
}
