package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.ScorecardCalculationRequest;
import com.svedentsov.qa.agentops.api.dto.response.WhatIfSimulationResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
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
    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;
    @Mock
    private AgentOpsRunSignalValueRepository runSignalValueRepository;
    @Mock
    private SourceDataCollectionService sourceDataCollectionService;
    @Mock
    private SignalValueDerivationService signalValueDerivationService;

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
                ),
                runReadModelRepository,
                runSignalValueRepository,
                sourceDataCollectionService,
                signalValueDerivationService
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
    void shouldHonorConfiguredFormulaOperatorWhenCollectingMetric() {
        UUID metricId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("unsupported_claim_rate_percent")
                .formula("unsupported_claim_count / answer_claim_count")
                .formulaConfig(jsonService.toJson(Map.of(
                        "expression", "unsupported_claim_count / answer_claim_count",
                        "operator", "percentage",
                        "numerator", "unsupported_claim_count",
                        "denominator", "answer_claim_count"
                )))
                .sourceConfidence(BigDecimal.valueOf(0.95))
                .build();
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric));

        MetricCollectionOutcome outcome = service.collect(
                UUID.randomUUID(),
                List.of(ScoringMetricRule.builder()
                        .metricId(metricId)
                        .metricCode("unsupported_claim_rate_percent")
                        .build()),
                ScorecardCalculationRequest.builder()
                        .metricValues(Map.of(
                                "unsupported_claim_count", BigDecimal.ONE,
                                "answer_claim_count", BigDecimal.valueOf(4)
                        ))
                        .build()
        ).block();

        assertEquals(new BigDecimal("25.000000"), outcome.metricValues().get("unsupported_claim_rate_percent"));
        assertEquals("percentage", outcome.provenanceByMetric()
                .get("unsupported_claim_rate_percent")
                .provenance()
                .get("operator"));
    }

    @Test
    void shouldKeepMissingFormulaInputsAsNoDataInsteadOfZero() {
        UUID metricId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("unsupported_claim_rate")
                .formula("unsupported_claim_count / answer_claim_count")
                .formulaConfig(jsonService.toJson(Map.of(
                        "expression", "unsupported_claim_count / answer_claim_count",
                        "operator", "ratio",
                        "numerator", "unsupported_claim_count",
                        "denominator", "answer_claim_count"
                )))
                .build();
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric));

        MetricCollectionOutcome outcome = service.collect(
                UUID.randomUUID(),
                List.of(ScoringMetricRule.builder()
                        .metricId(metricId)
                        .metricCode("unsupported_claim_rate")
                        .build()),
                ScorecardCalculationRequest.builder()
                        .metricValues(Map.of("unsupported_claim_count", BigDecimal.ONE))
                        .build()
        ).block();

        assertFalse(outcome.metricValues().containsKey("unsupported_claim_rate"));
        assertEquals("formula", outcome.provenanceByMetric()
                .get("unsupported_claim_rate")
                .collectorType());
        assertTrue(outcome.provenanceByMetric()
                .get("unsupported_claim_rate")
                .missingDataReason()
                .contains("denominator"));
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

    @Test
    void shouldDeriveMetricFromTheExactRuntimeRunWithRunProvenance() {
        UUID runId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        AgentOpsMetricDefinition metric = AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("p95_latency_sec")
                .formula("percentile(latency_sec, 95)")
                .build();
        ScoringMetricRule rule = ScoringMetricRule.builder()
                .metricId(metricId)
                .metricCode("p95_latency_sec")
                .build();
        WhatIfSimulationResponse.MetricMappingDto mapping = WhatIfSimulationResponse.MetricMappingDto.builder()
                .metricCode("p95_latency_sec")
                .signalCode("latency_sec")
                .metricValue(new BigDecimal("0.08"))
                .formula("percentile(latency_sec, 95)")
                .sourceSignalCodes(List.of("latency_ms"))
                .status("calculated")
                .provenance(Map.of("source", "metric formula"))
                .build();

        when(runSignalValueRepository.findByRunIdOrderByObservedAtAsc(runId)).thenReturn(Flux.empty());
        when(runReadModelRepository.findRunById(runId, null)).thenReturn(Mono.just(
                AgentRunReadModel.builder()
                        .id(runId)
                        .agentName("metrics-fetcher")
                        .durationMs(80L)
                        .inputTokens(596)
                        .outputTokens(247)
                        .totalTokens(843)
                        .build()
        ));
        when(sourceDataCollectionService.collectNumericSignalValues(any()))
                .thenReturn(Mono.just(Map.of("latency_ms", BigDecimal.valueOf(80))));
        when(signalValueDerivationService.derive(any(), any(), any(), eq(List.of(rule)), any()))
                .thenAnswer(invocation -> {
                    Map<String, BigDecimal> exactRunSignals = invocation.getArgument(0);
                    assertEquals(BigDecimal.ONE, exactRunSignals.get("runs"));
                    assertEquals(BigDecimal.ONE, exactRunSignals.get("run_count"));
                    assertEquals(BigDecimal.ONE, exactRunSignals.get("total_runs"));
                    assertEquals(new BigDecimal("596"), exactRunSignals.get("input_tokens"));
                    assertEquals(new BigDecimal("596"), exactRunSignals.get("prompt_tokens"));
                    assertEquals(new BigDecimal("247"), exactRunSignals.get("output_tokens"));
                    assertEquals(new BigDecimal("247"), exactRunSignals.get("completion_tokens"));
                    assertEquals(new BigDecimal("843"), exactRunSignals.get("total_tokens"));
                    assertEquals(new BigDecimal("0.080"), exactRunSignals.get("latency_sec"));
                    return Mono.just(new SignalValueDerivationService.DerivationResult(
                        Map.of("latency_ms", BigDecimal.valueOf(80), "latency_sec", new BigDecimal("0.08")),
                        Map.of("p95_latency_sec", new BigDecimal("0.08")),
                        List.of(),
                        List.of(),
                        List.of(mapping)
                    ));
                });
        when(metricDefinitionRepository.findAllById(anyMetricIds())).thenReturn(Flux.just(metric));

        MetricCollectionOutcome outcome = service.collect(
                modelVersionId,
                List.of(rule),
                ScorecardCalculationRequest.builder()
                        .agentName("metrics-fetcher")
                        .runId(runId)
                        .metricValues(Map.of())
                        .collectMissingValues(true)
                        .build()
        ).block();

        assertEquals(new BigDecimal("0.08"), outcome.metricValues().get("p95_latency_sec"));
        CollectedMetricValue collected = outcome.provenanceByMetric().get("p95_latency_sec");
        assertEquals("run_signal_derivation", collected.collectorType());
        assertEquals(runId.toString(), collected.provenance().get("runId"));
        assertEquals("agent_execution_history", collected.provenance().get("source"));
    }

    private Iterable<UUID> anyMetricIds() {
        return any();
    }
}
