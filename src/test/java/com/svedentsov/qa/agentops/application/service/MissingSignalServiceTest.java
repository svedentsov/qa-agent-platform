package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MissingSignalServiceTest {

    @Mock
    private AgentOpsRawSignalRepository rawSignalRepository;

    @Mock
    private AgentOpsRawSignalMetricLinkRepository signalMetricLinkRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    private MissingSignalService service;

    @BeforeEach
    void setUp() {
        service = new MissingSignalService(rawSignalRepository, signalMetricLinkRepository, metricDefinitionRepository);
    }

    @Test
    void shouldReportOnlyRequiredSignalsUsedByMissingActiveMetrics() {
        UUID confidenceSignalId = UUID.randomUUID();
        UUID costSignalId = UUID.randomUUID();
        UUID surveySignalId = UUID.randomUUID();
        UUID responsivenessMetricId = UUID.randomUUID();
        UUID costMetricId = UUID.randomUUID();

        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(
                signal(UUID.randomUUID(), "response_time", true, "runtime"),
                signal(confidenceSignalId, "confidence_score", true, "runtime"),
                signal(costSignalId, "cost_score", true, "runtime"),
                signal(surveySignalId, "user_satisfaction", true, "post-run survey")
        ));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(
                metric(responsivenessMetricId, "responsiveness"),
                metric(costMetricId, "cost_score")
        ));
        when(signalMetricLinkRepository.findBySignalIds(any(UUID[].class))).thenReturn(Flux.just(
                link(confidenceSignalId, responsivenessMetricId),
                link(costSignalId, costMetricId),
                link(surveySignalId, costMetricId)
        ));

        List<RunInspectorResponse.MissingSignalDto> missingSignals = service.detectMissingSignals(
                List.of(
                        RunInspectorResponse.SignalValueDto.builder()
                                .code("response_time")
                                .signalType("raw")
                                .numericValue(BigDecimal.valueOf(1450))
                                .usedMetricCodes(List.of("responsiveness"))
                                .build(),
                        RunInspectorResponse.SignalValueDto.builder()
                                .code("confidence_score")
                                .signalType("raw")
                                .value(null)
                                .numericValue(null)
                                .usedMetricCodes(List.of("responsiveness"))
                                .build()
                ),
                List.of(RunInspectorResponse.MetricImpactDto.builder()
                        .metricCode("responsiveness")
                        .signalCodes(List.of("response_time"))
                        .weightPercent(BigDecimal.valueOf(0.20))
                        .contribution(BigDecimal.valueOf(0.11))
                        .missingDataReason("required signal is missing")
                        .build())
        ).block();

        assertTrue(hasSignal(missingSignals, "confidence_score"));
        assertFalse(hasSignal(missingSignals, "user_satisfaction"));
        assertFalse(hasSignal(missingSignals, "response_time"));
        assertFalse(hasSignal(missingSignals, "cost_score"));
        assertEquals(BigDecimal.valueOf(-0.090000).setScale(6),
                findSignal(missingSignals, "confidence_score").scoreImpact());
    }

    @Test
    void shouldNotReportAlternativeSignalWhenLinkedMetricHasAValue() {
        UUID missingSignalId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();

        when(rawSignalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(
                signal(missingSignalId, "p95_latency_ms", true, "per_period")
        ));
        when(metricDefinitionRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(
                metric(metricId, "p95_latency_sec")
        ));
        when(signalMetricLinkRepository.findBySignalIds(any(UUID[].class))).thenReturn(Flux.just(
                link(missingSignalId, metricId)
        ));

        List<RunInspectorResponse.MissingSignalDto> missingSignals = service.detectMissingSignals(
                List.of(RunInspectorResponse.SignalValueDto.builder()
                        .code("latency_ms")
                        .signalType("raw")
                        .numericValue(BigDecimal.valueOf(79))
                        .build()),
                List.of(RunInspectorResponse.MetricImpactDto.builder()
                        .metricCode("p95_latency_sec")
                        .status("pass")
                        .rawValue(BigDecimal.valueOf(0.079))
                        .missingDataReason(null)
                        .build())
        ).block();

        assertTrue(missingSignals.isEmpty());
    }

    private AgentOpsRawSignal signal(UUID id, String code, boolean required, String frequency) {
        return AgentOpsRawSignal.builder()
                .id(id)
                .code(code)
                .displayName(code)
                .signalType("raw")
                .required(required)
                .frequency(frequency)
                .description(frequency)
                .build();
    }

    private AgentOpsMetricDefinition metric(UUID id, String code) {
        return AgentOpsMetricDefinition.builder()
                .id(id)
                .code(code)
                .name(code)
                .build();
    }

    private AgentOpsRawSignalMetricLink link(UUID signalId, UUID metricId) {
        return AgentOpsRawSignalMetricLink.builder()
                .id(UUID.randomUUID())
                .signalId(signalId)
                .metricId(metricId)
                .build();
    }

    private boolean hasSignal(List<RunInspectorResponse.MissingSignalDto> missingSignals, String code) {
        return missingSignals != null && missingSignals.stream().anyMatch(signal -> code.equals(signal.signalCode()));
    }

    private RunInspectorResponse.MissingSignalDto findSignal(
            List<RunInspectorResponse.MissingSignalDto> missingSignals,
            String code
    ) {
        return missingSignals.stream()
                .filter(signal -> code.equals(signal.signalCode()))
                .findFirst()
                .orElseThrow();
    }
}
