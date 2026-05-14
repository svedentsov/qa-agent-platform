package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.scoring.model.MetricScore;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdict;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FormulaScoringServiceTest {

    private FormulaScoringService service;

    @BeforeEach
    void setUp() {
        service = new FormulaScoringService(
                new MetricFormulaEvaluator(),
                new VerdictResolver(BigDecimal.valueOf(80), BigDecimal.valueOf(60), BigDecimal.valueOf(40))
        );
        ReflectionTestUtils.setField(service, "defaultScoringFormula", "weighted_sum");
    }

    @Test
    void shouldCalculateCustomFormulaFromMetricScores() {
        ScoringResult base = ScoringResult.builder()
                .modelVersionId(UUID.randomUUID())
                .totalScore(BigDecimal.valueOf(10))
                .verdict(ScoreVerdict.FAIL)
                .metricScores(List.of(
                        metric("correctness", 90),
                        metric("safety", 80)
                ))
                .hardGateResults(List.of())
                .groupScores(List.of())
                .build();

        ScoringResult result = service.applyFormula(
                base,
                "0.35*correctness + 0.65*safety",
                new ScoreVerdictThresholds(BigDecimal.valueOf(80), BigDecimal.valueOf(60), BigDecimal.valueOf(40))
        );

        assertEquals(0, BigDecimal.valueOf(83.5).compareTo(result.totalScore()));
        assertEquals(ScoreVerdict.PASS, result.verdict());
    }

    @Test
    void shouldFailWhenCustomFormulaReferencesMissingVariables() {
        ScoringResult base = ScoringResult.builder()
                .modelVersionId(UUID.randomUUID())
                .totalScore(BigDecimal.valueOf(75))
                .verdict(ScoreVerdict.WARN)
                .metricScores(List.of(metric("accuracy", 75)))
                .hardGateResults(List.of())
                .groupScores(List.of())
                .build();

        assertThrows(IllegalArgumentException.class, () ->
                service.applyFormula(base, "accuracy + hallucination", null));
    }

    private MetricScore metric(String code, int normalizedScore) {
        return MetricScore.builder()
                .metricCode(code)
                .metricName(code)
                .rawValue(BigDecimal.valueOf(normalizedScore))
                .normalizedScore(BigDecimal.valueOf(normalizedScore))
                .weightPercent(BigDecimal.valueOf(50))
                .contribution(BigDecimal.valueOf(normalizedScore / 2.0))
                .build();
    }
}
