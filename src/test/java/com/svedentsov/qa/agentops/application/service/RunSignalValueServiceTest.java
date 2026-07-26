package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalMetricMappingResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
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
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RunSignalValueServiceTest {

    @Mock
    private AgentOpsRunSignalValueRepository runSignalValueRepository;

    @Mock
    private AgentOpsRawSignalRepository rawSignalRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    @Mock
    private SourceDataCollectionService sourceDataCollectionService;

    private AgentOpsJsonService jsonService;
    private RunSignalValueService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new RunSignalValueService(
                runSignalValueRepository,
                rawSignalRepository,
                metricDefinitionRepository,
                jsonService,
                sourceDataCollectionService
        );
        lenient().when(sourceDataCollectionService.collectNumericSignalValues(any()))
                .thenReturn(Mono.just(Map.of()));
    }

    @Test
    void shouldReadPersistedSignalValues() {
        UUID runId = UUID.randomUUID();
        OffsetDateTime observedAt = OffsetDateTime.parse("2026-04-28T10:00:00Z");
        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(catalogSignal("response_time", "Response Time", "ms")));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(runSignalValueRepository.findByRunIdOrderByObservedAtAsc(runId)).thenReturn(Flux.just(AgentOpsRunSignalValue.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .signalCode("response_time")
                .signalType("raw")
                .value(jsonService.toJson(Map.of("value", 1450)))
                .numericValue(BigDecimal.valueOf(1450))
                .unit("ms")
                .source("agent.observer")
                .qualityStatus("high")
                .usedMetricCodes(jsonService.toJson(List.of("responsiveness")))
                .provenance(jsonService.toJson(Map.of("collector", "observer")))
                .observedAt(observedAt)
                .build()));

        List<RunInspectorResponse.SignalValueDto> signals = service.getSignalValues(
                runId,
                null,
                Optional.empty(),
                List.of(),
                List.of(),
                emptyMappings()
        ).block();

        assertNotNull(signals);
        assertEquals(1, signals.size());
        assertEquals("response_time", signals.get(0).code());
        assertEquals("Response Time", signals.get(0).displayName());
        assertEquals(BigDecimal.valueOf(1450), signals.get(0).numericValue());
        assertEquals(List.of("responsiveness"), signals.get(0).usedMetricCodes());
    }

    @Test
    void shouldDeriveSignalsFromRunDataWhenPersistedValuesAreAbsent() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-04-28T10:00:00Z");
        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .durationMs(1450L)
                .inputTokens(1243)
                .outputTokens(586)
                .totalTokens(1829)
                .costUsd(0.0187)
                .startedAt(startedAt)
                .inputPayload(jsonService.toJson(Map.of()))
                .outputResult(jsonService.toJson(Map.of("confidence_score", 0.82)))
                .build();
        AgentOpsMetricResult metricResult = AgentOpsMetricResult.builder()
                .id(UUID.randomUUID())
                .scorecardId(scorecardId)
                .metricCode("responsiveness")
                .metricName("Responsiveness")
                .rawValue(BigDecimal.valueOf(0.71))
                .status("pass")
                .collectorType("scoring")
                .provenance(jsonService.toJson(Map.of(
                        "rawSignalCode", "response_time",
                        "rawValue", 1450,
                        "derivedSignalCode", "responsiveness_score",
                        "transformationRule", "1 - min(response_time / 5000, 1)"
                )))
                .build();

        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(runSignalValueRepository.findByRunIdOrderByObservedAtAsc(runId)).thenReturn(Flux.empty());

        List<RunInspectorResponse.SignalValueDto> signals = service.getSignalValues(
                runId,
                scorecardId,
                Optional.of(run),
                List.of(metricResult),
                List.<AgentOpsRunLineageEvent>of(),
                emptyMappings()
        ).block();

        assertNotNull(signals);
        assertTrue(signals.stream().anyMatch(signal -> "response_time".equals(signal.code())));
        assertTrue(signals.stream().anyMatch(signal -> "responsiveness_score".equals(signal.code())));
        assertTrue(signals.stream().anyMatch(signal -> "confidence_score".equals(signal.code())));
        assertTrue(signals.stream().anyMatch(signal -> "cost_usd".equals(signal.code())));
    }

    @Test
    void shouldExposeNumericSignalsCollectedFromCatalogBindings() {
        UUID runId = UUID.randomUUID();
        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .status("SUCCESS")
                .inputPayload(jsonService.toJson(Map.of()))
                .outputResult(jsonService.toJson(Map.of(
                        "checkedPairs", 1,
                        "contradictionPairs", 1
                )))
                .build();
        AgentOpsRawSignal checkedPairs = AgentOpsRawSignal.builder()
                .id(UUID.randomUUID())
                .code("checked_pairs")
                .displayName("Checked pairs")
                .signalType("raw")
                .unit("pairs")
                .qualityStatus("critical")
                .derivedSignalCodes(jsonService.toJson(List.of("cross_source_consistency")))
                .build();
        AgentOpsRawSignal contradictionPairs = AgentOpsRawSignal.builder()
                .id(UUID.randomUUID())
                .code("contradiction_pairs")
                .displayName("Contradiction pairs")
                .signalType("raw")
                .unit("pairs")
                .derivedSignalCodes(jsonService.toJson(List.of("cross_source_consistency")))
                .build();

        when(rawSignalRepository.findAllByOrderByCodeAsc())
                .thenReturn(Flux.just(checkedPairs, contradictionPairs));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(runSignalValueRepository.findByRunIdOrderByObservedAtAsc(runId)).thenReturn(Flux.empty());
        when(sourceDataCollectionService.collectNumericSignalValues(run)).thenReturn(Mono.just(Map.of(
                "checked_pairs", BigDecimal.ONE,
                "contradiction_pairs", BigDecimal.ONE
        )));

        List<RunInspectorResponse.SignalValueDto> signals = service.getSignalValues(
                runId,
                null,
                Optional.of(run),
                List.of(),
                List.of(),
                emptyMappings()
        ).block();

        assertNotNull(signals);
        RunInspectorResponse.SignalValueDto checked = signals.stream()
                .filter(signal -> "checked_pairs".equals(signal.code()))
                .findFirst()
                .orElseThrow();
        assertEquals(BigDecimal.ONE, checked.numericValue());
        assertEquals("high", checked.qualityStatus());
        assertEquals("critical", checked.provenance().get("catalogQualityStatus"));
        assertEquals(List.of("cross_source_consistency"), checked.usedMetricCodes());
        assertTrue(signals.stream().anyMatch(signal ->
                "contradiction_pairs".equals(signal.code())
                        && BigDecimal.ONE.equals(signal.numericValue())));
    }

    @Test
    void shouldUseCatalogSignalTypeAndAvoidRawDerivedTokenDuplicates() {
        UUID runId = UUID.randomUUID();
        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .status("SUCCESS")
                .inputTokens(575)
                .outputTokens(152)
                .totalTokens(727)
                .inputPayload(jsonService.toJson(Map.of()))
                .outputResult(jsonService.toJson(Map.of()))
                .build();
        AgentOpsRawSignal totalTokens = AgentOpsRawSignal.builder()
                .id(UUID.randomUUID())
                .code("total_tokens")
                .displayName("Total tokens")
                .signalType("derived")
                .unit("tokens")
                .formula("prompt_tokens + completion_tokens")
                .build();
        AgentOpsRawSignal tokenUsage = AgentOpsRawSignal.builder()
                .id(UUID.randomUUID())
                .code("token_usage")
                .displayName("Token usage")
                .signalType("derived")
                .unit("json")
                .build();

        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(totalTokens, tokenUsage));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(runSignalValueRepository.findByRunIdOrderByObservedAtAsc(runId)).thenReturn(Flux.empty());
        when(sourceDataCollectionService.collectNumericSignalValues(run))
                .thenReturn(Mono.just(Map.of("total_tokens", BigDecimal.valueOf(727))));

        List<RunInspectorResponse.SignalValueDto> signals = service.getSignalValues(
                runId,
                null,
                Optional.of(run),
                List.of(),
                List.of(),
                emptyMappings()
        ).block();

        assertNotNull(signals);
        assertEquals(1, signals.stream().filter(signal -> "total_tokens".equals(signal.code())).count());
        assertEquals("derived", signals.stream()
                .filter(signal -> "total_tokens".equals(signal.code()))
                .findFirst()
                .orElseThrow()
                .signalType());
        assertEquals("derived", signals.stream()
                .filter(signal -> "token_usage".equals(signal.code()))
                .findFirst()
                .orElseThrow()
                .signalType());
    }

    @Test
    void shouldNotOverwriteAnOperandSignalWithTheDerivedMetricValue() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .status("SUCCESS")
                .inputPayload(jsonService.toJson(Map.of()))
                .outputResult(jsonService.toJson(Map.of()))
                .build();
        AgentOpsRawSignal errorRate = AgentOpsRawSignal.builder()
                .id(UUID.randomUUID())
                .code("error_rate")
                .displayName("Error rate")
                .signalType("derived")
                .unit("ratio")
                .build();
        AgentOpsMetricResult reliability = AgentOpsMetricResult.builder()
                .id(UUID.randomUUID())
                .scorecardId(scorecardId)
                .metricCode("reliability_error_score")
                .metricName("Reliability error score")
                .rawValue(BigDecimal.ONE)
                .status("pass")
                .collectorType("run_signal_derivation")
                .provenance(jsonService.toJson(Map.of(
                        "signalCode", "error_rate",
                        "formula", "1 - error_rate"
                )))
                .build();

        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(errorRate));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(runSignalValueRepository.findByRunIdOrderByObservedAtAsc(runId)).thenReturn(Flux.empty());
        when(sourceDataCollectionService.collectNumericSignalValues(run))
                .thenReturn(Mono.just(Map.of("error_rate", BigDecimal.ZERO)));
        AgentOpsRunLineageEvent misleadingLineage = AgentOpsRunLineageEvent.builder()
                .runId(runId)
                .scorecardId(scorecardId)
                .eventType("run_signal_derivation")
                .eventStatus("pass")
                .rawSignalCode("error_rate")
                .rawValue(jsonService.toJson(Map.of("value", 1)))
                .derivedSignalCode("reliability_error_score")
                .derivedValue(BigDecimal.ONE)
                .metricCode("reliability_error_score")
                .payload(jsonService.toJson(Map.of("provenance", Map.of(
                        "signalCode", "error_rate",
                        "formula", "1 - error_rate"
                ))))
                .build();

        List<RunInspectorResponse.SignalValueDto> signals = service.getSignalValues(
                runId,
                scorecardId,
                Optional.of(run),
                List.of(reliability),
                List.of(misleadingLineage),
                emptyMappings()
        ).block();

        assertNotNull(signals);
        assertEquals(1, signals.stream().filter(signal -> "error_rate".equals(signal.code())).count());
        RunInspectorResponse.SignalValueDto rawErrorRate = signals.stream()
                .filter(signal -> "error_rate".equals(signal.code()))
                .findFirst()
                .orElseThrow();
        assertEquals(BigDecimal.ZERO, rawErrorRate.numericValue());
        assertTrue(signals.stream().anyMatch(signal ->
                "reliability_error_score".equals(signal.code())
                        && BigDecimal.ONE.equals(signal.numericValue())));
    }

    @Test
    void shouldNotMaterializeMappingDefinitionsAsObservedSignals() {
        UUID runId = UUID.randomUUID();
        AgentRunReadModel run = AgentRunReadModel.builder()
                .id(runId)
                .status("SUCCESS")
                .durationMs(10L)
                .startedAt(OffsetDateTime.parse("2026-04-28T10:00:00Z"))
                .inputPayload(jsonService.toJson(Map.of("request", "check documents")))
                .outputResult(jsonService.toJson(Map.of()))
                .build();
        SignalMetricMappingResponse mappings = SignalMetricMappingResponse.builder()
                .items(List.of(SignalMetricMappingResponse.SignalMetricMappingRowDto.builder()
                        .rawSignals(List.of(
                                SignalMetricMappingResponse.SignalNodeDto.builder()
                                        .code("latency_ms")
                                        .displayName("Latency")
                                        .unit("ms")
                                        .status("active")
                                        .build(),
                                SignalMetricMappingResponse.SignalNodeDto.builder()
                                        .code("completion_tokens")
                                        .displayName("Completion tokens")
                                        .unit("tokens")
                                        .status("active")
                                        .build()
                        ))
                        .derivedSignal(SignalMetricMappingResponse.SignalNodeDto.builder()
                                .code("cost_per_run_usd")
                                .displayName("Cost per run")
                                .unit("USD")
                                .build())
                        .formula("total_tokens * model_pricing")
                        .finalMetric(SignalMetricMappingResponse.MetricNodeDto.builder()
                                .code("cost_per_run_usd")
                                .name("Cost per run")
                                .build())
                        .build()))
                .build();

        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(runSignalValueRepository.findByRunIdOrderByObservedAtAsc(runId)).thenReturn(Flux.empty());

        List<RunInspectorResponse.SignalValueDto> signals = service.getSignalValues(
                runId,
                null,
                Optional.of(run),
                List.of(),
                List.of(),
                mappings
        ).block();

        assertNotNull(signals);
        assertTrue(signals.stream().anyMatch(signal -> "latency_ms".equals(signal.code())));
        assertFalse(signals.stream().anyMatch(signal -> "completion_tokens".equals(signal.code())));
        assertFalse(signals.stream().anyMatch(signal -> "cost_per_run_usd".equals(signal.code())));
        assertTrue(signals.stream().allMatch(signal -> signal.value() != null || signal.numericValue() != null));
    }

    @Test
    void shouldUseMetricCatalogUnitForDerivedMetricSignal() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        AgentOpsMetricResult metricResult = AgentOpsMetricResult.builder()
                .id(UUID.randomUUID())
                .scorecardId(scorecardId)
                .metricCode("p95_latency_sec")
                .metricName("P95 latency")
                .rawValue(BigDecimal.valueOf(0.079))
                .status("pass")
                .collectorType("run_signal_derivation")
                .provenance(jsonService.toJson(Map.of("formula", "percentile(latency_sec, 95)")))
                .build();

        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.empty());
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(
                AgentOpsMetricDefinition.builder()
                        .id(UUID.randomUUID())
                        .code("p95_latency_sec")
                        .unit("sec")
                        .build()
        ));
        when(runSignalValueRepository.findByRunIdOrderByObservedAtAsc(runId)).thenReturn(Flux.empty());

        List<RunInspectorResponse.SignalValueDto> signals = service.getSignalValues(
                runId,
                scorecardId,
                Optional.empty(),
                List.of(metricResult),
                List.of(),
                emptyMappings()
        ).block();

        assertNotNull(signals);
        RunInspectorResponse.SignalValueDto latency = signals.stream()
                .filter(signal -> "p95_latency_sec".equals(signal.code()))
                .findFirst()
                .orElseThrow();
        assertEquals("sec", latency.unit());
        assertEquals(BigDecimal.valueOf(0.079), latency.numericValue());
    }

    private AgentOpsRawSignal catalogSignal(String code, String displayName, String unit) {
        return AgentOpsRawSignal.builder()
                .id(UUID.randomUUID())
                .code(code)
                .displayName(displayName)
                .signalType("raw")
                .unit(unit)
                .qualityStatus("high")
                .build();
    }

    private SignalMetricMappingResponse emptyMappings() {
        return SignalMetricMappingResponse.builder()
                .items(List.of())
                .build();
    }
}
