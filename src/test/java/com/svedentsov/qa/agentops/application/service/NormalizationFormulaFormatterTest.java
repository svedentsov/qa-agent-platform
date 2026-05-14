package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NormalizationFormulaFormatterTest {

    private final NormalizationFormulaFormatter formatter = new NormalizationFormulaFormatter();

    @Test
    void shouldInferInverseStrategyFromLowerIsBetterDirection() {
        EvaluationModelRuleResponse rule = EvaluationModelRuleResponse.builder()
                .metricDirection("lower_is_better")
                .build();

        assertEquals("min_max_inverse", formatter.strategy(rule));
        assertEquals("Линейная (обратная)", formatter.label(formatter.strategy(rule)));
        assertEquals("Ниже - лучше", formatter.directionLabel(rule.metricDirection()));
        assertTrue(formatter.invertEnabled(rule));
    }

    @Test
    void shouldPreferExplicitNormalizationOverride() {
        EvaluationModelRuleResponse rule = EvaluationModelRuleResponse.builder()
                .metricDirection("higher_is_better")
                .normalization("min_max")
                .normalizationOverride("log_inverse")
                .build();

        assertEquals("log_inverse", formatter.strategy(rule));
        assertEquals("log1p(провал - x) / log1p(провал - цель) * 100", formatter.displayFormula(rule));
        assertTrue(formatter.invertEnabled(rule));
    }

    @Test
    void shouldKeepHigherIsBetterAsForwardMinMax() {
        EvaluationModelRuleResponse rule = EvaluationModelRuleResponse.builder()
                .metricDirection("higher_is_better")
                .normalization(null)
                .build();

        assertEquals("min_max", formatter.strategy(rule));
        assertEquals("Линейная", formatter.label(formatter.strategy(rule)));
        assertFalse(formatter.invertEnabled(rule));
        assertTrue(formatter.clampEnabled());
    }
}
