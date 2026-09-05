package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.scoring.PushSoftScoringPort;

import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .BatchDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .DecisionPolicySource;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .FloorEvaluation;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .FloorEvaluationState;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ProfiledBatchDecision;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ProfiledRowDecision;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .RowDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ScenarioEvaluatorCell;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ScenarioExecutionState;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ScenarioSignals;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
    .ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
    .RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
    .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
    .Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .BatchInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .BatchRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .RowDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .SoftScore;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.BatchDecisionPolicy;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayBand;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayRoundingMode;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorAggregation;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.EvaluatorContribution;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorWeight;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.GroupAggregation;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.GroupScore;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.MissingResultPolicy;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.Reducer;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.RoundingPolicy;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.RowScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.RowVerdictBand;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreDecisionPolicy;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreDecisionVerdict;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorRule;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorScope;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreThresholdOperator;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreFormulaDefinition;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreGroup;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreState;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts;

import static com.svedentsov.qa.pushquality.domain
    .PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain
    .PushEvaluationAggregationContracts.THRESHOLD_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreDecisionPolicyContracts.DECISION_POLICY_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreSnapshotContracts.DECISION_POLICY_SNAPSHOT_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreFormulaContracts.FORMULA_ENGINE_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreSnapshotContracts.FORMULA_SNAPSHOT_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreSnapshotContracts.ROW_SCORE_SNAPSHOT_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreDecisionPolicyContracts.migratedCurrentBehaviorDecisionPolicy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class PushProfileDecisionPolicyRuntimeTest {

    private static final String FORMULA_DIGEST = "f".repeat(64);
    private static final String POLICY_DIGEST = "d".repeat(64);
    private static final List<String> CORE_CODES = List.of(
        "TOV_MESSAGE_SPECIFICITY",
        "TOV_PART_COHERENCE",
        "TOV_PART_INDEPENDENCE",
        "TOV_METAPHOR_NATURALNESS",
        "TOV_SEMANTIC_REDUNDANCY",
        "TOV_PRAGMATIC_APPROPRIATENESS",
        "TOV_RUSSIAN_ORTHOGRAPHY",
        "TOV_RUSSIAN_SYNTAX",
        "TOV_RUSSIAN_GOVERNMENT",
        "TOV_RUSSIAN_AGREEMENT",
        "TOV_RUSSIAN_COLLOCATION"
    );

    private PushEvaluationAggregator aggregator;
    private PushDecisionPolicyScenarioEvaluator scenarioEvaluator;

    @BeforeEach
    void setUp() {
        aggregator = new PushEvaluationAggregator(
            mock(PushSoftScoringPort.class)
        );
        scenarioEvaluator = new PushDecisionPolicyScenarioEvaluator(
            aggregator
        );
    }

    @ParameterizedTest(name = "legacy v46 parity: {0}")
    @MethodSource("legacyRowCases")
    void migratedPolicyIsDifferentiallyEquivalentToLegacyV46RowMatrix(
        String name,
        String totalScore,
        String coreScore,
        ScoreState state,
        List<RuleFinding> findings,
        boolean semanticIncomplete,
        Verdict expected
    ) {
        RowScoreSnapshot score = rowScore(
            totalScore,
            coreScore,
            state,
            CORE_CODES
        );
        List<EvaluatorResultEnvelope> results = CORE_CODES.stream()
            .map(code -> completed(code, coreScore))
            .toList();
        boolean legacyIncomplete = semanticIncomplete
            || state != ScoreState.COMPLETE
            || PushCoreEvaluatorFloorPolicy.requiresReview(results);
        UUID rowId = UUID.randomUUID();

        RowDecision legacy = aggregator.aggregateNumericEvaluatorRow(
            new RowInput(rowId, findings, Map.of(), legacyIncomplete),
            score
        );
        var profiled = aggregator.aggregateNumericEvaluatorRowWithPolicy(
            new RowInput(rowId, findings, Map.of(), semanticIncomplete),
            score,
            results,
            migratedPolicy()
        );

        assertThat(profiled.decision().verdict())
            .as(name)
            .isEqualTo(legacy.verdict())
            .isEqualTo(expected);
        assertThat(profiled.decision().deterministicHardGateCount())
            .isEqualTo(legacy.deterministicHardGateCount());
        assertThat(profiled.decision().decisionPolicyOutcome())
            .isEqualTo(profiled.provenance());
        assertThat(profiled.provenance().observedScore())
            .isEqualByComparingTo(totalScore);
        assertThat(profiled.provenance().finalVerdict()).isEqualTo(expected);
        assertThat(profiled.provenance().semanticIncomplete())
            .isEqualTo(semanticIncomplete);
        Severity maximumSeverity = findings.stream()
            .map(RuleFinding::severity)
            .max(java.util.Comparator.comparingInt(Enum::ordinal))
            .orElse(null);
        assertThat(profiled.provenance().maximumFindingSeverity())
            .isEqualTo(maximumSeverity);
        assertThat(profiled.provenance().findingRequiresHumanReview())
            .isEqualTo(findings.stream().anyMatch(
                RuleFinding::requiresHumanReview
            ));
        assertThat(profiled.provenance()
            .deterministicCriticalHardGateCount())
            .isEqualTo(expected == Verdict.BLOCK ? 1 : 0);
        if (expected == Verdict.BLOCK) {
            assertThat(profiled.provenance().decisionSources())
                .extracting(Enum::name)
                .contains("DETERMINISTIC_CRITICAL_HARD_GATE");
        }
        if (expected != Verdict.BLOCK) {
            assertThat(profiled.decision().deterministicHardGateCount())
                .isZero();
        }
    }

    @Test
    void unavailableStrictScoreIsReviewInBothLegacyAndProfiledPaths() {
        UUID rowId = UUID.randomUUID();
        RowDecision deterministic = new RowDecision(
            rowId,
            new SoftScore(
                BigDecimal.valueOf(100),
                Map.of(),
                "deterministic-score-v1"
            ),
            Verdict.PASS,
            null,
            false,
            0,
            THRESHOLD_VERSION,
            HARD_GATE_POLICY_VERSION
        );
        RowScoreSnapshot unavailable = unavailableRowScore();
        List<EvaluatorResultEnvelope> results = CORE_CODES.stream()
            .map(code -> completed(code, "1"))
            .toList();

        RowDecision legacy = aggregator.requireReview(deterministic);
        var profiled = aggregator.applyUnavailableNumericPolicy(
            deterministic,
            unavailable,
            results,
            migratedPolicy()
        );

        assertThat(profiled.decision().verdict())
            .isEqualTo(legacy.verdict())
            .isEqualTo(Verdict.REVIEW);
        assertThat(profiled.provenance().incompleteActionApplied()).isTrue();
        assertThat(profiled.provenance().scoreBandVerdict()).isNull();
    }

    @ParameterizedTest(name = "legacy batch parity: {0}")
    @MethodSource("legacyBatchCases")
    void migratedPolicyIsDifferentiallyEquivalentToLegacyV46BatchMatrix(
        String name,
        Verdict rowVerdict,
        int partialFailures,
        ScoreState state,
        Verdict expected
    ) {
        RowScoreSnapshot score = state == ScoreState.UNAVAILABLE
            ? unavailableRowScore()
            : rowScore("0.9", "1", state, List.of("CHECK_QUALITY"));
        BatchInput input = new BatchInput(
            List.of(new BatchRow(
                UUID.randomUUID(),
                BigDecimal.valueOf(90),
                rowVerdict,
                score
            )),
            partialFailures,
            formula()
        );

        var legacy = aggregator.aggregateBatch(input, 0);
        var profiled = aggregator.aggregateBatchWithPolicy(
            input,
            migratedPolicy()
        );

        assertThat(profiled.decision().verdict())
            .as(name)
            .isEqualTo(legacy.verdict())
            .isEqualTo(expected);
        if (legacy.totalScore() == null) {
            assertThat(profiled.decision().totalScore()).isNull();
        } else {
            assertThat(profiled.decision().totalScore())
                .isEqualByComparingTo(legacy.totalScore());
        }
    }

    @Test
    void scoringFloorsProduceTypedReviewWhileNonScoringCheckIsIgnoredWithoutBlocking() {
        ScoreDecisionPolicySnapshot policy = policy(
            List.of(
                new ScoreFloorRule(
                    ScoreFloorScope.EVALUATOR,
                    List.of("CHECK_QUALITY"),
                    new BigDecimal("0.75"),
                    ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                    ReviewAction.REVIEW,
                    false,
                    false
                ),
                new ScoreFloorRule(
                    ScoreFloorScope.GROUP,
                    List.of("QUALITY"),
                    new BigDecimal("0.80"),
                    ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                    ReviewAction.REVIEW,
                    false,
                    false
                ),
                new ScoreFloorRule(
                    ScoreFloorScope.EVALUATOR,
                    List.of("CHECK_ADVISORY"),
                    new BigDecimal("0.50"),
                    ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                    ReviewAction.REVIEW,
                    true,
                    false
                )
            ),
            "0"
        );
        RowScoreSnapshot score = customRowScore(
            "0.9999",
            "0.79",
            "0.9999",
            true
        );
        List<EvaluatorResultEnvelope> results = List.of(
            completed("CHECK_QUALITY", "0.9999"),
            completed("CHECK_ADVISORY", "0.40")
        );

        var profiled = aggregator.aggregateNumericEvaluatorRowWithPolicy(
            new RowInput(UUID.randomUUID(), List.of(), Map.of(), false),
            score,
            results,
            policy
        );

        assertThat(profiled.provenance().scoreBandVerdict())
            .isEqualTo(Verdict.PASS);
        assertThat(profiled.decision().verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(profiled.decision().deterministicHardGateCount()).isZero();
        assertThat(profiled.provenance().firedFloors())
            .extracting(value -> value.target())
            .containsExactly("QUALITY");
    }

    @ParameterizedTest(name = "threshold operator {0} with observed {1} is {2}")
    @MethodSource("thresholdOperatorCases")
    void configuredThresholdOperatorControlsBoundaryDecision(
        ScoreThresholdOperator operator,
        String observed,
        FloorEvaluationState expectedState
    ) {
        ScoreDecisionPolicySnapshot policy = policy(
            List.of(new ScoreFloorRule(
                ScoreFloorScope.EVALUATOR,
                List.of("CHECK_QUALITY"),
                new BigDecimal("0.75"),
                operator,
                ReviewAction.REVIEW,
                false,
                false
            )),
            "0"
        );
        var profiled = aggregator.aggregateNumericEvaluatorRowWithPolicy(
            new RowInput(UUID.randomUUID(), List.of(), Map.of(), false),
            customRowScore("0.95", "0.95", observed, true),
            List.of(completed("CHECK_QUALITY", observed)),
            policy
        );

        assertThat(profiled.provenance().floorEvaluations())
            .singleElement()
            .satisfies(floor -> {
                assertThat(floor.operator()).isEqualTo(operator);
                assertThat(floor.state()).isEqualTo(expectedState);
            });
        assertThat(profiled.decision().verdict()).isEqualTo(
            expectedState == FloorEvaluationState.BREACHED
                ? Verdict.REVIEW
                : Verdict.PASS
        );
    }

    @ParameterizedTest(name = "blocking threshold operator {0} with observed {1} is {2}")
    @MethodSource("thresholdOperatorCases")
    void blockingThresholdOperatorControlsRowVerdict(
        ScoreThresholdOperator operator,
        String observed,
        FloorEvaluationState expectedState
    ) {
        ScoreDecisionPolicySnapshot blockingPolicy = policy(
            List.of(new ScoreFloorRule(
                ScoreFloorScope.EVALUATOR,
                List.of("CHECK_QUALITY"),
                new BigDecimal("0.75"),
                operator,
                ReviewAction.REVIEW,
                false,
                true
            )),
            "0"
        );

        var profiled = aggregator.aggregateNumericEvaluatorRowWithPolicy(
            new RowInput(UUID.randomUUID(), List.of(), Map.of(), false),
            customRowScore("0.95", "0.95", observed, true),
            List.of(completed("CHECK_QUALITY", observed)),
            blockingPolicy
        );

        assertThat(profiled.provenance().floorEvaluations())
            .singleElement()
            .satisfies(floor -> {
                assertThat(floor.hardGate()).isTrue();
                assertThat(floor.state()).isEqualTo(expectedState);
            });
        assertThat(profiled.decision().verdict()).isEqualTo(
            expectedState == FloorEvaluationState.BREACHED
                ? Verdict.BLOCK
                : Verdict.PASS
        );
        assertThat(profiled.decision().deterministicHardGateCount()).isZero();
        assertThat(profiled.provenance().profileHardGateApplied())
            .isEqualTo(expectedState == FloorEvaluationState.BREACHED);
        if (expectedState == FloorEvaluationState.BREACHED) {
            assertThat(profiled.provenance().decisionSources())
                .contains(DecisionPolicySource.PROFILE_HARD_GATE);
        }
    }

    @Test
    void blockingGroupFloorPropagatesToAuditVerdictAndBatch() {
        ScoreDecisionPolicySnapshot blockingPolicy = policy(
            List.of(new ScoreFloorRule(
                ScoreFloorScope.GROUP,
                List.of("QUALITY"),
                new BigDecimal("0.75"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                false,
                true
            )),
            "0"
        );
        UUID rowId = UUID.randomUUID();
        RowScoreSnapshot rowScore = customRowScore(
            "0.95",
            "0.74",
            "0.95",
            true
        );
        var row = aggregator.aggregateNumericEvaluatorRowWithPolicy(
            new RowInput(rowId, List.of(), Map.of(), false),
            rowScore,
            List.of(completed("CHECK_QUALITY", "0.95")),
            blockingPolicy
        );

        assertThat(row.decision().verdict()).isEqualTo(Verdict.BLOCK);
        assertThat(row.provenance().floorEvaluations())
            .singleElement()
            .satisfies(floor -> {
                assertThat(floor.scope()).isEqualTo(ScoreFloorScope.GROUP);
                assertThat(floor.hardGate()).isTrue();
                assertThat(floor.state()).isEqualTo(FloorEvaluationState.BREACHED);
            });

        var batch = aggregator.aggregateBatchWithPolicy(
            new BatchInput(
                List.of(new BatchRow(
                    rowId,
                    row.decision().softScore().total(),
                    row.decision().verdict(),
                    rowScore
                )),
                0,
                formula()
            ),
            blockingPolicy
        );
        assertThat(batch.decision().verdict()).isEqualTo(Verdict.BLOCK);
        assertThat(batch.decision().blockedRows()).isEqualTo(1);
        assertThat(batch.provenance().inheritedWorstRowVerdict())
            .isEqualTo(Verdict.BLOCK);
    }

    @Test
    void unavailableBlockingFloorFailsClosedToReviewWithoutProfileHardGate() {
        ScoreDecisionPolicySnapshot blockingPolicy = policy(
            List.of(new ScoreFloorRule(
                ScoreFloorScope.EVALUATOR,
                List.of("CHECK_QUALITY"),
                new BigDecimal("0.75"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                false,
                true
            )),
            "0"
        );

        var profiled = aggregator.aggregateUnavailableNumericEvaluatorRowWithPolicy(
            new RowInput(UUID.randomUUID(), List.of(), Map.of(), false),
            unavailableRowScore(),
            List.of(),
            blockingPolicy
        );

        assertThat(profiled.decision().verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(profiled.provenance().floorEvaluations())
            .singleElement()
            .satisfies(floor -> {
                assertThat(floor.hardGate()).isTrue();
                assertThat(floor.state())
                    .isEqualTo(FloorEvaluationState.UNAVAILABLE);
            });
        assertThat(profiled.provenance().profileHardGateApplied()).isFalse();
        assertThat(profiled.provenance().decisionSources())
            .contains(DecisionPolicySource.FLOOR_OBSERVATION_UNAVAILABLE)
            .doesNotContain(DecisionPolicySource.PROFILE_HARD_GATE);
    }

    @Test
    void advisoryResultDoesNotAffectVerdictWithoutExplicitFloor() {
        ScoreDecisionPolicySnapshot policy = policy(
            List.of(new ScoreFloorRule(
                ScoreFloorScope.EVALUATOR,
                List.of("CHECK_QUALITY"),
                new BigDecimal("0.75"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                false,
                true
            )),
            "0"
        );
        RowScoreSnapshot score = customRowScore(
            "0.9999", "0.9999", "0.9999", true
        );

        var profiled = aggregator.aggregateNumericEvaluatorRowWithPolicy(
            new RowInput(UUID.randomUUID(), List.of(), Map.of(), false),
            score,
            List.of(
                completed("CHECK_QUALITY", "0.9999"),
                completed("CHECK_ADVISORY", "0")
            ),
            policy
        );

        assertThat(profiled.decision().verdict()).isEqualTo(Verdict.PASS);
        assertThat(profiled.provenance().floorEvaluations())
            .extracting(value -> value.target())
            .containsExactly("CHECK_QUALITY");
    }

    @Test
    void excludedEvaluatorDoesNotTriggerItsDecisionFloor() {
        ScoreDecisionPolicySnapshot policy = policy(
            List.of(new ScoreFloorRule(
                ScoreFloorScope.EVALUATOR,
                List.of("CHECK_QUALITY"),
                new BigDecimal("0.75"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                false,
                true
            )),
            "0"
        );
        RowScoreSnapshot score = customRowScore(
            "0.9999",
            "0.9999",
            "0.10",
            true,
            false
        );

        var profiled = aggregator.aggregateNumericEvaluatorRowWithPolicy(
            new RowInput(UUID.randomUUID(), List.of(), Map.of(), false),
            score,
            List.of(completed("CHECK_QUALITY", "0.10")),
            policy
        );

        assertThat(profiled.decision().verdict()).isEqualTo(Verdict.PASS);
        assertThat(profiled.provenance().firedFloors()).isEmpty();
        assertThat(profiled.provenance().floorEvaluations())
            .singleElement()
            .satisfies(value -> {
                assertThat(value.state())
                    .isEqualTo(FloorEvaluationState.NOT_APPLICABLE);
                assertThat(value.observedScore()).isNull();
            });
    }

    @Test
    void semanticReviewHasDistinctCanonicalProvenanceFromIncompleteExecution() {
        RowScoreSnapshot score = rowScore(
            "1",
            "1",
            ScoreState.COMPLETE,
            CORE_CODES
        );
        List<EvaluatorResultEnvelope> results = CORE_CODES.stream()
            .map(code -> completed(code, "1"))
            .toList();

        var reviewOnly = aggregator.aggregateNumericEvaluatorRowWithPolicy(
            new RowInput(
                UUID.randomUUID(),
                List.of(),
                Map.of(),
                false,
                true
            ),
            score,
            results,
            migratedPolicy()
        );
        var reviewAndIncomplete =
            aggregator.aggregateNumericEvaluatorRowWithPolicy(
                new RowInput(
                    UUID.randomUUID(),
                    List.of(),
                    Map.of(),
                    true,
                    true
                ),
                score,
                results,
                migratedPolicy()
            );

        assertThat(reviewOnly.decision().verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(reviewOnly.provenance().semanticIncomplete()).isFalse();
        assertThat(reviewOnly.provenance().semanticReviewRequired()).isTrue();
        assertThat(reviewOnly.provenance().decisionSources())
            .contains(DecisionPolicySource.SEMANTIC_REVIEW_REQUIRED)
            .doesNotContain(DecisionPolicySource.SEMANTIC_INCOMPLETE);
        assertThat(reviewAndIncomplete.provenance().decisionSources())
            .contains(
                DecisionPolicySource.SEMANTIC_INCOMPLETE,
                DecisionPolicySource.SEMANTIC_REVIEW_REQUIRED
            );
    }

    @Test
    void typedRuntimeContractsRejectContradictoryPersistedPolicyFacts() {
        assertThatThrownBy(() -> new FloorEvaluation(
            ScoreFloorScope.EVALUATOR,
            "CHECK_QUALITY",
            stableId("CHECK_QUALITY"),
            new BigDecimal("0.75"),
            ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
            new BigDecimal("0.80"),
            ReviewAction.REVIEW,
            FloorEvaluationState.BREACHED,
            false,
            false
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("threshold operator");

        var profiled = aggregator.aggregateNumericEvaluatorRowWithPolicy(
            new RowInput(UUID.randomUUID(), List.of(), Map.of(), false),
            rowScore("0.9", "1", ScoreState.COMPLETE, CORE_CODES),
            CORE_CODES.stream().map(code -> completed(code, "1")).toList(),
            migratedPolicy()
        );
        RowDecisionProvenance valid = profiled.provenance();

        assertThatThrownBy(() -> new RowDecisionProvenance(
            valid.policySnapshotVersion(),
            valid.policyDigest(),
            valid.observedScore(),
            valid.scoreBandVerdict(),
            Verdict.REVIEW,
            false,
            valid.floorEvaluations(),
            valid.firedFloors(),
            valid.zoneEvaluations(),
            valid.decisionSources(),
            Verdict.REVIEW,
            false,
            false,
            false,
            null,
            0
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("policy verdict");

        RowDecision mismatchedDecision = new RowDecision(
            profiled.decision().rowId(),
            profiled.decision().softScore(),
            Verdict.WARN,
            null,
            false,
            0,
            valid.policySnapshotVersion(),
            HARD_GATE_POLICY_VERSION,
            valid
        );
        assertThatThrownBy(() -> new ProfiledRowDecision(
            mismatchedDecision,
            valid
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("profiled row decision");

        BatchInput batchInput = new BatchInput(
            List.of(new BatchRow(
                UUID.randomUUID(),
                new BigDecimal("90"),
                Verdict.PASS,
                rowScore(
                    "0.9",
                    "1",
                    ScoreState.COMPLETE,
                    List.of("CHECK_QUALITY")
                )
            )),
            0,
            formula()
        );
        var profiledBatch = aggregator.aggregateBatchWithPolicy(
            batchInput,
            migratedPolicy()
        );
        BatchDecisionProvenance batch = profiledBatch.provenance();
        BatchDecisionProvenance mismatchedBatch =
            new BatchDecisionProvenance(
                batch.policySnapshotVersion(),
                batch.policyDigest(),
                batch.observedScore(),
                batch.minimumScore(),
                Verdict.WARN,
                false,
                false,
                batch.belowMinimumActionApplied(),
                Verdict.WARN
            );
        assertThatThrownBy(() -> new ProfiledBatchDecision(
            profiledBatch.decision(),
            mismatchedBatch
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("profiled batch decision");
    }

    @ParameterizedTest(name = "batch minimum {0} -> {1}")
    @MethodSource("batchMinimumCases")
    void batchMinimumUsesFractionBoundaryAndNeverImprovesWorstRow(
        String scoreValue,
        Verdict rowVerdict,
        Verdict expected
    ) {
        RowScoreSnapshot score = rowScore(
            scoreValue,
            "1",
            ScoreState.COMPLETE,
            List.of("CHECK_QUALITY")
        );
        BatchInput input = new BatchInput(
            List.of(new BatchRow(
                UUID.randomUUID(),
                score.displayScore(),
                rowVerdict,
                score
            )),
            0,
            formula()
        );

        var profiled = aggregator.aggregateBatchWithPolicy(
            input,
            policy(List.of(), "0.80")
        );

        assertThat(profiled.decision().verdict()).isEqualTo(expected);
        assertThat(profiled.provenance().belowMinimumActionApplied())
            .isEqualTo(new BigDecimal(scoreValue).compareTo(
                new BigDecimal("0.80")
            ) < 0);
    }

    @Test
    void batchPolicyAppliesConfiguredActionsWithoutImprovingRows() {
        ScoreDecisionPolicySnapshot policy = policy(
            List.of(),
            "0.80",
            Verdict.WARN,
            Verdict.BLOCK,
            Verdict.BLOCK
        );

        var partial = aggregator.aggregateBatchWithPolicy(
            new BatchInput(
                List.of(new BatchRow(
                    UUID.randomUUID(),
                    new BigDecimal("90"),
                    Verdict.PASS,
                    rowScore("0.9", "1", ScoreState.COMPLETE,
                        List.of("CHECK_QUALITY"))
                )),
                1,
                formula()
            ),
            policy
        );
        assertThat(partial.decision().verdict()).isEqualTo(Verdict.WARN);
        assertThat(partial.provenance().partialFailureActionApplied()).isTrue();

        var incomplete = aggregator.aggregateBatchWithPolicy(
            new BatchInput(
                List.of(new BatchRow(
                    UUID.randomUUID(),
                    new BigDecimal("90"),
                    Verdict.PASS,
                    rowScore("0.9", "1", ScoreState.INCOMPLETE,
                        List.of("CHECK_QUALITY"))
                )),
                0,
                formula()
            ),
            policy
        );
        assertThat(incomplete.decision().verdict()).isEqualTo(Verdict.BLOCK);
        assertThat(incomplete.provenance().incompleteAuditActionApplied()).isTrue();

        var belowMinimum = aggregator.aggregateBatchWithPolicy(
            new BatchInput(
                List.of(new BatchRow(
                    UUID.randomUUID(),
                    new BigDecimal("79"),
                    Verdict.PASS,
                    rowScore("0.79", "1", ScoreState.COMPLETE,
                        List.of("CHECK_QUALITY"))
                )),
                0,
                formula()
            ),
            policy
        );
        assertThat(belowMinimum.decision().verdict()).isEqualTo(Verdict.BLOCK);
        assertThat(belowMinimum.provenance().belowMinimumActionApplied()).isTrue();

        var preservedWorstRow = aggregator.aggregateBatchWithPolicy(
            new BatchInput(
                List.of(new BatchRow(
                    UUID.randomUUID(),
                    new BigDecimal("90"),
                    Verdict.REVIEW,
                    rowScore("0.9", "1", ScoreState.COMPLETE,
                        List.of("CHECK_QUALITY"))
                )),
                1,
                formula()
            ),
            policy
        );
        assertThat(preservedWorstRow.decision().verdict())
            .isEqualTo(Verdict.REVIEW);
    }

    @Test
    void backendPreviewUsesTheProductionFormulaAndPolicyInterpreter() {
        List<EvaluatorResultEnvelope> results = List.of(
            completed("CHECK_QUALITY", "0.8")
        );
        ScoreDecisionPolicySnapshot policy = policy(List.of(), "0");

        var preview = PushProfileDecisionPolicyEvaluator.evaluatePreview(
            formula(),
            results,
            policy
        );

        assertThat(preview.scoreSnapshot().score())
            .isEqualByComparingTo("0.8");
        assertThat(preview.decisionPolicyOutcome().scoreBandVerdict())
            .isEqualTo(Verdict.PASS);
        assertThat(preview.decisionPolicyOutcome().policyDigest())
            .isEqualTo(POLICY_DIGEST);
    }

    @ParameterizedTest(name = "scenario non-score precedence: {0}")
    @MethodSource("scenarioSignalCases")
    void scenarioPreviewMatchesRuntimeNonScorePrecedence(
        String name,
        ScenarioSignals signals,
        Verdict expected,
        Verdict expectedPolicyVerdict
    ) {
        var result = scenarioEvaluator.evaluate(
            formula(),
            policy(List.of(), "0"),
            List.of(new ScenarioEvaluatorCell(
                "CHECK_QUALITY",
                stableId("CHECK_QUALITY"),
                ScenarioExecutionState.COMPLETED,
                BigDecimal.ONE
            )),
            signals
        );

        assertThat(result.rowDecision().decision().verdict())
            .as(name)
            .isEqualTo(expected);
        assertThat(result.rowDecision().provenance().policyVerdict())
            .isEqualTo(expectedPolicyVerdict);
        assertThat(result.rowDecision().decision()
            .deterministicHardGateCount())
            .isEqualTo(expected == Verdict.BLOCK ? 1 : 0);
    }

    @ParameterizedTest(name = "scenario execution {0}")
    @MethodSource("scenarioExecutionCases")
    void scenarioPreviewDistinguishesRealZeroNaAndFailuresWithoutLlmBlock(
        ScenarioExecutionState state,
        BigDecimal score,
        ScoreState expectedState,
        BigDecimal expectedScore
    ) {
        var result = scenarioEvaluator.evaluate(
            formula(),
            policy(List.of(), "0"),
            List.of(new ScenarioEvaluatorCell(
                "CHECK_QUALITY",
                stableId("CHECK_QUALITY"),
                state,
                score
            )),
            ScenarioSignals.none()
        );

        assertThat(result.scoreSnapshot().state()).isEqualTo(expectedState);
        assertThat(result.scoreSnapshot().score()).isEqualTo(expectedScore);
        assertThat(result.rowDecision().decision().verdict())
            .isEqualTo(Verdict.REVIEW);
        assertThat(result.rowDecision().decision()
            .deterministicHardGateCount()).isZero();
        assertThat(result.rowDecision().provenance().policyVerdict())
            .isEqualTo(Verdict.REVIEW);
    }

    @Test
    void fullyNotApplicableGroupSkipsItsFloorButStillCannotPassNoScore() {
        ScoreDecisionPolicySnapshot groupFloorPolicy = policy(
            List.of(new ScoreFloorRule(
                ScoreFloorScope.GROUP,
                List.of("QUALITY"),
                new BigDecimal("0.75"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                false,
                false
            )),
            "0"
        );

        var result = scenarioEvaluator.evaluate(
            formula(),
            groupFloorPolicy,
            List.of(new ScenarioEvaluatorCell(
                "CHECK_QUALITY",
                stableId("CHECK_QUALITY"),
                ScenarioExecutionState.NOT_APPLICABLE,
                null
            )),
            ScenarioSignals.none()
        );

        assertThat(result.scoreSnapshot().groups())
            .singleElement()
            .satisfies(group -> {
                assertThat(group.score()).isNull();
                assertThat(group.applicableWeight()).isEqualByComparingTo("0");
            });
        assertThat(result.rowDecision().provenance().floorEvaluations())
            .singleElement()
            .satisfies(floor -> assertThat(floor.state())
                .isEqualTo(FloorEvaluationState.NOT_APPLICABLE));
        assertThat(result.rowDecision().decision().verdict())
            .isEqualTo(Verdict.REVIEW);
    }

    @Test
    void nonScoringCheckDoesNotAffectVerdictUntilBlockingIsEnabled() {
        ScoreDecisionPolicySnapshot policy = policy(
            List.of(new ScoreFloorRule(
                ScoreFloorScope.EVALUATOR,
                List.of("CHECK_ADVISORY"),
                new BigDecimal("0.50"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                true,
                false
            )),
            "0"
        );

        var result = scenarioEvaluator.evaluate(
            formula(),
            policy,
            List.of(
                new ScenarioEvaluatorCell(
                    "CHECK_QUALITY",
                    stableId("CHECK_QUALITY"),
                    ScenarioExecutionState.COMPLETED,
                    BigDecimal.ONE
                ),
                new ScenarioEvaluatorCell(
                    "CHECK_ADVISORY",
                    stableId("CHECK_ADVISORY"),
                    ScenarioExecutionState.COMPLETED,
                    BigDecimal.ZERO
                )
            ),
            ScenarioSignals.none()
        );

        assertThat(result.rowDecision().decision().verdict())
            .isEqualTo(Verdict.PASS);
        assertThat(result.rowDecision().provenance().floorEvaluations())
            .isEmpty();
    }

    @Test
    void nonScoringCheckBlocksTheVerdictWhenBlockingIsEnabled() {
        ScoreDecisionPolicySnapshot policy = policy(
            List.of(new ScoreFloorRule(
                ScoreFloorScope.EVALUATOR,
                List.of("CHECK_ADVISORY"),
                new BigDecimal("0.50"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                true,
                true
            )),
            "0"
        );

        var result = scenarioEvaluator.evaluate(
            formula(),
            policy,
            List.of(
                new ScenarioEvaluatorCell(
                    "CHECK_QUALITY",
                    stableId("CHECK_QUALITY"),
                    ScenarioExecutionState.COMPLETED,
                    BigDecimal.ONE
                ),
                new ScenarioEvaluatorCell(
                    "CHECK_ADVISORY",
                    stableId("CHECK_ADVISORY"),
                    ScenarioExecutionState.COMPLETED,
                    BigDecimal.ZERO
                )
            ),
            ScenarioSignals.none()
        );

        assertThat(result.rowDecision().decision().verdict())
            .isEqualTo(Verdict.BLOCK);
        assertThat(result.rowDecision().provenance().floorEvaluations())
            .singleElement()
            .satisfies(floor -> {
                assertThat(floor.advisory()).isTrue();
                assertThat(floor.hardGate()).isTrue();
                assertThat(floor.state()).isEqualTo(
                    FloorEvaluationState.BREACHED
                );
            });
    }

    @ParameterizedTest(name = "non-scoring blocking rule {0} -> {1}")
    @MethodSource("nonScoringHardGateExecutionCases")
    void nonScoringHardGateExcludesNaAndFailsClosed(
        ScenarioExecutionState nonScoringState,
        Verdict expected,
        FloorEvaluationState expectedFloorState
    ) {
        ScoreDecisionPolicySnapshot nonScoringHardGatePolicy = policy(
            List.of(new ScoreFloorRule(
                ScoreFloorScope.EVALUATOR,
                List.of("CHECK_ADVISORY"),
                new BigDecimal("0.50"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                true,
                true
            )),
            "0"
        );

        var result = scenarioEvaluator.evaluate(
            formula(),
            nonScoringHardGatePolicy,
            List.of(
                new ScenarioEvaluatorCell(
                    "CHECK_QUALITY",
                    stableId("CHECK_QUALITY"),
                    ScenarioExecutionState.COMPLETED,
                    BigDecimal.ONE
                ),
                new ScenarioEvaluatorCell(
                    "CHECK_ADVISORY",
                    stableId("CHECK_ADVISORY"),
                    nonScoringState,
                    null
                )
            ),
            ScenarioSignals.none()
        );

        assertThat(result.scoreSnapshot().score()).isEqualByComparingTo("1");
        assertThat(result.rowDecision().decision().verdict())
            .isEqualTo(expected);
        assertThat(result.rowDecision().provenance().floorEvaluations())
            .singleElement()
            .satisfies(floor -> {
                assertThat(floor.advisory()).isTrue();
                assertThat(floor.evaluatorVersionId())
                    .isEqualTo(stableId("CHECK_ADVISORY"));
                assertThat(floor.state()).isEqualTo(expectedFloorState);
            });
    }

    @Test
    void unavailableScoringTargetKeepsNonAdvisoryLineage() {
        ScoreDecisionPolicySnapshot floorPolicy = policy(
            List.of(new ScoreFloorRule(
                ScoreFloorScope.EVALUATOR,
                List.of("CHECK_SECONDARY"),
                new BigDecimal("0.50"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                true,
                false
            )),
            "0"
        );

        var result = scenarioEvaluator.evaluate(
            twoEvaluatorFormula(),
            floorPolicy,
            List.of(
                new ScenarioEvaluatorCell(
                    "CHECK_QUALITY",
                    stableId("CHECK_QUALITY"),
                    ScenarioExecutionState.COMPLETED,
                    BigDecimal.ONE
                ),
                new ScenarioEvaluatorCell(
                    "CHECK_SECONDARY",
                    stableId("CHECK_SECONDARY"),
                    ScenarioExecutionState.TIMED_OUT,
                    null
                )
            ),
            ScenarioSignals.none()
        );

        assertThat(result.scoreSnapshot().score()).isEqualByComparingTo("1");
        assertThat(result.scoreSnapshot().state())
            .isEqualTo(ScoreState.INCOMPLETE);
        assertThat(result.rowDecision().decision().verdict())
            .isEqualTo(Verdict.REVIEW);
        assertThat(result.rowDecision().provenance().floorEvaluations())
            .singleElement()
            .satisfies(floor -> {
                assertThat(floor.state())
                    .isEqualTo(FloorEvaluationState.UNAVAILABLE);
                assertThat(floor.advisory()).isFalse();
                assertThat(floor.evaluatorVersionId())
                    .isEqualTo(stableId("CHECK_SECONDARY"));
            });
    }

    private static Stream<Arguments> legacyRowCases() {
        return Stream.of(
            rowCase("zero", "0", "1", ScoreState.COMPLETE,
                List.of(), false, Verdict.REVIEW),
            rowCase("below review", "0.6499", "1", ScoreState.COMPLETE,
                List.of(), false, Verdict.REVIEW),
            rowCase("review microzone below legacy rounding", "0.649994",
                "1", ScoreState.COMPLETE, List.of(), false,
                Verdict.REVIEW),
            rowCase("review microzone at legacy rounding", "0.649995",
                "1", ScoreState.COMPLETE, List.of(), false,
                Verdict.WARN),
            rowCase("review boundary", "0.65", "1", ScoreState.COMPLETE,
                List.of(), false, Verdict.WARN),
            rowCase("below pass", "0.7999", "1", ScoreState.COMPLETE,
                List.of(), false, Verdict.WARN),
            rowCase("pass microzone below legacy rounding", "0.799994",
                "1", ScoreState.COMPLETE, List.of(), false,
                Verdict.WARN),
            rowCase("pass microzone at legacy rounding", "0.799995",
                "1", ScoreState.COMPLETE, List.of(), false,
                Verdict.PASS),
            rowCase("pass boundary", "0.80", "1", ScoreState.COMPLETE,
                List.of(), false, Verdict.PASS),
            rowCase("one", "1", "1", ScoreState.COMPLETE,
                List.of(), false, Verdict.PASS),
            rowCase("low severity", "1", "1", ScoreState.COMPLETE,
                List.of(finding(Severity.LOW, false, false)), false,
                Verdict.WARN),
            rowCase("medium severity", "1", "1", ScoreState.COMPLETE,
                List.of(finding(Severity.MEDIUM, false, false)), false,
                Verdict.WARN),
            rowCase("high severity", "1", "1", ScoreState.COMPLETE,
                List.of(finding(Severity.HIGH, false, false)), false,
                Verdict.REVIEW),
            rowCase("human review", "1", "1", ScoreState.COMPLETE,
                List.of(finding(Severity.INFO, false, true)), false,
                Verdict.REVIEW),
            rowCase("semantic incomplete", "1", "1", ScoreState.COMPLETE,
                List.of(), true, Verdict.REVIEW),
            rowCase("formula incomplete", "1", "1", ScoreState.INCOMPLETE,
                List.of(), false, Verdict.REVIEW),
            rowCase("core floor breach", "1", "0.7499",
                ScoreState.COMPLETE, List.of(), false, Verdict.REVIEW),
            rowCase("core floor remains raw below boundary", "1",
                "0.7499", ScoreState.COMPLETE, List.of(), false,
                Verdict.REVIEW),
            rowCase("core floor boundary", "1", "0.75",
                ScoreState.COMPLETE, List.of(), false, Verdict.PASS),
            rowCase("deterministic hard gate", "0.9999", "1",
                ScoreState.COMPLETE,
                List.of(finding(Severity.CRITICAL, true, false)),
                false, Verdict.BLOCK)
        );
    }

    private static Arguments rowCase(
        String name,
        String score,
        String coreScore,
        ScoreState state,
        List<RuleFinding> findings,
        boolean semanticIncomplete,
        Verdict expected
    ) {
        return Arguments.of(
            name,
            score,
            coreScore,
            state,
            findings,
            semanticIncomplete,
            expected
        );
    }

    private static Stream<Arguments> legacyBatchCases() {
        return Stream.of(
            Arguments.of("pass", Verdict.PASS, 0,
                ScoreState.COMPLETE, Verdict.PASS),
            Arguments.of("worst warn", Verdict.WARN, 0,
                ScoreState.COMPLETE, Verdict.WARN),
            Arguments.of("worst review", Verdict.REVIEW, 0,
                ScoreState.COMPLETE, Verdict.REVIEW),
            Arguments.of("worst block", Verdict.BLOCK, 0,
                ScoreState.COMPLETE, Verdict.BLOCK),
            Arguments.of("partial failure", Verdict.PASS, 1,
                ScoreState.COMPLETE, Verdict.REVIEW),
            Arguments.of("incomplete audit", Verdict.PASS, 0,
                ScoreState.INCOMPLETE, Verdict.REVIEW),
            Arguments.of("unavailable audit", Verdict.PASS, 0,
                ScoreState.UNAVAILABLE, Verdict.REVIEW)
        );
    }

    private static Stream<Arguments> batchMinimumCases() {
        return Stream.of(
            Arguments.of("0.799999", Verdict.PASS, Verdict.REVIEW),
            Arguments.of("0.80", Verdict.PASS, Verdict.PASS),
            Arguments.of("1", Verdict.WARN, Verdict.WARN)
        );
    }

    private static Stream<Arguments> scenarioSignalCases() {
        return Stream.of(
            Arguments.of(
                "none",
                ScenarioSignals.none(),
                Verdict.PASS,
                Verdict.PASS
            ),
            Arguments.of(
                "medium",
                new ScenarioSignals(false, false, Severity.MEDIUM, false),
                Verdict.WARN,
                Verdict.PASS
            ),
            Arguments.of(
                "high",
                new ScenarioSignals(false, false, Severity.HIGH, false),
                Verdict.REVIEW,
                Verdict.PASS
            ),
            Arguments.of(
                "human review",
                new ScenarioSignals(false, true, null, false),
                Verdict.REVIEW,
                Verdict.PASS
            ),
            Arguments.of(
                "semantic incomplete",
                new ScenarioSignals(true, false, null, false),
                Verdict.REVIEW,
                Verdict.PASS
            ),
            Arguments.of(
                "deterministic hard gate",
                new ScenarioSignals(false, false, Severity.CRITICAL, true),
                Verdict.BLOCK,
                Verdict.PASS
            )
        );
    }

    private static Stream<Arguments> scenarioExecutionCases() {
        return Stream.of(
            Arguments.of(
                ScenarioExecutionState.COMPLETED,
                BigDecimal.ZERO,
                ScoreState.COMPLETE,
                BigDecimal.ZERO
            ),
            Arguments.of(
                ScenarioExecutionState.NOT_APPLICABLE,
                null,
                ScoreState.UNAVAILABLE,
                null
            ),
            Arguments.of(
                ScenarioExecutionState.NOT_CALLED,
                null,
                ScoreState.UNAVAILABLE,
                null
            ),
            Arguments.of(
                ScenarioExecutionState.TIMED_OUT,
                null,
                ScoreState.UNAVAILABLE,
                null
            ),
            Arguments.of(
                ScenarioExecutionState.MODEL_ERROR,
                null,
                ScoreState.UNAVAILABLE,
                null
            ),
            Arguments.of(
                ScenarioExecutionState.INVALID_RESPONSE,
                null,
                ScoreState.UNAVAILABLE,
                null
            )
        );
    }

    private static Stream<Arguments> nonScoringHardGateExecutionCases() {
        return Stream.of(
            Arguments.of(
                ScenarioExecutionState.NOT_APPLICABLE,
                Verdict.PASS,
                FloorEvaluationState.NOT_APPLICABLE
            ),
            Arguments.of(
                ScenarioExecutionState.TIMED_OUT,
                Verdict.REVIEW,
                FloorEvaluationState.UNAVAILABLE
            ),
            Arguments.of(
                ScenarioExecutionState.INVALID_RESPONSE,
                Verdict.REVIEW,
                FloorEvaluationState.UNAVAILABLE
            )
        );
    }

    private static ScoreDecisionPolicySnapshot migratedPolicy() {
        return new ScoreDecisionPolicySnapshot(
            DECISION_POLICY_SNAPSHOT_VERSION,
            migratedCurrentBehaviorDecisionPolicy(),
            POLICY_DIGEST
        );
    }

    private static ScoreDecisionPolicySnapshot policy(
        List<ScoreFloorRule> floors,
        String batchMinimum
    ) {
        return policy(
            floors,
            batchMinimum,
            Verdict.REVIEW,
            Verdict.REVIEW,
            Verdict.REVIEW
        );
    }

    private static ScoreDecisionPolicySnapshot policy(
        List<ScoreFloorRule> floors,
        String batchMinimum,
        Verdict partialFailureAction,
        Verdict incompleteAuditAction,
        Verdict belowMinimumAction
    ) {
        return new ScoreDecisionPolicySnapshot(
            DECISION_POLICY_SNAPSHOT_VERSION,
            new ScoreDecisionPolicy(
                DECISION_POLICY_SCHEMA_VERSION,
                List.of(
                    new RowVerdictBand(
                        ScoreDecisionVerdict.REVIEW,
                        BigDecimal.ZERO,
                        new BigDecimal("0.65"),
                        null
                    ),
                    new RowVerdictBand(
                        ScoreDecisionVerdict.WARN,
                        new BigDecimal("0.65"),
                        new BigDecimal("0.80"),
                        null
                    ),
                    new RowVerdictBand(
                        ScoreDecisionVerdict.PASS,
                        new BigDecimal("0.80"),
                        null,
                        BigDecimal.ONE
                    )
                ),
                floors,
                ReviewAction.REVIEW,
                new BatchDecisionPolicy(
                    true,
                    partialFailureAction,
                    incompleteAuditAction,
                    new BigDecimal(batchMinimum),
                    belowMinimumAction
                ),
                HARD_GATE_POLICY_VERSION,
                List.of()
            ),
            POLICY_DIGEST
        );
    }

    private static RowScoreSnapshot rowScore(
        String scoreValue,
        String evaluatorScore,
        ScoreState state,
        List<String> evaluatorCodes
    ) {
        BigDecimal score = new BigDecimal(scoreValue);
        BigDecimal raw = new BigDecimal(evaluatorScore);
        List<EvaluatorContribution> contributions = evaluatorCodes.stream()
            .map(code -> contribution(code, raw))
            .toList();
        return new RowScoreSnapshot(
            ROW_SCORE_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            FORMULA_DIGEST,
            state,
            score,
            state == ScoreState.COMPLETE
                ? BigDecimal.ONE
                : new BigDecimal("0.5"),
            BigDecimal.ONE,
            BigDecimal.ONE,
            state == ScoreState.COMPLETE
                ? BigDecimal.ONE
                : new BigDecimal("0.5"),
            state == ScoreState.COMPLETE
                ? BigDecimal.ZERO
                : new BigDecimal("0.5"),
            BigDecimal.ZERO,
            BigDecimal.ONE,
            score.multiply(BigDecimal.valueOf(100)),
            state == ScoreState.COMPLETE ? "GOOD" : null,
            List.of(new GroupScore(
                "QUALITY",
                100,
                score,
                state == ScoreState.COMPLETE
                    ? BigDecimal.ONE
                    : new BigDecimal("0.5"),
                BigDecimal.ONE,
                state == ScoreState.COMPLETE
                    ? BigDecimal.ONE
                    : new BigDecimal("0.5"),
                state == ScoreState.COMPLETE
                    ? BigDecimal.ZERO
                    : new BigDecimal("0.5"),
                BigDecimal.ZERO
            )),
            contributions,
            Map.of()
        );
    }

    private static RowScoreSnapshot customRowScore(
        String total,
        String group,
        String evaluator,
        boolean applicable
    ) {
        return customRowScore(total, group, evaluator, applicable, true);
    }

    private static RowScoreSnapshot customRowScore(
        String total,
        String group,
        String evaluator,
        boolean applicable,
        boolean participatesInCalculation
    ) {
        BigDecimal totalScore = new BigDecimal(total);
        BigDecimal groupScore = new BigDecimal(group);
        return new RowScoreSnapshot(
            ROW_SCORE_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            FORMULA_DIGEST,
            ScoreState.COMPLETE,
            totalScore,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ONE,
            totalScore.multiply(BigDecimal.valueOf(100)),
            "GOOD",
            List.of(new GroupScore(
                "QUALITY", 100, groupScore, BigDecimal.ONE,
                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ZERO,
                BigDecimal.ZERO
            )),
             List.of(applicable
                 ? contribution(
                    "CHECK_QUALITY",
                    new BigDecimal(evaluator),
                    participatesInCalculation
                )
                 : notApplicableContribution("CHECK_QUALITY")),
             Map.of()
         );
    }

    private static RowScoreSnapshot unavailableRowScore() {
        return new RowScoreSnapshot(
            ROW_SCORE_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            FORMULA_DIGEST,
            ScoreState.UNAVAILABLE,
            null,
            BigDecimal.ZERO,
            BigDecimal.ONE,
            BigDecimal.ONE,
            BigDecimal.ZERO,
            BigDecimal.ONE,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            null,
            null,
            List.of(new GroupScore(
                "QUALITY", 100, null, BigDecimal.ZERO,
                BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE,
                BigDecimal.ZERO
            )),
             List.of(),
             Map.of()
         );
    }

    private static EvaluatorContribution contribution(
        String code,
        BigDecimal raw
    ) {
        return contribution(code, raw, true);
    }

    private static EvaluatorContribution contribution(
        String code,
        BigDecimal raw,
        boolean participatesInCalculation
    ) {
        return new EvaluatorContribution(
            code,
            stableId(code),
            "QUALITY",
            EvaluatorApplicability.APPLICABLE,
            EvaluatorExecutionStatus.COMPLETED,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            raw,
            BigDecimal.ZERO,
            participatesInCalculation
        );
    }

    private static Stream<Arguments> thresholdOperatorCases() {
        return Stream.of(
            Arguments.of(
                ScoreThresholdOperator.EQUAL,
                "0.75",
                FloorEvaluationState.SATISFIED
            ),
            Arguments.of(
                ScoreThresholdOperator.EQUAL,
                "0.74",
                FloorEvaluationState.BREACHED
            ),
            Arguments.of(
                ScoreThresholdOperator.GREATER_THAN,
                "0.75",
                FloorEvaluationState.BREACHED
            ),
            Arguments.of(
                ScoreThresholdOperator.GREATER_THAN,
                "0.7501",
                FloorEvaluationState.SATISFIED
            ),
            Arguments.of(
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                "0.75",
                FloorEvaluationState.SATISFIED
            ),
            Arguments.of(
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                "0.7499",
                FloorEvaluationState.BREACHED
            ),
            Arguments.of(
                ScoreThresholdOperator.LESS_THAN,
                "0.75",
                FloorEvaluationState.BREACHED
            ),
            Arguments.of(
                ScoreThresholdOperator.LESS_THAN,
                "0.7499",
                FloorEvaluationState.SATISFIED
            ),
            Arguments.of(
                ScoreThresholdOperator.LESS_THAN_OR_EQUAL,
                "0.75",
                FloorEvaluationState.SATISFIED
            ),
            Arguments.of(
                ScoreThresholdOperator.LESS_THAN_OR_EQUAL,
                "0.7501",
                FloorEvaluationState.BREACHED
            )
        );
    }

    private static EvaluatorContribution notApplicableContribution(
        String code
    ) {
        return new EvaluatorContribution(
            code,
            stableId(code),
            "QUALITY",
            EvaluatorApplicability.NOT_APPLICABLE,
            EvaluatorExecutionStatus.NOT_CALLED,
            BigDecimal.ZERO,
            null,
            null,
            null,
            true
        );
    }

    private static EvaluatorResultEnvelope completed(
        String code,
        String rawScore
    ) {
        BigDecimal raw = new BigDecimal(rawScore);
        return new EvaluatorResultEnvelope(
            code,
            stableId(code),
            2,
            "a".repeat(64),
            "QUALITY",
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            EvaluatorResultStatus.COMPLETED,
            true,
            EvaluatorResultEnvelope.NUMERIC_RESULT_SCHEMA_VERSION,
            null,
            "EVALUATOR_SCORE_AVAILABLE",
            raw.multiply(BigDecimal.valueOf(100)),
            null,
            null,
            "DECISION_ELIGIBLE",
            raw,
            "Score reason",
            List.of(),
            "push-evaluator-score-scale-v1",
            EvaluatorApplicability.APPLICABLE,
            EvaluatorExecutionStatus.COMPLETED,
            null,
            null,
            null,
            null
        );
    }

    private static ScoreFormulaSnapshot formula() {
        return new ScoreFormulaSnapshot(
            FORMULA_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            new ScoreFormulaDefinition(
                FORMULA_SCHEMA_VERSION,
                Reducer.WEIGHTED_MEAN,
                List.of(new ScoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true, true)),
                List.of(new EvaluatorWeight(
                    "CHECK_QUALITY",
                    stableId("CHECK_QUALITY"),
                    "QUALITY",
                    100,
                    EvaluatorAggregation.AVERAGE,
                    true,
                    true
                )),
                MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
                new BigDecimal("0.75"),
                List.of(new DisplayBand(
                    "GOOD",
                    "Good",
                    BigDecimal.ZERO,
                    BigDecimal.ONE,
                    "quality-good"
                )),
                new RoundingPolicy(DisplayRoundingMode.HALF_UP, 3),
                List.of()
            ),
            FORMULA_DIGEST
        );
    }

    private static ScoreFormulaSnapshot twoEvaluatorFormula() {
        return new ScoreFormulaSnapshot(
            FORMULA_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            new ScoreFormulaDefinition(
                FORMULA_SCHEMA_VERSION,
                Reducer.WEIGHTED_MEAN,
                List.of(new ScoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true, true)),
                List.of(
                    new EvaluatorWeight(
                        "CHECK_QUALITY",
                        stableId("CHECK_QUALITY"),
                        "QUALITY",
                        50,
                        EvaluatorAggregation.AVERAGE,
                        true,
                        true
                    ),
                    new EvaluatorWeight(
                        "CHECK_SECONDARY",
                        stableId("CHECK_SECONDARY"),
                        "QUALITY",
                        50,
                        EvaluatorAggregation.AVERAGE,
                        true,
                        true
                    )
                ),
                MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
                new BigDecimal("0.75"),
                List.of(new DisplayBand(
                    "GOOD",
                    "Good",
                    BigDecimal.ZERO,
                    BigDecimal.ONE,
                    "quality-good"
                )),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 3),
            List.of()
        ),
            FORMULA_DIGEST
        );
    }

    private static RuleFinding finding(
        Severity severity,
        boolean hardGate,
        boolean humanReview
    ) {
        return new RuleFinding(
            "TEST_FINDING",
            "test-rule-v1",
            severity,
            hardGate,
            humanReview,
            List.of(new RuleEvidence(
                ContentField.ROW,
                0,
                0,
                "b".repeat(64)
            )),
            Map.of()
        );
    }

    private static UUID stableId(String code) {
        return UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8));
    }
}
