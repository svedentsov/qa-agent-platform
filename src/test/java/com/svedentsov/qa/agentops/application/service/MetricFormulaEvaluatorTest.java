package com.svedentsov.qa.agentops.application.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetricFormulaEvaluatorTest {

    private final MetricFormulaEvaluator evaluator = new MetricFormulaEvaluator();

    @Test
    void shouldCalculateRatioAndPercentageOperators() {
        Map<String, BigDecimal> variables = Map.of(
                "unsupported_claim_count", BigDecimal.valueOf(7),
                "answer_claim_count", BigDecimal.valueOf(23)
        );

        MetricFormulaEvaluator.FormulaEvaluationResult ratio = evaluator.evaluateConfigured(
                "unsupported_claim_count / answer_claim_count",
                Map.of(
                        "operator", "ratio",
                        "numerator", "unsupported_claim_count",
                        "denominator", "answer_claim_count"
                ),
                variables
        );
        MetricFormulaEvaluator.FormulaEvaluationResult percentage = evaluator.evaluateConfigured(
                "unsupported_claim_count / answer_claim_count * 100",
                Map.of(
                        "operator", "percentage",
                        "numerator", "unsupported_claim_count",
                        "denominator", "answer_claim_count"
                ),
                variables
        );

        assertTrue(ratio.hasValue());
        assertEquals(new BigDecimal("0.304348"), ratio.value());
        assertTrue(percentage.hasValue());
        assertEquals(new BigDecimal("30.434800"), percentage.value());
    }

    @Test
    void shouldExplainZeroDenominatorInsteadOfThrowing() {
        MetricFormulaEvaluator.FormulaEvaluationResult result = evaluator.evaluateConfigured(
                "citation_count / answer_claim_count",
                Map.of(
                        "operator", "divide",
                        "numerator", "citation_count",
                        "denominator", "answer_claim_count"
                ),
                Map.of(
                        "citation_count", BigDecimal.TEN,
                        "answer_claim_count", BigDecimal.ZERO
                )
        );

        assertFalse(result.hasValue());
        assertEquals("Formula denominator is zero", result.missingReason());
    }

    @Test
    void shouldCalculateCostAndSumOperators() {
        MetricFormulaEvaluator.FormulaEvaluationResult cost = evaluator.evaluateConfigured(
                "(prompt_tokens + completion_tokens) * model_pricing",
                Map.of(
                        "operator", "cost",
                        "promptTokens", "prompt_tokens",
                        "completionTokens", "completion_tokens",
                        "pricing", "model_pricing"
                ),
                Map.of(
                        "prompt_tokens", BigDecimal.valueOf(1_000),
                        "completion_tokens", BigDecimal.valueOf(500),
                        "model_pricing", new BigDecimal("0.000002")
                )
        );
        MetricFormulaEvaluator.FormulaEvaluationResult sum = evaluator.evaluateConfigured(
                "prompt_tokens + completion_tokens",
                Map.of(
                        "operator", "sum",
                        "inputs", List.of("prompt_tokens", "completion_tokens")
                ),
                Map.of(
                        "prompt_tokens", BigDecimal.valueOf(1_000),
                        "completion_tokens", BigDecimal.valueOf(500)
                )
        );

        assertTrue(cost.hasValue());
        assertEquals(new BigDecimal("0.003000"), cost.value());
        assertTrue(sum.hasValue());
        assertEquals(BigDecimal.valueOf(1_500), sum.value());
    }

    @Test
    void shouldPassthroughPercentileAndStddevValues() {
        MetricFormulaEvaluator.FormulaEvaluationResult p95 = evaluator.evaluateConfigured(
                "p95(latency_ms)",
                Map.of("operator", "p95", "input", "p95_latency_ms"),
                Map.of("p95_latency_ms", BigDecimal.valueOf(1245))
        );
        MetricFormulaEvaluator.FormulaEvaluationResult stddev = evaluator.evaluateConfigured(
                "stddev(rerun_score)",
                Map.of("operator", "stddev", "input", "score_variance"),
                Map.of("score_variance", new BigDecimal("0.08"))
        );

        assertTrue(p95.hasValue());
        assertEquals(BigDecimal.valueOf(1245), p95.value());
        assertTrue(stddev.hasValue());
        assertEquals(new BigDecimal("0.08"), stddev.value());
    }

    @Test
    void shouldEvaluateFunctionsAndExpressionArguments() {
        Map<String, BigDecimal> variables = Map.of(
                "tool_error_count", BigDecimal.ONE,
                "retry_count", BigDecimal.valueOf(2),
                "citation_count", BigDecimal.valueOf(3)
        );

        BigDecimal expression = evaluator.evaluate(
                "(tool_error_count + retry_count) / max(1, citation_count)",
                variables
        );
        MetricFormulaEvaluator.FormulaEvaluationResult configured = evaluator.evaluateConfigured(
                "tool_error_count / max(1, citation_count)",
                Map.of(
                        "operator", "ratio",
                        "numerator", "tool_error_count + retry_count",
                        "denominator", "max(1, citation_count)"
                ),
                variables
        );

        assertEquals(BigDecimal.ONE, expression);
        assertTrue(configured.hasValue());
        assertEquals(new BigDecimal("1.000000"), configured.value());
    }

    @Test
    void shouldEvaluateAbsoluteDeltaWithoutHidingMissingInputs() {
        assertEquals(
                new BigDecimal("0.35"),
                evaluator.evaluate(
                        "abs(current_score - baseline_score)",
                        Map.of(
                                "current_score", new BigDecimal("0.55"),
                                "baseline_score", new BigDecimal("0.90")
                        )
                )
        );
        assertEquals(
                null,
                evaluator.evaluate(
                        "abs(current_score - baseline_score)",
                        Map.of("current_score", new BigDecimal("0.55"))
                )
        );
    }

    @Test
    void shouldEvaluatePercentileForSingleRunObservation() {
        assertEquals(
                new BigDecimal("0.08"),
                evaluator.evaluate(
                        "percentile(latency_sec, 95)",
                        Map.of("latency_sec", new BigDecimal("0.08"))
                )
        );
    }
}
