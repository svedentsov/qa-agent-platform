package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalMetricMappingResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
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

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RunSignalValueServiceTest {

    @Mock
    private AgentOpsRunSignalValueRepository runSignalValueRepository;

    @Mock
    private AgentOpsRawSignalRepository rawSignalRepository;

    private AgentOpsJsonService jsonService;
    private RunSignalValueService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new RunSignalValueService(runSignalValueRepository, rawSignalRepository, jsonService);
    }

    @Test
    void shouldReadPersistedSignalValues() {
        UUID runId = UUID.randomUUID();
        OffsetDateTime observedAt = OffsetDateTime.parse("2026-04-28T10:00:00Z");
        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(catalogSignal("response_time", "Response Time", "ms")));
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
    void shouldBuildFallbackSignalsFromRunAndMetricProvenance() {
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
        assertTrue(signals.stream().anyMatch(signal -> "response_time".equals(signal.code()) && BigDecimal.valueOf(1450).compareTo(signal.numericValue()) == 0));
        assertTrue(signals.stream().anyMatch(signal -> "responsiveness_score".equals(signal.code()) && "derived".equals(signal.signalType())));
        assertTrue(signals.stream().anyMatch(signal -> "confidence_score".equals(signal.code()) && BigDecimal.valueOf(0.82).compareTo(signal.numericValue()) == 0));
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
