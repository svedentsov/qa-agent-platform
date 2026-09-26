package com.svedentsov.qa.pushquality.integration.platform.scoring;

import com.svedentsov.qa.agentops.domain.scoring.service.HardGateEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricAggregationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import com.svedentsov.qa.pushquality.application.port.scoring.PushSoftScoringPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.SoftScore;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BREVITY;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.CLARITY;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.LANGUAGE_STYLE;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.SCORE_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.TITLE_BODY_COMPLEMENTARITY;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.TITLE_BODY_CONSISTENCY;
import static org.assertj.core.api.Assertions.assertThat;

class PushSoftScoringAdapterTest {

    @Test
    void ownedPortDelegatesToTheSharedEngineAndReturnsTheVersionedSoftScore() {
        MetricThresholdEvaluator thresholdEvaluator =
            new MetricThresholdEvaluator();
        ScoringEngine engine = new ScoringEngine(
            new MetricNormalizationService(),
            new MetricAggregationService(),
            new HardGateEvaluator(thresholdEvaluator),
            thresholdEvaluator,
            new VerdictResolver(
                BigDecimal.valueOf(80),
                BigDecimal.valueOf(65),
                BigDecimal.ZERO
            )
        );
        PushSoftScoringPort scoring = new PushSoftScoringAdapter(engine);
        Map<String, BigDecimal> dimensions = Map.of(
            CLARITY, BigDecimal.valueOf(80),
            BREVITY, BigDecimal.valueOf(70),
            TITLE_BODY_CONSISTENCY, BigDecimal.valueOf(60),
            TITLE_BODY_COMPLEMENTARITY, BigDecimal.valueOf(50),
            LANGUAGE_STYLE, BigDecimal.valueOf(40)
        );

        SoftScore score = scoring.calculate(dimensions);

        assertThat(score.total()).isEqualByComparingTo("62.000");
        assertThat(score.dimensions())
            .containsExactlyInAnyOrderEntriesOf(dimensions);
        assertThat(score.definitionVersion())
            .isEqualTo(SCORE_DEFINITION_VERSION);
        assertThat(scoring.dimensionWeights()).containsExactlyInAnyOrderEntriesOf(
            Map.of(
                CLARITY, BigDecimal.valueOf(25),
                BREVITY, BigDecimal.valueOf(20),
                TITLE_BODY_CONSISTENCY, BigDecimal.valueOf(20),
                TITLE_BODY_COMPLEMENTARITY, BigDecimal.valueOf(20),
                LANGUAGE_STYLE, BigDecimal.valueOf(15)
            )
        );
    }
}
