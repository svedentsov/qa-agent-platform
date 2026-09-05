package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .BatchDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .FloorEvaluation;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .FloorEvaluationState;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .RowDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .RowDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .SoftScore;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
    .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer
    .RowDuplicateSignal;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorScope;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreThresholdOperator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluationDisplayMetricsDecisionPolicyProjectionTest {

    private static final ObjectMapper MAPPER = new ObjectMapper()
        .findAndRegisterModules();

    @Test
    void persistsTypedFiredFloorsAndExactEvaluatorLineage() {
        UUID rowId = UUID.randomUUID();
        UUID breachedVersion = UUID.randomUUID();
        UUID notApplicableVersion = UUID.randomUUID();
        List<FloorEvaluation> floors = List.of(
            new FloorEvaluation(
                ScoreFloorScope.EVALUATOR,
                "CHECK_BREACHED",
                breachedVersion,
                new BigDecimal("0.75"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                new BigDecimal("0.70"),
                ReviewAction.REVIEW,
                FloorEvaluationState.BREACHED,
                false,
                false
            ),
            new FloorEvaluation(
                ScoreFloorScope.GROUP,
                "LANGUAGE",
                null,
                new BigDecimal("0.80"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                null,
                ReviewAction.REVIEW,
                FloorEvaluationState.UNAVAILABLE,
                false,
                false
            ),
            new FloorEvaluation(
                ScoreFloorScope.EVALUATOR,
                "CHECK_NA",
                notApplicableVersion,
                new BigDecimal("0.50"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                null,
                ReviewAction.REVIEW,
                FloorEvaluationState.NOT_APPLICABLE,
                true,
                false
            )
        );
        RowDecisionProvenance provenance = RowDecisionProvenance.fromPolicyEvaluation(
            "push-score-decision-policy-snapshot-v1",
            "d".repeat(64),
            new BigDecimal("0.90"),
            Verdict.PASS,
            Verdict.REVIEW,
            false,
            floors,
            List.of()
        ).withFinalDecision(
            Verdict.REVIEW,
            true,
            true,
            com.svedentsov.qa.pushquality.domain
                .PushDeterministicRuleContracts.Severity.HIGH,
            0
        );
        RowDecision decision = new RowDecision(
            rowId,
            new SoftScore(
                BigDecimal.valueOf(90),
                Map.of(),
                "push-weighted-group-score-v1"
            ),
            Verdict.REVIEW,
            null,
            true,
            0,
            "push-score-decision-policy-snapshot-v1",
            "push-hard-gates-v1",
            provenance
        );
        PersistedRowEvaluation evaluation = new PersistedRowEvaluation(
            rowId,
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            1,
            "a".repeat(64),
            "b".repeat(64),
            "c".repeat(64),
            List.of(),
            decision,
            new RowDuplicateSignal(rowId, null, 1, null, 1),
            Instant.parse("2026-09-02T00:00:00Z")
        );

        Map<String, Object> display =
            PushEvaluationDisplayMetricsProjection.project(
                evaluation,
                null
            );
        JsonNode json = MAPPER.valueToTree(
            display.get("decisionPolicyOutcome")
        );

        assertThat(display)
            .containsEntry(
                "thresholdVersion",
                "push-score-decision-policy-snapshot-v1"
            )
            .containsEntry("hardGatePolicyVersion", "push-hard-gates-v1");
        assertThat(json.path("policyDigest").asText())
            .isEqualTo("d".repeat(64));
        assertThat(json.path("decisionSources"))
            .extracting(JsonNode::toString)
            .containsExactly(
                "\"SCORE_BAND\"",
                "\"EVALUATOR_FLOOR\"",
                "\"GROUP_FLOOR\"",
                "\"FLOOR_OBSERVATION_UNAVAILABLE\"",
                "\"SEMANTIC_INCOMPLETE\"",
                "\"FINDING_REQUIRES_HUMAN_REVIEW\"",
                "\"FINDING_SEVERITY_HIGH\""
            );
        assertThat(json.path("finalVerdict").asText()).isEqualTo("REVIEW");
        assertThat(json.path("semanticIncomplete").asBoolean()).isTrue();
        assertThat(json.path("findingRequiresHumanReview").asBoolean())
            .isTrue();
        assertThat(json.path("maximumFindingSeverity").asText())
            .isEqualTo("HIGH");
        assertThat(json.path("floorEvaluations")).hasSize(3);
        assertThat(json.path("firedFloors")).hasSize(2);
        assertThat(json.path("firedFloors").get(0).path("state").asText())
            .isEqualTo("BREACHED");
        assertThat(json.path("firedFloors").get(0)
            .path("evaluatorVersionId").asText())
            .isEqualTo(breachedVersion.toString());
        assertThat(json.path("firedFloors").get(0)
            .path("minimumScore").decimalValue())
            .isEqualByComparingTo("0.75");
        assertThat(json.path("firedFloors").get(0)
            .path("observedScore").decimalValue())
            .isEqualByComparingTo("0.70");
        assertThat(json.path("firedFloors").get(1).path("state").asText())
            .isEqualTo("UNAVAILABLE");
        assertThat(json.path("floorEvaluations").get(2)
            .path("state").asText())
            .isEqualTo("NOT_APPLICABLE");
        assertThat(json.path("firedFloors").toString())
            .doesNotContain("CHECK_NA");
    }

    @Test
    void rejectsCorruptedPersistedRowVerdictAndDecisionSources() {
        String corrupt = """
            {
              "policySnapshotVersion":"push-score-decision-policy-snapshot-v1",
              "policyDigest":"%s",
              "observedScore":0.9,
              "scoreBandVerdict":"PASS",
              "policyVerdict":"PASS",
              "incompleteActionApplied":false,
              "floorEvaluations":[],
              "firedFloors":[],
              "decisionSources":[
                "SCORE_BAND",
                "EVALUATOR_FLOOR",
                "SEMANTIC_INCOMPLETE"
              ],
              "finalVerdict":"PASS",
              "semanticIncomplete":true,
              "findingRequiresHumanReview":false,
              "maximumFindingSeverity":null,
              "deterministicCriticalHardGateCount":0
            }
            """.formatted("d".repeat(64));

        assertThatThrownBy(() -> MAPPER.readValue(
            corrupt,
            RowDecisionProvenance.class
        )).hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsCorruptedPersistedBatchVerdict() {
        String corrupt = """
            {
              "policySnapshotVersion":"push-score-decision-policy-snapshot-v1",
              "policyDigest":"%s",
              "observedScore":0.9,
              "minimumScore":0,
              "inheritedWorstRowVerdict":"PASS",
              "partialFailureActionApplied":true,
              "incompleteAuditActionApplied":false,
              "belowMinimumActionApplied":false,
              "policyVerdict":"PASS",
              "decisionSources":["WORST_ROW_VERDICT","PARTIAL_FAILURE"]
            }
            """.formatted("d".repeat(64));

        assertThatThrownBy(() -> MAPPER.readValue(
            corrupt,
            BatchDecisionProvenance.class
        )).hasRootCauseInstanceOf(IllegalArgumentException.class);
    }
}
