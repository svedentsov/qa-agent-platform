package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticNumericOutputContractsTest {

    private static final EvaluatorRuleGroup FAMILY =
            EvaluatorRuleGroup.valueOf("CONTENT_QUALITY");
    private static final EvaluatorRuleCode RULE = EvaluatorRuleCode.of(
            "QUALITY_RELEVANCE",
            FAMILY
    );

    @Test
    void numericOutputContainsOnlyScoreReasonAndGroundableEvidence()
            throws Exception {
        var output = new ConfigurableEvaluatorScoreOutput(
                "configurable-evaluator-score-v2",
                FAMILY,
                "evaluator-version:00000000-0000-4000-8000-000000000001:2",
                List.of(new ConfigurableEvaluatorScoreResult(
                        "evaluator:item-1:quality_relevance",
                        "a".repeat(64),
                        RULE,
                        new BigDecimal("0.75"),
                        "Основная мысль релевантна, но сформулирована не полностью.",
                        List.of(new EvaluatorScoreEvidence(
                                SemanticContentField.DESCRIPTION,
                                "Выгода уже ждёт вас",
                                1
                        ))
                ))
        );

        String json = new ObjectMapper().writeValueAsString(output);

        assertThat(output.results().getFirst().score())
                .isEqualByComparingTo("0.75");
        assertThat(output.resultRuleCodes()).containsExactly(RULE);
        assertThat(json)
                .contains("\"score\":0.75", "\"reason\"")
                .doesNotContain(
                        "outcome",
                        "reasonCode",
                        "abstainReason",
                        "verdict",
                        "weight",
                        "severity"
                );
    }

    @Test
    void numericResultRejectsMissingReasonAndInvalidPrecision() {
        assertThatThrownBy(() -> result(new BigDecimal("0.33333"), "Причина"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("four fractional digits");
        assertThatThrownBy(() -> result(new BigDecimal("0.5"), " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("plain text");
    }

    @Test
    void numericOutputRejectsRuleFromAnotherFamily() {
        EvaluatorRuleCode other = EvaluatorRuleCode.of(
                "QUALITY_OTHER",
                EvaluatorRuleGroup.valueOf("OTHER_FAMILY")
        );
        assertThatThrownBy(() -> new ConfigurableEvaluatorScoreOutput(
                "configurable-evaluator-score-v2",
                FAMILY,
                "evaluator-version:00000000-0000-4000-8000-000000000001:2",
                List.of(new ConfigurableEvaluatorScoreResult(
                        "evaluator:item-1:quality_other",
                        "a".repeat(64),
                        other,
                        BigDecimal.ONE,
                        "Критерий соблюдён.",
                        List.of()
                ))
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside the declared rule family");
    }

    private static ConfigurableEvaluatorScoreResult result(
            BigDecimal score,
            String reason
    ) {
        return new ConfigurableEvaluatorScoreResult(
                "evaluator:item-1:quality_relevance",
                "a".repeat(64),
                RULE,
                score,
                reason,
                List.of()
        );
    }
}
