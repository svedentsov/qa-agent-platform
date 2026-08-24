package com.svedentsov.qa.pushquality.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorResultExportProjectionTest {

    @Test
    void exportsBoundedNumericScoreReasonEvidenceAndFormulaLineage() {
        String projected = PushEvaluatorResultExportProjection.safeJson("""
            [{
              "evaluatorCode":"QUALITY_STYLE",
              "evaluatorName":"Дружелюбный тон",
              "evaluatorDescription":"Оценивает тон сообщения.",
              "evaluatorVersionId":"10000000-0000-0000-0000-000000000001",
              "evaluatorVersion":2,
              "definitionDigest":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
              "familyCode":"STYLE",
              "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
              "status":"COMPLETED",
              "applicable":true,
              "resultSchemaVersion":"push-evaluator-result-envelope-v2",
              "safeSummaryCode":"NUMERIC_SCORE_ACCEPTED",
              "decisionAuthority":"MODEL_SCORE",
              "rawScore":0.75,
              "score":75,
              "reason":"Тон в основном нейтральный.",
              "evidence":[{
                "field":"description",
                "quote":"Ваш заказ готов",
                "occurrence":0,
                "hiddenOffset":42
              }],
              "scoreScaleVersion":"push-evaluator-score-scale-v1",
              "applicability":"APPLICABLE",
              "executionStatus":"COMPLETED",
              "scoreGroupId":"STYLE",
              "configuredFormulaWeight":0.5,
              "effectiveFormulaWeight":1,
              "weightedFormulaContribution":0.75,
              "rawProviderPayload":"must-not-leak"
            }]
            """);

        assertThat(projected)
            .contains("\"rawScore\":0.75")
            .contains("\"evaluatorName\":\"Дружелюбный тон\"")
            .contains("\"evaluatorDescription\":\"Оценивает тон сообщения.\"")
            .contains("\"reason\":\"Тон в основном нейтральный.\"")
            .contains("\"quote\":\"Ваш заказ готов\"")
            .contains("\"scoreGroupId\":\"STYLE\"")
            .doesNotContain("hiddenOffset", "rawProviderPayload");
    }

    @Test
    void rejectsUnboundedNumericReasonAndEvidence() {
        assertThatThrownBy(() -> PushEvaluatorResultExportProjection.safeJson(
            "[{\"reason\":\"" + "x".repeat(1_001) + "\"}]"
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("reason");

        assertThatThrownBy(() -> PushEvaluatorResultExportProjection.safeJson(
            "[{\"evidence\":[{},{},{},{},{}]}]"
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("bounded array");
    }
}
