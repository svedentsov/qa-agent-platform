package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignalQualityRuleEngineTest {

    private AgentOpsJsonService jsonService;
    private SignalQualityRuleEngine engine;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        engine = new SignalQualityRuleEngine(jsonService);
    }

    @Test
    void shouldReportMissingRequiredSignal() {
        AgentOpsSignalQualityRule rule = rule("latency_ms_present", "latency_ms", "must_be_present", Map.of());

        List<SignalQualityRuleEngine.ViolationDraft> violations = engine.evaluate(List.of(rule), List.of(), Map.of());

        assertEquals(1, violations.size());
        assertEquals("latency_ms", violations.getFirst().rule().getSignalCode());
    }

    @Test
    void shouldValidateGteCondition() {
        AgentOpsSignalQualityRule rule = rule("prompt_tokens_non_negative", "prompt_tokens", "gte", Map.of("threshold", 0));
        RunInspectorResponse.SignalValueDto signal = signal("prompt_tokens", BigDecimal.valueOf(-1));

        List<SignalQualityRuleEngine.ViolationDraft> violations = engine.evaluate(List.of(rule), List.of(signal), Map.of());

        assertEquals(1, violations.size());
        assertEquals(BigDecimal.valueOf(-1), violations.getFirst().actualValue());
    }

    @Test
    void shouldValidateLteSignalCondition() {
        AgentOpsSignalQualityRule rule = rule(
                "citation_count_lte_answer_claim_count",
                "citation_count",
                "lte_signal",
                Map.of("otherSignal", "answer_claim_count")
        );

        List<SignalQualityRuleEngine.ViolationDraft> violations = engine.evaluate(
                List.of(rule),
                List.of(signal("citation_count", BigDecimal.valueOf(7)), signal("answer_claim_count", BigDecimal.valueOf(6))),
                Map.of()
        );

        assertEquals(1, violations.size());
        assertTrue(violations.getFirst().expectedValue().toString().contains("answer_claim_count"));
    }

    @Test
    void shouldNotReportComparisonViolationsWhenRequiredOperandsAreMissing() {
        AgentOpsSignalQualityRule gteRule = rule(
                "prompt_tokens_non_negative",
                "prompt_tokens",
                "gte",
                Map.of("threshold", 0)
        );
        AgentOpsSignalQualityRule lteRule = rule(
                "citation_count_lte_answer_claim_count",
                "citation_count",
                "lte_signal",
                Map.of("otherSignal", "answer_claim_count")
        );

        List<SignalQualityRuleEngine.ViolationDraft> violations = engine.evaluate(
                List.of(gteRule, lteRule),
                List.of(signal("citation_count", BigDecimal.valueOf(7))),
                Map.of()
        );

        assertTrue(violations.isEmpty());
    }

    @Test
    void shouldValidateModelPricingRange() {
        AgentOpsSignalQualityRule rule = rule(
                "cost_per_run_matches_model_pricing",
                "cost_per_run",
                "matches_model_pricing",
                Map.of("min", 0.01, "max", 0.02)
        );

        List<SignalQualityRuleEngine.ViolationDraft> violations = engine.evaluate(
                List.of(rule),
                List.of(signal("cost_per_run", BigDecimal.valueOf(0.0234))),
                Map.of()
        );

        assertEquals(1, violations.size());
        assertEquals(BigDecimal.valueOf(0.0234), violations.getFirst().actualValue());
    }

    @Test
    void shouldNotReportPricingMismatchWhenPricingIsUnavailable() {
        AgentOpsSignalQualityRule rule = rule(
                "cost_per_run_matches_model_pricing",
                "cost_per_run",
                "matches_model_pricing",
                Map.of()
        );

        List<SignalQualityRuleEngine.ViolationDraft> violations = engine.evaluate(
                List.of(rule),
                List.of(
                        signal("cost_per_run", BigDecimal.valueOf(0.0234)),
                        signal("prompt_tokens", BigDecimal.valueOf(589)),
                        signal("completion_tokens", BigDecimal.valueOf(330))
                ),
                Map.of()
        );

        assertTrue(violations.isEmpty());
    }

    @Test
    void shouldValidateConditionalPresentCondition() {
        AgentOpsSignalQualityRule rule = rule(
                "reviewer_decision_present_for_critical",
                "reviewer_decision",
                "conditional_present",
                Map.of("when", Map.of("contextKey", "scenario_critical", "equals", true))
        );

        List<SignalQualityRuleEngine.ViolationDraft> violations = engine.evaluate(
                List.of(rule),
                List.of(),
                Map.of("scenarioCritical", true)
        );

        assertEquals(1, violations.size());
        assertEquals("reviewer_decision", violations.getFirst().rule().getSignalCode());
    }

    @Test
    void shouldValidateEqualsCondition() {
        AgentOpsSignalQualityRule rule = rule(
                "structured_output_required",
                "structured_output",
                "equals",
                Map.of("expected", true)
        );

        List<SignalQualityRuleEngine.ViolationDraft> violations = engine.evaluate(
                List.of(rule),
                List.of(signal("structured_output", false)),
                Map.of()
        );

        assertEquals(1, violations.size());
        assertEquals(false, violations.getFirst().actualValue());
        assertEquals(true, violations.getFirst().expectedValue());

        List<SignalQualityRuleEngine.ViolationDraft> passed = engine.evaluate(
                List.of(rule),
                List.of(signal("structured_output", true)),
                Map.of()
        );

        assertTrue(passed.isEmpty());
    }

    private AgentOpsSignalQualityRule rule(
            String code,
            String signalCode,
            String conditionType,
            Map<String, Object> conditionConfig
    ) {
        return AgentOpsSignalQualityRule.builder()
                .id(UUID.randomUUID())
                .code(code)
                .name(code)
                .signalCode(signalCode)
                .conditionType(conditionType)
                .conditionConfig(jsonService.toJson(conditionConfig))
                .severity("critical")
                .action("block_metric_calculation")
                .metricCodes(jsonService.toJson(List.of("quality")))
                .enabled(true)
                .build();
    }

    private RunInspectorResponse.SignalValueDto signal(String code, BigDecimal value) {
        return RunInspectorResponse.SignalValueDto.builder()
                .code(code)
                .signalType("raw")
                .value(value)
                .numericValue(value)
                .usedMetricCodes(List.of())
                .build();
    }

    private RunInspectorResponse.SignalValueDto signal(String code, Object value) {
        return RunInspectorResponse.SignalValueDto.builder()
                .code(code)
                .signalType("raw")
                .value(value)
                .usedMetricCodes(List.of())
                .build();
    }
}
