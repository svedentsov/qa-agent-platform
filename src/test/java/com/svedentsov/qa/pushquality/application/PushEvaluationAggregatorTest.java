package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.integration.platform.scoring.PushSoftScoringAdapter;

import com.svedentsov.qa.agentops.domain.scoring.service.HardGateEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricAggregationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluationAggregatorTest {

    private PushEvaluationAggregator aggregator;

    @BeforeEach
    void setUp() {
        MetricThresholdEvaluator thresholdEvaluator = new MetricThresholdEvaluator();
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
        aggregator = new PushEvaluationAggregator(new PushSoftScoringAdapter(engine));
    }

    @Test
    void hardGateFindingWithoutEvidenceIsRejectedAtTheDomainBoundary() {
        assertThatThrownBy(() -> new RuleFinding(
                "TEST_HARD_GATE",
                "test-hard-gate-v1",
                Severity.CRITICAL,
                true,
                false,
                List.of(),
                Map.of()
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("requires exact evidence");
    }

    @Test
    void computesVersionedWeightedScoreAndAllFourRowVerdicts() {
        UUID rowId = UUID.randomUUID();

        var pass = aggregator.aggregateRow(input(rowId, List.of(), scores(100)));
        var warningByScore = aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(),
                scores(79)
        ));
        var warningByFinding = aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(finding(Severity.MEDIUM, false, false)),
                scores(100)
        ));
        var review = aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(finding(Severity.HIGH, false, true)),
                scores(100)
        ));

        assertThat(pass.softScore().total()).isEqualByComparingTo("100.000");
        assertThat(pass.verdict()).isEqualTo(Verdict.PASS);
        assertThat(warningByScore.softScore().total()).isEqualByComparingTo("79.000");
        assertThat(warningByScore.verdict()).isEqualTo(Verdict.WARN);
        assertThat(warningByFinding.verdict()).isEqualTo(Verdict.WARN);
        assertThat(review.verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(review.requiresHumanReview()).isTrue();
    }

    @Test
    void deterministicCriticalHardGateBlocksEvenWithPerfectScore() {
        var blocked = aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(finding(Severity.CRITICAL, true, false)),
                scores(100)
        ));

        assertThat(blocked.softScore().total()).isEqualByComparingTo("100.000");
        assertThat(blocked.verdict()).isEqualTo(Verdict.BLOCK);
        assertThat(blocked.deterministicHardGateCount()).isEqualTo(1);
    }

    @Test
    void rejectsHardGateWithoutCriticalSeverity() {
        assertThatThrownBy(() -> aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(finding(Severity.HIGH, true, false)),
                scores(100)
        )))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CRITICAL");

        assertThatThrownBy(() -> aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(finding(Severity.CRITICAL, false, false)),
                scores(100)
        )))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CRITICAL");
    }

    @Test
    void worstRowWinsAndAverageScoreCannotOverrideBatchBlock() {
        var pass = aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(),
                scores(100)
        ));
        var block = aggregator.aggregateRow(input(
                UUID.randomUUID(),
                List.of(finding(Severity.CRITICAL, true, false)),
                scores(100)
        ));

        var batch = aggregator.aggregateBatch(new BatchInput(
                List.of(
                        new BatchRow(
                                pass.rowId(),
                                pass.softScore().total(),
                                pass.verdict()
                        ),
                        new BatchRow(
                                block.rowId(),
                                block.softScore().total(),
                                block.verdict()
                        )
                ),
                0
        ));

        assertThat(batch.totalScore()).isEqualByComparingTo("100.000");
        assertThat(batch.verdict()).isEqualTo(Verdict.BLOCK);
        assertThat(batch.blockedRows()).isEqualTo(1);
    }

    @Test
    void partialCoverageCannotBeBetterThanReview() {
        var batch = aggregator.aggregateBatch(new BatchInput(
                List.of(new BatchRow(
                        UUID.randomUUID(),
                        BigDecimal.valueOf(100),
                        Verdict.PASS
                )),
                1
        ));

        assertThat(batch.verdict()).isEqualTo(Verdict.REVIEW);
    }

    @Test
    void rejectsRowsWithUncalculatedSoftDimensions() {
        assertThatThrownBy(() -> aggregator.aggregateRow(new RowInput(
                UUID.randomUUID(),
                List.of(),
                Map.of(),
                true
        )))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("all Push Quality soft dimensions");
    }

    @Test
    void commonPolicyUsesOpenCodesAndReweightsUnavailableEvaluators() {
        ProfileScorePolicy policy = policy(
                70,
                "CHECK_CLARITY",
                "CHECK_BREVITY",
                "CHECK_BRAND"
        );
        List<EvaluatorResultEnvelope> evaluations = List.of(
                completed("CHECK_CLARITY", 20),
                completed("CHECK_BREVITY", 100),
                unavailable("CHECK_BRAND")
        );

        var decision = aggregator.aggregateEvaluatorRow(
                evaluatorInput(),
                evaluations,
                policy
        );

        assertThat(policy.weights()).containsExactlyInAnyOrderEntriesOf(
                Map.of(
                        "CHECK_CLARITY", 1,
                        "CHECK_BREVITY", 1,
                        "CHECK_BRAND", 1
                )
        );
        assertThat(decision.softScore().total())
                .isEqualByComparingTo("60.000");
        assertThat(decision.softScore().dimensions())
                .containsOnlyKeys("check_clarity", "check_brevity");
        assertThat(decision.softScore().definitionVersion()).isEqualTo(
                PushEvaluationAggregationContracts.EVALUATOR_SCORE_DEFINITION_VERSION
        );
        assertThat(decision.verdict()).isEqualTo(Verdict.REVIEW);
    }

    @Test
    void savedRowThresholdChangesVerdictForTheSameEvaluatorResults() {
        List<EvaluatorResultEnvelope> evaluations = List.of(
                completed("CHECK_CLARITY", 75),
                completed("CHECK_BREVITY", 75)
        );

        var lowerThreshold = aggregator.aggregateEvaluatorRow(
                evaluatorInput(),
                evaluations,
                policy(70, "CHECK_CLARITY", "CHECK_BREVITY")
        );
        var higherThreshold = aggregator.aggregateEvaluatorRow(
                evaluatorInput(),
                evaluations,
                policy(80, "CHECK_CLARITY", "CHECK_BREVITY")
        );

        assertThat(lowerThreshold.softScore().total())
                .isEqualByComparingTo(higherThreshold.softScore().total());
        assertThat(lowerThreshold.verdict()).isEqualTo(Verdict.PASS);
        assertThat(higherThreshold.verdict()).isEqualTo(Verdict.REVIEW);
    }

    @ParameterizedTest(name = "scores {0} produce {1} at a zero profile threshold")
    @MethodSource("zeroThresholdScoreCases")
    void zeroProfileThresholdCannotTurnViolationIntoPass(
            List<EvaluatorResultEnvelope> evaluations,
            Verdict expectedVerdict,
            String expectedScore
    ) {
        var decision = aggregator.aggregateEvaluatorRow(
                evaluatorInput(),
                evaluations,
                policy(0, "CHECK_CLARITY", "CHECK_BRAND")
        );

        assertThat(decision.softScore().total())
                .isEqualByComparingTo(expectedScore);
        assertThat(decision.verdict()).isEqualTo(expectedVerdict);
        assertThat(decision.requiresHumanReview())
                .isEqualTo(expectedVerdict == Verdict.REVIEW);
    }

    @Test
    void evaluatorRowsWithoutSavedPolicyKeepPlatformDefaultThresholds() {
        var decision = aggregator.aggregateEvaluatorRow(
                evaluatorInput(),
                List.of(completed("CHECK_CLARITY", 75))
        );

        assertThat(decision.softScore().total())
                .isEqualByComparingTo("75.000");
        assertThat(decision.verdict()).isEqualTo(Verdict.WARN);
    }

    @Test
    void abstainedAndUnavailableEvaluatorsCannotSilentlyPass() {
        ProfileScorePolicy policy = policy(
                90,
                "CHECK_CLARITY",
                "CHECK_BRAND",
                "CHECK_CONTEXT"
        );
        List<EvaluatorResultEnvelope> evaluations = List.of(
                completed("CHECK_CLARITY", 100),
                abstained("CHECK_BRAND"),
                unavailable("CHECK_CONTEXT")
        );

        var decision = aggregator.aggregateEvaluatorRow(
                evaluatorInput(),
                evaluations,
                policy
        );

        assertThat(decision.softScore().total())
                .isEqualByComparingTo("100.000");
        assertThat(decision.softScore().dimensions())
                .containsOnlyKeys("check_clarity");
        assertThat(decision.verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(decision.requiresHumanReview()).isTrue();
    }

    @ParameterizedTest(name = "applicable evaluator status {0} requires review")
    @MethodSource("applicableFailureStatuses")
    void applicableFailureStatusesCannotSilentlyPass(
            EvaluatorResultStatus status
    ) {
        EvaluatorResultEnvelope incomplete = switch (status) {
            case ABSTAINED -> abstained("CHECK_CONTEXT");
            case UNAVAILABLE -> unavailable("CHECK_CONTEXT");
            case FAILED -> failed("CHECK_CONTEXT");
            default -> throw new IllegalArgumentException(
                    "test case is not an applicable failure status"
            );
        };

        var decision = aggregator.aggregateEvaluatorRow(
                evaluatorInput(),
                List.of(completed("CHECK_CLARITY", 100), incomplete),
                policy(0, "CHECK_CLARITY", "CHECK_CONTEXT")
        );

        assertThat(decision.softScore().total())
                .isEqualByComparingTo("100.000");
        assertThat(decision.verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(decision.requiresHumanReview()).isTrue();
    }

    @Test
    void skippedNotApplicableEvaluatorDoesNotDegradeCompletedScore() {
        var decision = aggregator.aggregateEvaluatorRow(
                evaluatorInput(),
                List.of(
                        completed("CHECK_CLARITY", 100),
                        skipped("CHECK_CONTEXT")
                ),
                policy(0, "CHECK_CLARITY", "CHECK_CONTEXT")
        );

        assertThat(decision.softScore().total())
                .isEqualByComparingTo("100.000");
        assertThat(decision.verdict()).isEqualTo(Verdict.PASS);
        assertThat(decision.requiresHumanReview()).isFalse();
    }

    @Test
    void rejectsMissingPolicyCoverageAndRowsWithoutCompletedEvaluators() {
        ProfileScorePolicy policy = policy(
                70,
                "CHECK_CLARITY",
                "CHECK_BRAND"
        );
        assertThatThrownBy(() -> aggregator.aggregateEvaluatorRow(
                evaluatorInput(),
                List.of(completed("CHECK_CLARITY", 100)),
                policy
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("coverage");

        assertThatThrownBy(() -> aggregator.aggregateEvaluatorRow(
                evaluatorInput(),
                List.of(
                        unavailable("CHECK_CLARITY"),
                        abstained("CHECK_BRAND")
                ),
                policy
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("completed evaluator");
    }

    @Test
    void profileBatchThresholdCanRequireReview() {
        var batch = aggregator.aggregateBatch(
                new BatchInput(
                        List.of(new BatchRow(
                                UUID.randomUUID(),
                                BigDecimal.valueOf(74),
                                Verdict.PASS
                        )),
                        0
                ),
                75
        );

        assertThat(batch.totalScore()).isEqualByComparingTo("74.000");
        assertThat(batch.verdict()).isEqualTo(Verdict.REVIEW);
    }

    private static RowInput input(
            UUID rowId,
            List<RuleFinding> findings,
            Map<String, BigDecimal> scores
    ) {
        return new RowInput(rowId, findings, scores, false);
    }

    private static Map<String, BigDecimal> scores(int value) {
        BigDecimal score = BigDecimal.valueOf(value);
        return Map.of(
                PushEvaluationAggregationContracts.CLARITY, score,
                PushEvaluationAggregationContracts.BREVITY, score,
                PushEvaluationAggregationContracts.TITLE_BODY_CONSISTENCY, score,
                PushEvaluationAggregationContracts.TITLE_BODY_COMPLEMENTARITY, score,
                PushEvaluationAggregationContracts.LANGUAGE_STYLE, score
        );
    }

    private static RuleFinding finding(
            Severity severity,
            boolean hardGate,
            boolean requiresReview
    ) {
        return new RuleFinding(
                "TEST_FINDING",
                "test-rule-v1",
                severity,
                hardGate,
                requiresReview,
                List.of(new RuleEvidence(
                        ContentField.ROW,
                        0,
                        0,
                        "a".repeat(64)
                )),
                Map.of()
        );
    }

    private static RowInput evaluatorInput() {
        return new RowInput(UUID.randomUUID(), List.of(), Map.of(), false);
    }

    private static ProfileScorePolicy policy(
            int rowThreshold,
            String... evaluatorCodes
    ) {
        Map<String, Integer> weights = java.util.Arrays.stream(evaluatorCodes)
                .collect(java.util.stream.Collectors.toMap(
                        code -> code,
                        ignored -> 1
                ));
        return new ProfileScorePolicy(
                weights, rowThreshold, 75, "REVIEW", null, null
        );
    }

    private static EvaluatorResultEnvelope completed(
            String code,
            int score
    ) {
        return evaluatorResult(
                code,
                EvaluatorResultStatus.COMPLETED,
                true,
                "COMPLIANT",
                BigDecimal.valueOf(score)
        );
    }

    private static EvaluatorResultEnvelope unavailable(String code) {
        return evaluatorResult(
                code,
                EvaluatorResultStatus.UNAVAILABLE,
                true,
                null,
                null
        );
    }

    private static EvaluatorResultEnvelope failed(String code) {
        return evaluatorResult(
                code,
                EvaluatorResultStatus.FAILED,
                true,
                null,
                null
        );
    }

    private static EvaluatorResultEnvelope skipped(String code) {
        return evaluatorResult(
                code,
                EvaluatorResultStatus.SKIPPED,
                false,
                null,
                null
        );
    }

    private static EvaluatorResultEnvelope abstained(String code) {
        return evaluatorResult(
                code,
                EvaluatorResultStatus.ABSTAINED,
                true,
                "ABSTAIN",
                null
        );
    }

    private static EvaluatorResultEnvelope evaluatorResult(
            String code,
            EvaluatorResultStatus status,
            boolean applicable,
            String outcome,
            BigDecimal score
    ) {
        return new EvaluatorResultEnvelope(
                code,
                UUID.nameUUIDFromBytes(code.getBytes(
                        java.nio.charset.StandardCharsets.UTF_8
                )),
                1,
                "a".repeat(64),
                "CONTENT_QUALITY",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                status,
                applicable,
                EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION,
                outcome,
                status == EvaluatorResultStatus.COMPLETED
                        ? "RULE_COMPLIANT"
                        : status == EvaluatorResultStatus.ABSTAINED
                        ? "MANUAL_REVIEW_REQUIRED"
                        : status == EvaluatorResultStatus.SKIPPED
                        ? "EVALUATOR_NOT_APPLICABLE"
                        : status == EvaluatorResultStatus.FAILED
                        ? "EVALUATOR_EXECUTION_FAILED"
                        : "EVALUATOR_NOT_CALLED",
                score,
                null,
                null,
                status == EvaluatorResultStatus.COMPLETED
                        ? "DECISION_ELIGIBLE"
                        : "NOT_AVAILABLE",
                null,
                null,
                List.of(),
                null,
                applicable
                        ? com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorResultContracts
                                .EvaluatorApplicability.APPLICABLE
                        : com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorResultContracts
                                .EvaluatorApplicability.NOT_APPLICABLE,
                status == EvaluatorResultStatus.COMPLETED
                        || status == EvaluatorResultStatus.ABSTAINED
                        ? com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorResultContracts
                                .EvaluatorExecutionStatus.COMPLETED
                        : status == EvaluatorResultStatus.SKIPPED
                        ? com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorResultContracts
                                .EvaluatorExecutionStatus.NOT_CALLED
                        : status == EvaluatorResultStatus.FAILED
                        ? com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorResultContracts
                                .EvaluatorExecutionStatus.MODEL_ERROR
                        : com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorResultContracts
                                .EvaluatorExecutionStatus.NOT_CALLED,
                null,
                null,
                null,
                null
        );
    }

    private static Stream<Arguments> zeroThresholdScoreCases() {
        return Stream.of(
                Arguments.of(
                        List.of(
                                completed("CHECK_CLARITY", 100),
                                completed("CHECK_BRAND", 100)
                        ),
                        Verdict.PASS,
                        "100.000"
                ),
                Arguments.of(
                        List.of(
                                completed("CHECK_CLARITY", 100),
                                completed("CHECK_BRAND", 0)
                        ),
                        Verdict.REVIEW,
                        "50.000"
                ),
                Arguments.of(
                        List.of(
                                completed("CHECK_CLARITY", 0),
                                completed("CHECK_BRAND", 0)
                        ),
                        Verdict.REVIEW,
                        "0.000"
                )
        );
    }

    private static Stream<Arguments> applicableFailureStatuses() {
        return Stream.of(
                Arguments.of(EvaluatorResultStatus.ABSTAINED),
                Arguments.of(EvaluatorResultStatus.UNAVAILABLE),
                Arguments.of(EvaluatorResultStatus.FAILED)
        );
    }

}
