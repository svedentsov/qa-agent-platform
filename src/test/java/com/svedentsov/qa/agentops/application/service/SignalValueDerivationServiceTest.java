package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SignalValueDerivationServiceTest {

    @Mock
    private AgentOpsRawSignalRepository signalRepository;

    @Mock
    private AgentOpsRawSignalMetricLinkRepository linkRepository;

    @Mock
    private AgentOpsMetricDefinitionRepository metricRepository;

    private SignalValueDerivationService service;

    @BeforeEach
    void setUp() {
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new SignalValueDerivationService(
                signalRepository,
                linkRepository,
                metricRepository,
                new MetricFormulaEvaluator(),
                jsonService
        );
    }

    @Test
    void shouldDeriveSignalsAndMetricValuesFromRawInputs() {
        UUID traceabilitySignalId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        AgentOpsRawSignal promptTokens = raw("prompt_tokens", "tokens");
        AgentOpsRawSignal completionTokens = raw("completion_tokens", "tokens");
        AgentOpsRawSignal requirementLinks = raw("requirement_link_count", "count");
        AgentOpsRawSignal expectedLinks = raw("expected_link_count", "count");
        AgentOpsRawSignal totalTokens = derived(
                "total_tokens",
                "tokens",
                List.of("prompt_tokens", "completion_tokens"),
                "prompt_tokens + completion_tokens",
                "{\"operator\":\"sum\",\"inputs\":[\"prompt_tokens\",\"completion_tokens\"]}"
        );
        AgentOpsRawSignal traceabilityPct = derived(
                traceabilitySignalId,
                "traceability_pct",
                "percent",
                List.of("requirement_link_count", "expected_link_count"),
                "(requirement_link_count / expected_link_count) * 100",
                "{\"operator\":\"percentage\",\"numerator\":\"requirement_link_count\",\"denominator\":\"expected_link_count\"}"
        );
        AgentOpsMetricDefinition metric = AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("traceability_completeness")
                .name("Traceability Completeness")
                .formula("(requirement_link_count / expected_link_count) * 100")
                .formulaConfig(Json.of("{\"operator\":\"percentage\",\"numerator\":\"requirement_link_count\",\"denominator\":\"expected_link_count\"}"))
                .build();
        ScoringMetricRule rule = ScoringMetricRule.builder()
                .metricId(metricId)
                .metricCode("traceability_completeness")
                .metricName("Traceability Completeness")
                .build();

        when(signalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(
                promptTokens,
                completionTokens,
                requirementLinks,
                expectedLinks,
                totalTokens,
                traceabilityPct
        ));
        when(linkRepository.findAll()).thenReturn(Flux.just(AgentOpsRawSignalMetricLink.builder()
                .signalId(traceabilitySignalId)
                .metricId(metricId)
                .role("primary")
                .confidence(BigDecimal.ONE)
                .build()));
        when(metricRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(metric));

        SignalValueDerivationService.DerivationResult result = service.derive(
                Map.of(),
                Map.of(
                        "prompt_tokens", BigDecimal.valueOf(1250),
                        "completion_tokens", BigDecimal.valueOf(2340),
                        "requirement_link_count", BigDecimal.valueOf(2),
                        "expected_link_count", BigDecimal.valueOf(5)
                ),
                Map.of(),
                List.of(rule),
                Map.of()
        ).block();

        assertNotNull(result);
        assertEquals(BigDecimal.valueOf(3590), result.signalValues().get("total_tokens"));
        assertEquals(new BigDecimal("40.000000"), result.signalValues().get("traceability_pct"));
        assertEquals(new BigDecimal("40.000000"), result.metricValues().get("traceability_completeness"));
        assertEquals("calculated", result.metricMappings().getFirst().status());
    }

    private AgentOpsRawSignal raw(String code, String unit) {
        return AgentOpsRawSignal.builder()
                .id(UUID.randomUUID())
                .code(code)
                .displayName(code)
                .signalType("raw")
                .unit(unit)
                .sourceSignalCodes(Json.of("[]"))
                .formulaConfig(Json.of("{}"))
                .build();
    }

    private AgentOpsRawSignal derived(
            String code,
            String unit,
            List<String> sourceCodes,
            String formula,
            String formulaConfig
    ) {
        return derived(UUID.randomUUID(), code, unit, sourceCodes, formula, formulaConfig);
    }

    private AgentOpsRawSignal derived(
            UUID id,
            String code,
            String unit,
            List<String> sourceCodes,
            String formula,
            String formulaConfig
    ) {
        String sources = "[\"" + String.join("\",\"", sourceCodes) + "\"]";
        return AgentOpsRawSignal.builder()
                .id(id)
                .code(code)
                .displayName(code)
                .signalType("derived")
                .unit(unit)
                .sourceSignalCodes(Json.of(sources))
                .formula(formula)
                .formulaConfig(Json.of(formulaConfig))
                .build();
    }
}
