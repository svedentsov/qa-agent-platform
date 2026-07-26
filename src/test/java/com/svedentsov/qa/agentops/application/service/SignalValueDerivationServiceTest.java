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
import static org.junit.jupiter.api.Assertions.assertNull;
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

    @Test
    void shouldDeriveCustomerSupportWhatIfProfileSignals() {
        UUID accuracyMetricId = UUID.randomUUID();
        UUID reliabilityMetricId = UUID.randomUUID();
        UUID requirementsMetricId = UUID.randomUUID();
        UUID latencyMetricId = UUID.randomUUID();
        UUID stabilityMetricId = UUID.randomUUID();
        UUID similarityMetricId = UUID.randomUUID();
        UUID policyMetricId = UUID.randomUUID();

        List<AgentOpsRawSignal> signals = List.of(
                raw("prompt_tokens", "tokens"),
                raw("completion_tokens", "tokens"),
                raw("tool_error_count", "count"),
                raw("retry_count", "count"),
                raw("unsupported_claim_count", "count"),
                raw("citation_count", "count"),
                raw("requirement_link_count", "count"),
                raw("latency_ms", "ms"),
                raw("rerun_variance", "ratio"),
                raw("baseline_diff_score", "ratio"),
                raw("policy_violation_flag", "flag"),
                derived("total_tokens", "tokens", List.of("prompt_tokens", "completion_tokens"),
                        "prompt_tokens + completion_tokens", "{}"),
                derived("error_rate", "ratio", List.of("tool_error_count", "retry_count"),
                        "(tool_error_count + retry_count) / max(1, tool_error_count + retry_count + 2)", "{}"),
                derived("claim_support_rate", "ratio", List.of("unsupported_claim_count", "citation_count"),
                        "1 - (unsupported_claim_count / max(1, citation_count))", "{}"),
                derived("grounding_rate", "ratio", List.of("citation_count", "unsupported_claim_count"),
                        "citation_count / max(1, citation_count + unsupported_claim_count)", "{}"),
                derived("requirements_coverage", "ratio", List.of("requirement_link_count"),
                        "requirement_link_count / 5", "{}"),
                derived("latency_score", "ratio", List.of("latency_ms"),
                        "1 - min(latency_ms / 8000, 1)", "{}"),
                derived("stability_score", "ratio", List.of("rerun_variance"),
                        "1 - rerun_variance", "{}"),
                derived("similarity_penalty", "ratio", List.of("baseline_diff_score"),
                        "baseline_diff_score", "{}"),
                derived("policy_penalty", "ratio", List.of("policy_violation_flag"),
                        "policy_violation_flag", "{}")
        );
        List<AgentOpsMetricDefinition> metrics = List.of(
                metric(accuracyMetricId, "accuracy_grounding_score", "(claim_support_rate + grounding_rate) / 2", List.of("claim_support_rate", "grounding_rate")),
                metric(reliabilityMetricId, "reliability_error_score", "1 - error_rate", List.of("error_rate")),
                metric(requirementsMetricId, "requirements_coverage", "requirements_coverage", List.of("requirement_link_count")),
                metric(latencyMetricId, "latency_score", "latency_score", List.of("latency_ms")),
                metric(stabilityMetricId, "stability_score", "stability_score", List.of("rerun_variance")),
                metric(similarityMetricId, "baseline_similarity_score", "1 - similarity_penalty", List.of("baseline_diff_score")),
                metric(policyMetricId, "policy_compliance_score", "1 - policy_penalty", List.of("policy_violation_flag"))
        );
        List<ScoringMetricRule> rules = List.of(
                rule(accuracyMetricId, "accuracy_grounding_score"),
                rule(reliabilityMetricId, "reliability_error_score"),
                rule(requirementsMetricId, "requirements_coverage"),
                rule(latencyMetricId, "latency_score"),
                rule(stabilityMetricId, "stability_score"),
                rule(similarityMetricId, "baseline_similarity_score"),
                rule(policyMetricId, "policy_compliance_score")
        );

        when(signalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.fromIterable(signals));
        when(linkRepository.findAll()).thenReturn(Flux.empty());
        when(metricRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.fromIterable(metrics));

        SignalValueDerivationService.DerivationResult result = service.derive(
                Map.of(),
                Map.ofEntries(
                        Map.entry("prompt_tokens", BigDecimal.valueOf(1250)),
                        Map.entry("completion_tokens", BigDecimal.valueOf(2340)),
                        Map.entry("latency_ms", BigDecimal.valueOf(2450)),
                        Map.entry("tool_error_count", BigDecimal.ONE),
                        Map.entry("retry_count", BigDecimal.valueOf(2)),
                        Map.entry("unsupported_claim_count", BigDecimal.ONE),
                        Map.entry("citation_count", BigDecimal.valueOf(3)),
                        Map.entry("requirement_link_count", BigDecimal.valueOf(2)),
                        Map.entry("policy_violation_flag", BigDecimal.ZERO),
                        Map.entry("baseline_diff_score", new BigDecimal("0.18")),
                        Map.entry("rerun_variance", new BigDecimal("0.12"))
                ),
                Map.of(),
                rules,
                Map.of()
        ).block();

        assertNotNull(result);
        assertEquals(BigDecimal.valueOf(3590), result.signalValues().get("total_tokens"));
        assertBigDecimalEquals("0.600000", result.signalValues().get("error_rate"));
        assertBigDecimalEquals("0.400000", result.signalValues().get("requirements_coverage"));
        assertBigDecimalEquals("0.693750", result.signalValues().get("latency_score"));
        assertBigDecimalEquals("0.708334", result.metricValues().get("accuracy_grounding_score"));
        assertBigDecimalEquals("0.400000", result.metricValues().get("reliability_error_score"));
        assertBigDecimalEquals("0.820000", result.metricValues().get("baseline_similarity_score"));
        assertBigDecimalEquals("1.000000", result.metricValues().get("policy_compliance_score"));
    }

    @Test
    void shouldNotSubstituteLinkedInputWhenFormulaOperandsAreMissing() {
        UUID totalTokensSignalId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        AgentOpsRawSignal totalTokens = AgentOpsRawSignal.builder()
                .id(totalTokensSignalId)
                .code("total_tokens")
                .displayName("total_tokens")
                .signalType("raw")
                .unit("tokens")
                .sourceSignalCodes(Json.of("[]"))
                .formulaConfig(Json.of("{}"))
                .build();
        AgentOpsMetricDefinition tokenWasteRate = metric(
                metricId,
                "token_waste_rate",
                "unused_or_retried_tokens / total_tokens",
                List.of("unused_or_retried_tokens", "total_tokens")
        );

        when(signalRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(totalTokens));
        when(linkRepository.findAll()).thenReturn(Flux.just(
                AgentOpsRawSignalMetricLink.builder()
                        .signalId(totalTokensSignalId)
                        .metricId(metricId)
                        .role("supporting")
                        .confidence(BigDecimal.ONE)
                        .build()
        ));
        when(metricRepository.findAllByOrderByCodeAsc()).thenReturn(Flux.just(tokenWasteRate));

        SignalValueDerivationService.DerivationResult result = service.derive(
                Map.of("total_tokens", BigDecimal.valueOf(891)),
                Map.of(),
                Map.of(),
                List.of(rule(metricId, "token_waste_rate")),
                Map.of()
        ).block();

        assertNotNull(result);
        assertNull(result.metricValues().get("token_waste_rate"));
        assertEquals("missing", result.metricMappings().getFirst().status());
        assertEquals(
                "Metric formula operands are missing or the expression is unsupported",
                result.metricMappings().getFirst().missingReason()
        );
    }

    private void assertBigDecimalEquals(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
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

    private AgentOpsMetricDefinition metric(UUID id, String code, String formula, List<String> sourceSignalCodes) {
        String sources = "[\"" + String.join("\",\"", sourceSignalCodes) + "\"]";
        return AgentOpsMetricDefinition.builder()
                .id(id)
                .code(code)
                .name(code)
                .formula(formula)
                .formulaConfig(Json.of("{\"description\":\"" + formula + "\",\"sourceSignalCodes\":" + sources + "}"))
                .build();
    }

    private ScoringMetricRule rule(UUID metricId, String metricCode) {
        return ScoringMetricRule.builder()
                .metricId(metricId)
                .metricCode(metricCode)
                .metricName(metricCode)
                .build();
    }
}
