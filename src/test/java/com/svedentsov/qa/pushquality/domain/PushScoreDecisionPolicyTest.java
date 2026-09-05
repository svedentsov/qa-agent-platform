package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.BatchDecisionPolicy;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayBand;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayRoundingMode;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorAggregation;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorWeight;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.GroupAggregation;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.MissingResultPolicy;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.Reducer;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.RoundingPolicy;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.RowVerdictBand;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreDecisionPolicy;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreDecisionVerdict;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorRule;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorScope;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreThresholdOperator;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreFormulaDefinition;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreGroup;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .Verdict;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts;

import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreDecisionPolicyContracts.DECISION_POLICY_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushScoreDecisionPolicyTest {

    private static final UUID VERSION_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000001"
    );

    @Test
    void materializesTheCurrentBehaviorWithoutLlmBlockOrExactOneFloor() {
        ScoreDecisionPolicy policy = PushScoreDecisionPolicyContracts.migratedCurrentBehaviorDecisionPolicy();

        assertThat(policy.rowVerdictBands())
            .extracting(RowVerdictBand::verdict)
            .containsExactly(
                ScoreDecisionVerdict.REVIEW,
                ScoreDecisionVerdict.WARN,
                ScoreDecisionVerdict.PASS
            );
        assertThat(policy.rowVerdictBands().get(0).maxExclusive())
            .isEqualByComparingTo("0.65");
        assertThat(policy.rowVerdictBands().get(1).maxExclusive())
            .isEqualByComparingTo("0.80");
        assertThat(policy.floorRules())
            .singleElement()
            .satisfies(rule -> {
                assertThat(rule.minimumScore()).isEqualByComparingTo("0.75");
                assertThat(rule.operator())
                    .isEqualTo(ScoreThresholdOperator.GREATER_THAN_OR_EQUAL);
                assertThat(rule.onBreach()).isEqualTo(ReviewAction.REVIEW);
                assertThat(rule.targets()).hasSize(11);
            });
        assertThat(policy.batchPolicy().minimumScore())
            .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(policy.platformHardGatePolicyVersion())
            .isEqualTo(PushEvaluationAggregationContracts
                .HARD_GATE_POLICY_VERSION);
    }

    @Test
    void rejectsGappedOverlappingAndNonMonotonicVerdictBands() {
        assertThatThrownBy(() -> policyWithBands(List.of(
            band(ScoreDecisionVerdict.REVIEW, "0", "0.65", false),
            band(ScoreDecisionVerdict.WARN, "0.66", "0.80", false),
            band(ScoreDecisionVerdict.PASS, "0.80", "1", true)
        ))).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("contiguous");

        assertThatThrownBy(() -> policyWithBands(List.of(
            band(ScoreDecisionVerdict.REVIEW, "0", "0.70", false),
            band(ScoreDecisionVerdict.WARN, "0.65", "0.80", false),
            band(ScoreDecisionVerdict.PASS, "0.80", "1", true)
        ))).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("contiguous");

        assertThatThrownBy(() -> policyWithBands(List.of(
            band(ScoreDecisionVerdict.WARN, "0", "0.65", false),
            band(ScoreDecisionVerdict.REVIEW, "0.65", "0.80", false),
            band(ScoreDecisionVerdict.PASS, "0.80", "1", true)
        ))).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("REVIEW/WARN/PASS");
    }

    @Test
    void limitsPolicyV1BandBoundariesToComparisonPrecision() {
        assertThatThrownBy(() -> new RowVerdictBand(
            ScoreDecisionVerdict.REVIEW,
            BigDecimal.ZERO,
            new BigDecimal("0.649999"),
            null
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("at most 5 fractional digits");

        assertThat(new RowVerdictBand(
            ScoreDecisionVerdict.REVIEW,
            BigDecimal.ZERO,
            new BigDecimal("0.64999"),
            null
        ).maxExclusive()).isEqualByComparingTo("0.64999");
    }

    @Test
    void rejectsExactOneAndDuplicateContinuousFloorTargets() {
        assertThatThrownBy(() -> new ScoreFloorRule(
            ScoreFloorScope.EVALUATOR,
            List.of("CHECK_A"),
            BigDecimal.ONE,
            ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
            ReviewAction.REVIEW,
            false,
            false
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("exact 1.0");

        ScoreFloorRule first = floor("CHECK_A", false);
        assertThatThrownBy(() -> policyWithFloors(List.of(first, first)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("duplicated");
    }

    @Test
    void validatesFloorTargetsAndRequiresExplicitAdvisoryOptIn() {
        ScoreFormulaDefinition formula = formula();

        assertThatThrownBy(() -> policyWithFloors(List.of(
            floor("CHECK_MISSING", false)
        )).validateAgainst(formula, Set.of("CHECK_SCORING")))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("absent from profile");

        assertThatThrownBy(() -> policyWithFloors(List.of(
            floor("CHECK_ADVISORY", false)
        )).validateAgainst(
            formula,
            Set.of("CHECK_SCORING", "CHECK_ADVISORY")
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("explicit opt-in");

        policyWithFloors(List.of(floor("CHECK_ADVISORY", true)))
            .validateAgainst(
                formula,
                Set.of("CHECK_SCORING", "CHECK_ADVISORY")
            );
    }

    @Test
    void strictJsonRejectsUnknownFieldsAndBlockAction() throws Exception {
        ObjectMapper mapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build()
            .findAndRegisterModules();
        ObjectNode policyJson = mapper.valueToTree(
            policyWithFloors(List.of(floor("CHECK_SCORING", false)))
        );
        ObjectNode floor = (ObjectNode) policyJson.withArray("floorRules")
            .get(0);
        floor.put("unsupportedSafetyOverride", true);

        assertThatThrownBy(() -> mapper.treeToValue(
            policyJson,
            ScoreDecisionPolicy.class
        )).hasMessageContaining("unsupportedSafetyOverride");

        floor.remove("unsupportedSafetyOverride");
        floor.put("onBreach", "BLOCK");
        assertThatThrownBy(() -> mapper.treeToValue(
            policyJson,
            ScoreDecisionPolicy.class
        )).hasMessageContaining("BLOCK");
    }

    @Test
    void acceptsConfigurableBatchActionsButNeverPass() {
        BatchDecisionPolicy configured = new BatchDecisionPolicy(
            true,
            Verdict.WARN,
            Verdict.REVIEW,
            BigDecimal.ZERO,
            Verdict.BLOCK
        );

        assertThat(configured.partialFailureAction()).isEqualTo(Verdict.WARN);
        assertThat(configured.incompleteAuditAction()).isEqualTo(Verdict.REVIEW);
        assertThat(configured.belowMinimumAction()).isEqualTo(Verdict.BLOCK);
        assertThatThrownBy(() -> new BatchDecisionPolicy(
            true,
            Verdict.PASS,
            Verdict.REVIEW,
            BigDecimal.ZERO,
            Verdict.REVIEW
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("partialFailureAction");
    }

    private static ScoreDecisionPolicy policyWithFloors(
        List<ScoreFloorRule> floors
    ) {
        return new ScoreDecisionPolicy(
            DECISION_POLICY_SCHEMA_VERSION,
            validBands(),
            floors,
            ReviewAction.REVIEW,
            batchPolicy(),
            PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION,
            List.of()
        );
    }

    private static ScoreDecisionPolicy policyWithBands(
        List<RowVerdictBand> bands
    ) {
        return new ScoreDecisionPolicy(
            DECISION_POLICY_SCHEMA_VERSION,
            bands,
            List.of(),
            ReviewAction.REVIEW,
            batchPolicy(),
            PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION,
            List.of()
        );
    }

    private static List<RowVerdictBand> validBands() {
        return List.of(
            band(ScoreDecisionVerdict.REVIEW, "0", "0.65", false),
            band(ScoreDecisionVerdict.WARN, "0.65", "0.80", false),
            band(ScoreDecisionVerdict.PASS, "0.80", "1", true)
        );
    }

    private static RowVerdictBand band(
        ScoreDecisionVerdict verdict,
        String lower,
        String upper,
        boolean inclusive
    ) {
        return new RowVerdictBand(
            verdict,
            new BigDecimal(lower),
            inclusive ? null : new BigDecimal(upper),
            inclusive ? new BigDecimal(upper) : null
        );
    }

    private static ScoreFloorRule floor(
        String target,
        boolean allowAdvisory
    ) {
        return new ScoreFloorRule(
            ScoreFloorScope.EVALUATOR,
            List.of(target),
            new BigDecimal("0.75"),
            ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
            ReviewAction.REVIEW,
            allowAdvisory,
            false
        );
    }

    private static BatchDecisionPolicy batchPolicy() {
        return new BatchDecisionPolicy(
            true,
            Verdict.REVIEW,
            Verdict.REVIEW,
            BigDecimal.ZERO,
            Verdict.REVIEW
        );
    }

    private static ScoreFormulaDefinition formula() {
        return new ScoreFormulaDefinition(
            FORMULA_SCHEMA_VERSION,
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true, true)),
            List.of(new EvaluatorWeight(
                "CHECK_SCORING",
                VERSION_ID,
                "QUALITY",
                100,
                EvaluatorAggregation.AVERAGE,
                true,
                true
            )),
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            new BigDecimal("0.90"),
            List.of(new DisplayBand(
                "ALL",
                "All",
                BigDecimal.ZERO,
                BigDecimal.ONE,
                "quality-all"
            )),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1),
            List.of()
        );
    }
}
