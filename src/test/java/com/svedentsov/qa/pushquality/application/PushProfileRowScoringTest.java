package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.scoring.PushNumericRowScoreCalculator;
import com.svedentsov.qa.pushquality.integration.platform.scoring.PushSoftScoringAdapter;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts;

import com.svedentsov.qa.agentops.domain.scoring.service.HardGateEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricAggregationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer
        .RowDuplicateSignal;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.*;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .SemanticState;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushProfileRowScoringTest {

    @Test
    void forwardsSavedRowThresholdIntoGenericEvaluatorVerdict() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        PersistedRowEvaluation source = source(aggregator, rowId);
        List<EvaluatorResultEnvelope> results = List.of(
                completed("CHECK_CLARITY", 75),
                completed("CHECK_BREVITY", 75)
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(results);
        when(semantic.state()).thenReturn(SemanticState.COMPLETED);
        when(semantic.reviewRequired()).thenReturn(false);

        PersistedRowEvaluation lower = PushProfileRowScoring.apply(
                aggregator,
                source,
                semantic,
                profile(policy(70))
        );
        PersistedRowEvaluation higher = PushProfileRowScoring.apply(
                aggregator,
                source,
                semantic,
                profile(policy(80))
        );

        assertThat(lower.decision().softScore().total())
                .isEqualByComparingTo(higher.decision().softScore().total());
        assertThat(lower.decision().verdict()).isEqualTo(Verdict.PASS);
        assertThat(higher.decision().verdict()).isEqualTo(Verdict.REVIEW);
    }

    @Test
    void applicableFailureWithoutAnyScoreCannotInheritSourcePass() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        PersistedRowEvaluation source = source(aggregator, rowId);
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(List.of(
                unavailable("CHECK_CLARITY"),
                unavailable("CHECK_BREVITY")
        ));

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
                aggregator,
                source,
                semantic,
                profile(policy(0))
        );

        assertThat(source.decision().verdict()).isEqualTo(Verdict.PASS);
        assertThat(result.decision().softScore().total())
                .isEqualByComparingTo(source.decision().softScore().total());
        assertThat(result.decision().verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(result.decision().requiresHumanReview()).isTrue();
    }

    @Test
    void priorDisabledEvaluatorFailureDoesNotRequireReviewForSelectedProfile() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        EvaluatorResultEnvelope active = completed("CHECK_CLARITY", 90);
        EvaluatorResultEnvelope disabled = unavailable("CHECK_BREVITY");
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(List.of(active, disabled));
        when(semantic.state()).thenReturn(SemanticState.PARTIAL);

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profileWithBindings(
                policy(70),
                List.of(binding(active))
            )
        );

        assertThat(result.decision().verdict()).isEqualTo(Verdict.PASS);
        assertThat(result.decision().requiresHumanReview()).isFalse();
    }

    @Test
    void usesFrozenNumericFormulaSnapshotForTheRowDecision() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID versionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000001"
        );
        ScoreFormulaSnapshot formula = numericFormula(versionId);
        EvaluatorResultEnvelope evaluator = numericCompleted(
            "CHECK_QUALITY",
            versionId,
            "0.9"
        );
        var scoreSnapshot = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(evaluator)
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(List.of(evaluator));
        when(semantic.state()).thenReturn(SemanticState.COMPLETED);
        when(semantic.scoreSnapshot()).thenReturn(scoreSnapshot);
        when(semantic.reviewRequired()).thenReturn(false);

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profile(new ProfileScorePolicy(
                Map.of("CHECK_QUALITY", 100),
                0,
                0,
                "SHOW",
                formula,
                null
            ))
        );

        assertThat(result.decision().softScore().total())
            .isEqualByComparingTo("90");
        assertThat(result.decision().softScore().definitionVersion())
            .isEqualTo(PushScoreFormulaContracts.FORMULA_ENGINE_VERSION);
        assertThat(result.decision().verdict()).isEqualTo(Verdict.PASS);
    }

    @Test
    void recalculatesMismatchedFormulaFromActiveExactVersionResults() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID retiredVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000041"
        );
        UUID activeVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000042"
        );
        ScoreFormulaSnapshot priorFormula = numericFormula(
            List.of(evaluatorWeight("RETIRED_QUALITY", retiredVersionId, 100)),
            "e".repeat(64)
        );
        ScoreFormulaSnapshot selectedFormula = numericFormula(
            List.of(evaluatorWeight("ACTIVE_QUALITY", activeVersionId, 100))
        );
        EvaluatorResultEnvelope retired = numericCompleted(
            "RETIRED_QUALITY",
            retiredVersionId,
            "0.1"
        );
        EvaluatorResultEnvelope active = numericCompleted(
            "ACTIVE_QUALITY",
            activeVersionId,
            "0.93"
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(List.of(retired, active));
        when(semantic.state()).thenReturn(SemanticState.PARTIAL);
        when(semantic.scoreSnapshot()).thenReturn(
            PushNumericRowScoreCalculator.calculate(
                priorFormula,
                List.of(retired)
            )
        );

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profile(new ProfileScorePolicy(
                Map.of("ACTIVE_QUALITY", 100),
                0,
                0,
                "SHOW",
                selectedFormula,
                decisionPolicyWithEvaluatorLowBlockZone()
            ))
        );

        assertThat(result.decision().softScore().total())
            .isEqualByComparingTo("93");
        assertThat(result.decision().verdict()).isEqualTo(Verdict.PASS);
        assertThat(result.decision().requiresHumanReview()).isFalse();
        assertThat(result.decision().decisionPolicyOutcome().zoneEvaluations())
            .isEmpty();
    }

    @Test
    void disabledEvaluatorFloorCannotBlockSelectedProfile() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID activeVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000043"
        );
        ScoreFormulaSnapshot formula = numericFormula(List.of(
            evaluatorWeight("ACTIVE_QUALITY", activeVersionId, 100)
        ));
        EvaluatorResultEnvelope active = numericCompleted(
            "ACTIVE_QUALITY",
            activeVersionId,
            "0.93"
        );
        EvaluatorResultEnvelope disabledFloorTarget = numericCompleted(
            "RETIRED_FLOOR_TARGET",
            UUID.fromString("50000000-0000-0000-0000-000000000044"),
            "0.1"
        );
        var scoreSnapshot = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(active)
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(
            List.of(active, disabledFloorTarget)
        );
        when(semantic.state()).thenReturn(SemanticState.COMPLETED);
        when(semantic.scoreSnapshot()).thenReturn(scoreSnapshot);
        ScoreDecisionPolicySnapshot decisionPolicy =
            decisionPolicyWithFloor("RETIRED_FLOOR_TARGET");

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profileWithBindings(
                new ProfileScorePolicy(
                    Map.of("ACTIVE_QUALITY", 100),
                    0,
                    0,
                    "SHOW",
                    formula,
                    decisionPolicy
                ),
                List.of(binding(active))
            )
        );

        assertThat(result.decision().verdict()).isEqualTo(Verdict.PASS);
        assertThat(result.decision().decisionPolicyOutcome().floorEvaluations())
            .isEmpty();
    }

    @Test
    void disabledFormulaGroupFloorIsExcludedFromDecisionPolicy() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID activeVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000047"
        );
        ScoreFormulaSnapshot formula = numericFormula(
            List.of(evaluatorWeight("ACTIVE_QUALITY", activeVersionId, 100)),
            "f".repeat(64),
            false
        );
        EvaluatorResultEnvelope active = numericCompleted(
            "ACTIVE_QUALITY",
            activeVersionId,
            "0.1"
        );
        var scoreSnapshot = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(active)
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(List.of(active));
        when(semantic.state()).thenReturn(SemanticState.COMPLETED);
        when(semantic.scoreSnapshot()).thenReturn(scoreSnapshot);

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profileWithBindings(
                new ProfileScorePolicy(
                    Map.of("ACTIVE_QUALITY", 100),
                    0,
                    0,
                    "SHOW",
                    formula,
                    decisionPolicyWithFloor(
                        ScoreFloorScope.GROUP,
                        "QUALITY"
                    )
                ),
                List.of(binding(active))
            )
        );

        assertThat(result.decision().verdict()).isNotEqualTo(Verdict.BLOCK);
        assertThat(result.decision().decisionPolicyOutcome().floorEvaluations())
            .isEmpty();
    }

    @Test
    void impossibleFormulaRecalculationRequiresReviewAndPreservesPlatformBlock() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID selectedVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000045"
        );
        UUID unavailableVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000046"
        );
        ScoreFormulaSnapshot priorFormula = numericFormula(
            List.of(evaluatorWeight("RETIRED_QUALITY", unavailableVersionId, 100)),
            "e".repeat(64)
        );
        ScoreFormulaSnapshot selectedFormula = numericFormula(
            List.of(evaluatorWeight("ACTIVE_QUALITY", selectedVersionId, 100))
        );
        EvaluatorResultEnvelope wrongVersion = numericCompleted(
            "ACTIVE_QUALITY",
            unavailableVersionId,
            "0.99"
        );
        EvaluatorResultEnvelope retired = numericCompleted(
            "RETIRED_QUALITY",
            unavailableVersionId,
            "0.99"
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(
            List.of(wrongVersion, retired)
        );
        when(semantic.state()).thenReturn(SemanticState.COMPLETED);
        when(semantic.scoreSnapshot()).thenReturn(
            PushNumericRowScoreCalculator.calculate(
                priorFormula,
                List.of(retired)
            )
        );
        PersistedRowEvaluation blockedSource = sourceWithHardGate(
            aggregator,
            rowId
        );

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            blockedSource,
            semantic,
            profile(new ProfileScorePolicy(
                Map.of("ACTIVE_QUALITY", 100),
                0,
                0,
                "SHOW",
                selectedFormula,
                null
            ))
        );

        assertThat(result.decision().verdict()).isEqualTo(Verdict.BLOCK);
        assertThat(result.decision().deterministicHardGateCount()).isEqualTo(1);
        assertThat(result.decision().requiresHumanReview()).isTrue();
    }

    @Test
    void emptyPublicationFailsClosedWhenFormulaCannotBeRecomputed() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID retiredVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000048"
        );
        UUID activeVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000049"
        );
        ScoreFormulaSnapshot priorFormula = numericFormula(
            List.of(evaluatorWeight("RETIRED_QUALITY", retiredVersionId, 100)),
            "e".repeat(64)
        );
        ScoreFormulaSnapshot selectedFormula = numericFormula(
            List.of(evaluatorWeight("ACTIVE_QUALITY", activeVersionId, 100))
        );
        EvaluatorResultEnvelope retired = numericCompleted(
            "RETIRED_QUALITY",
            retiredVersionId,
            "0.99"
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(List.of(retired));
        when(semantic.state()).thenReturn(SemanticState.COMPLETED);
        when(semantic.scoreSnapshot()).thenReturn(
            PushNumericRowScoreCalculator.calculate(
                priorFormula,
                List.of(retired)
            )
        );

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profileWithBindings(
                new ProfileScorePolicy(
                    Map.of("ACTIVE_QUALITY", 100),
                    0,
                    0,
                    "SHOW",
                    selectedFormula,
                    null
                ),
                List.of()
            )
        );

        assertThat(result.decision().requiresHumanReview()).isTrue();
    }

    @Test
    void successorUsesFrozenDecisionBandsInsteadOfLegacyNumericConstants() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID versionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000031"
        );
        ScoreFormulaSnapshot formula = numericFormula(versionId);
        EvaluatorResultEnvelope evaluator = numericCompleted(
            "CHECK_QUALITY",
            versionId,
            "0.7"
        );
        var scoreSnapshot = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(evaluator)
        );
        var decisionPolicy = new ScoreDecisionPolicySnapshot(
            PushScoreSnapshotContracts.DECISION_POLICY_SNAPSHOT_VERSION,
            new ScoreDecisionPolicy(
                PushScoreDecisionPolicyContracts.DECISION_POLICY_SCHEMA_VERSION,
                List.of(
                    new RowVerdictBand(
                        ScoreDecisionVerdict.REVIEW,
                        BigDecimal.ZERO,
                        new BigDecimal("0.4"),
                        null
                    ),
                    new RowVerdictBand(
                        ScoreDecisionVerdict.WARN,
                        new BigDecimal("0.4"),
                        new BigDecimal("0.6"),
                        null
                    ),
                    new RowVerdictBand(
                        ScoreDecisionVerdict.PASS,
                        new BigDecimal("0.6"),
                        null,
                        BigDecimal.ONE
                    )
                ),
                List.of(),
                ReviewAction.REVIEW,
                new BatchDecisionPolicy(
                    true,
                    Verdict.REVIEW,
                    Verdict.REVIEW,
                    BigDecimal.ZERO,
                    Verdict.REVIEW
                ),
                com.svedentsov.qa.pushquality.domain
                    .PushEvaluationAggregationContracts
                    .HARD_GATE_POLICY_VERSION,
                List.of()
            ),
            "e".repeat(64)
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(List.of(evaluator));
        when(semantic.state()).thenReturn(SemanticState.COMPLETED);
        when(semantic.scoreSnapshot()).thenReturn(scoreSnapshot);
        when(semantic.reviewRequired()).thenReturn(false);

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profile(new ProfileScorePolicy(
                Map.of("CHECK_QUALITY", 100),
                0,
                0,
                "SHOW",
                formula,
                decisionPolicy
            ))
        );

        assertThat(result.decision().softScore().total())
            .isEqualByComparingTo("70");
        assertThat(result.decision().verdict()).isEqualTo(Verdict.PASS);
        assertThat(result.decision().decisionPolicyOutcome()).isNotNull();
        assertThat(result.decision().thresholdVersion()).isEqualTo(
            PushScoreSnapshotContracts.DECISION_POLICY_SNAPSHOT_VERSION
        );
    }

    @Test
    void coreEvaluatorFloorCannotBeDilutedByTheWeightedMean() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID coreVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000011"
        );
        UUID advisoryVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000012"
        );
        ScoreFormulaSnapshot formula = numericFormula(
            List.of(
                evaluatorWeight(
                    "TOV_MESSAGE_SPECIFICITY",
                    coreVersionId,
                    1
                ),
                evaluatorWeight(
                    "TOV_USER_BENEFIT",
                    advisoryVersionId,
                    99
                )
            )
        );
        List<EvaluatorResultEnvelope> evaluators = List.of(
            numericCompleted(
                "TOV_MESSAGE_SPECIFICITY",
                coreVersionId,
                "0.74"
            ),
            numericCompleted(
                "TOV_USER_BENEFIT",
                advisoryVersionId,
                "1"
            )
        );
        var scoreSnapshot = PushNumericRowScoreCalculator.calculate(
            formula,
            evaluators
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(evaluators);
        when(semantic.state()).thenReturn(SemanticState.COMPLETED);
        when(semantic.scoreSnapshot()).thenReturn(scoreSnapshot);
        when(semantic.reviewRequired()).thenReturn(false);

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profile(new ProfileScorePolicy(
                Map.of(
                    "TOV_MESSAGE_SPECIFICITY", 1,
                    "TOV_USER_BENEFIT", 99
                ),
                0,
                0,
                "SHOW",
                formula,
                null
            ))
        );

        assertThat(result.decision().softScore().total())
            .isEqualByComparingTo("99.74");
        assertThat(result.decision().verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(result.decision().requiresHumanReview()).isTrue();
    }

    @Test
    void advisoryScoreBelowCoreFloorRemainsFormulaOnly() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID versionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000021"
        );
        ScoreFormulaSnapshot formula = numericFormula(
            List.of(evaluatorWeight("TOV_USER_BENEFIT", versionId, 100))
        );
        EvaluatorResultEnvelope evaluator = numericCompleted(
            "TOV_USER_BENEFIT",
            versionId,
            "0.74"
        );
        var scoreSnapshot = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(evaluator)
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(List.of(evaluator));
        when(semantic.state()).thenReturn(SemanticState.COMPLETED);
        when(semantic.scoreSnapshot()).thenReturn(scoreSnapshot);
        when(semantic.reviewRequired()).thenReturn(false);

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profile(new ProfileScorePolicy(
                Map.of("TOV_USER_BENEFIT", 100),
                0,
                0,
                "SHOW",
                formula,
                null
            ))
        );

        assertThat(result.decision().verdict()).isEqualTo(Verdict.WARN);
        assertThat(result.decision().requiresHumanReview()).isFalse();
    }

    @Test
    void calibratedPartCoherenceFloorCannotBeDilutedByTheWeightedMean() {
        PushEvaluationAggregator aggregator = aggregator();
        UUID rowId = UUID.randomUUID();
        UUID coherenceVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000022"
        );
        UUID advisoryVersionId = UUID.fromString(
            "50000000-0000-0000-0000-000000000023"
        );
        ScoreFormulaSnapshot formula = numericFormula(
            List.of(
                evaluatorWeight(
                    "TOV_PART_COHERENCE",
                    coherenceVersionId,
                    1
                ),
                evaluatorWeight(
                    "TOV_USER_BENEFIT",
                    advisoryVersionId,
                    99
                )
            )
        );
        List<EvaluatorResultEnvelope> evaluators = List.of(
            numericCompleted(
                "TOV_PART_COHERENCE",
                coherenceVersionId,
                "0.35"
            ),
            numericCompleted(
                "TOV_USER_BENEFIT",
                advisoryVersionId,
                "1"
            )
        );
        var scoreSnapshot = PushNumericRowScoreCalculator.calculate(
            formula,
            evaluators
        );
        SemanticCompletion semantic = mock(SemanticCompletion.class);
        when(semantic.evaluatorResults()).thenReturn(evaluators);
        when(semantic.state()).thenReturn(SemanticState.COMPLETED);
        when(semantic.scoreSnapshot()).thenReturn(scoreSnapshot);
        when(semantic.reviewRequired()).thenReturn(false);

        PersistedRowEvaluation result = PushProfileRowScoring.apply(
            aggregator,
            source(aggregator, rowId),
            semantic,
            profile(new ProfileScorePolicy(
                Map.of(
                    "TOV_PART_COHERENCE", 1,
                    "TOV_USER_BENEFIT", 99
                ),
                0,
                0,
                "SHOW",
                formula,
                null
            ))
        );

        assertThat(result.decision().softScore().total())
            .isEqualByComparingTo("99.35");
        assertThat(result.decision().verdict()).isEqualTo(Verdict.REVIEW);
        assertThat(result.decision().requiresHumanReview()).isTrue();
    }

    private static ProfileRuntimeSnapshot profile(ProfileScorePolicy policy) {
        var codes = policy.scoreFormula() == null
            ? policy.weights().keySet().stream().toList()
            : policy.scoreFormula().definition().evaluatorWeights().stream()
                .map(EvaluatorWeight::evaluatorCode)
                .toList();
        var formulaWeights = policy.scoreFormula() == null
            ? Map.<String, UUID>of()
            : policy.scoreFormula().definition().evaluatorWeights().stream()
                .collect(java.util.stream.Collectors.toMap(
                    EvaluatorWeight::evaluatorCode,
                    EvaluatorWeight::evaluatorVersionId
                ));
        var bindings = codes.stream().map(code -> binding(
            code,
            formulaWeights.getOrDefault(
                code,
                UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8))
            ),
            policy.scoreFormula() == null ? 1 : 2
        )).toList();
        return profileWithBindings(policy, bindings);
    }

    private static ProfileRuntimeSnapshot profileWithBindings(
        ProfileScorePolicy policy,
        List<EvaluatorBinding> bindings
    ) {
        ProfileRuntimeSnapshot profile = mock(ProfileRuntimeSnapshot.class);
        Publication publication = mock(Publication.class);
        when(publication.bindings()).thenReturn(bindings);
        when(profile.managed()).thenReturn(true);
        when(profile.scorePolicy()).thenReturn(policy);
        when(profile.evaluatorPublication()).thenReturn(publication);
        return profile;
    }

    private static EvaluatorBinding binding(EvaluatorResultEnvelope result) {
        return binding(
            result.evaluatorCode(),
            result.evaluatorVersionId(),
            result.evaluatorVersion()
        );
    }

    private static EvaluatorBinding binding(
        String code,
        UUID versionId,
        int version
    ) {
        EvaluatorBinding binding = mock(EvaluatorBinding.class);
        when(binding.evaluatorCode()).thenReturn(code);
        when(binding.evaluatorVersionId()).thenReturn(versionId);
        when(binding.evaluatorVersion()).thenReturn(version);
        when(binding.definitionDigest()).thenReturn("d".repeat(64));
        when(binding.familyCode()).thenReturn("CONTENT_QUALITY");
        when(binding.taskType()).thenReturn(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        return binding;
    }

    private static ProfileScorePolicy policy(int rowThreshold) {
        return new ProfileScorePolicy(
                Map.of(
                        "CHECK_CLARITY", 1,
                        "CHECK_BREVITY", 1
                ),
                rowThreshold,
                75,
                "REVIEW",
                null,
                null
        );
    }

    private static ScoreDecisionPolicySnapshot decisionPolicyWithFloor(
        String target
    ) {
        return decisionPolicyWithFloor(ScoreFloorScope.EVALUATOR, target);
    }

    private static ScoreDecisionPolicySnapshot decisionPolicyWithFloor(
        ScoreFloorScope scope,
        String target
    ) {
        ScoreDecisionPolicy policy = new ScoreDecisionPolicy(
            PushScoreDecisionPolicyContracts.DECISION_POLICY_SCHEMA_VERSION,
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
                    new BigDecimal("0.8"),
                    null
                ),
                new RowVerdictBand(
                    ScoreDecisionVerdict.PASS,
                    new BigDecimal("0.8"),
                    null,
                    BigDecimal.ONE
                )
            ),
            List.of(new ScoreFloorRule(
                scope,
                List.of(target),
                new BigDecimal("0.5"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                scope == ScoreFloorScope.EVALUATOR,
                true
            )),
            ReviewAction.REVIEW,
            new BatchDecisionPolicy(
                true,
                Verdict.REVIEW,
                Verdict.REVIEW,
                BigDecimal.ZERO,
                Verdict.REVIEW
            ),
            com.svedentsov.qa.pushquality.domain
                .PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION,
            List.of()
        );
        return new ScoreDecisionPolicySnapshot(
            PushScoreSnapshotContracts.DECISION_POLICY_SNAPSHOT_VERSION,
            policy,
            "e".repeat(64)
        );
    }

    private static ScoreDecisionPolicySnapshot
        decisionPolicyWithEvaluatorLowBlockZone() {
        ScoreDecisionPolicy policy = new ScoreDecisionPolicy(
            PushScoreDecisionPolicyContracts.DECISION_POLICY_SCHEMA_VERSION,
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
                    new BigDecimal("0.8"),
                    null
                ),
                new RowVerdictBand(
                    ScoreDecisionVerdict.PASS,
                    new BigDecimal("0.8"),
                    null,
                    BigDecimal.ONE
                )
            ),
            List.of(),
            ReviewAction.REVIEW,
            new BatchDecisionPolicy(
                true,
                Verdict.REVIEW,
                Verdict.REVIEW,
                BigDecimal.ZERO,
                Verdict.REVIEW
            ),
            com.svedentsov.qa.pushquality.domain
                .PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION,
            List.of(new ScoreZoneRule(
                ScoreZoneScope.EVALUATOR,
                ScoreQualityZone.LOW,
                ScoreZoneAction.BLOCK
            ))
        );
        return new ScoreDecisionPolicySnapshot(
            PushScoreSnapshotContracts.DECISION_POLICY_SNAPSHOT_VERSION,
            policy,
            "e".repeat(64)
        );
    }

    private static PersistedRowEvaluation source(
            PushEvaluationAggregator aggregator,
            UUID rowId
    ) {
        return source(aggregator, rowId, List.of());
    }

    private static PersistedRowEvaluation sourceWithHardGate(
        PushEvaluationAggregator aggregator,
        UUID rowId
    ) {
        RuleFinding hardGate = new RuleFinding(
            "TEST_HARD_GATE",
            "v1",
            Severity.CRITICAL,
            true,
            false,
            List.of(new RuleEvidence(
                ContentField.DESCRIPTION,
                0,
                1,
                "a".repeat(64)
            )),
            Map.of()
        );
        return source(aggregator, rowId, List.of(hardGate));
    }

    private static PersistedRowEvaluation source(
        PushEvaluationAggregator aggregator,
        UUID rowId,
        List<RuleFinding> findings
    ) {
        var initial = aggregator.aggregateRow(new RowInput(
                rowId,
                findings,
                scores(100),
                false
        ));
        return new PersistedRowEvaluation(
                rowId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                "a".repeat(64),
                "b".repeat(64),
                "c".repeat(64),
                findings,
                initial,
                new RowDuplicateSignal(rowId, null, 1, null, 1),
                Instant.parse("2026-08-09T00:00:00Z")
        );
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

    private static EvaluatorResultEnvelope completed(
            String code,
            int score
    ) {
        return new EvaluatorResultEnvelope(
                code,
                UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8)),
                1,
                "d".repeat(64),
                "CONTENT_QUALITY",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                EvaluatorResultStatus.COMPLETED,
                true,
                EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION,
                "COMPLIANT",
                "RULE_COMPLIANT",
                BigDecimal.valueOf(score),
                null,
                null,
                "DECISION_ELIGIBLE",
                null,
                null,
                List.of(),
                null,
                EvaluatorApplicability.APPLICABLE,
                EvaluatorExecutionStatus.COMPLETED,
                null,
                null,
                null,
                null
        );
    }

    private static EvaluatorResultEnvelope unavailable(String code) {
        return new EvaluatorResultEnvelope(
                code,
                UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8)),
                1,
                "d".repeat(64),
                "CONTENT_QUALITY",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                EvaluatorResultStatus.UNAVAILABLE,
                true,
                EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION,
                null,
                "EVALUATOR_NOT_CALLED",
                null,
                null,
                null,
                "NOT_AVAILABLE",
                null,
                null,
                List.of(),
                null,
                EvaluatorApplicability.APPLICABLE,
                EvaluatorExecutionStatus.NOT_CALLED,
                null,
                null,
                null,
                null
        );
    }

    private static ScoreFormulaSnapshot numericFormula(UUID versionId) {
        return numericFormula(List.of(evaluatorWeight(
            "CHECK_QUALITY",
            versionId,
            100
        )));
    }

    private static ScoreFormulaSnapshot numericFormula(
        List<EvaluatorWeight> evaluatorWeights
    ) {
        return numericFormula(evaluatorWeights, "f".repeat(64), true);
    }

    private static ScoreFormulaSnapshot numericFormula(
        List<EvaluatorWeight> evaluatorWeights,
        String digest
    ) {
        return numericFormula(evaluatorWeights, digest, true);
    }

    private static ScoreFormulaSnapshot numericFormula(
        List<EvaluatorWeight> evaluatorWeights,
        String digest,
        boolean groupEnabled
    ) {
        ScoreFormulaDefinition definition = new ScoreFormulaDefinition(
            PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION,
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup(
                "QUALITY",
                "Quality",
                100,
                0,
                GroupAggregation.AVERAGE,
                true,
                groupEnabled
            )),
            evaluatorWeights,
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            BigDecimal.ONE,
            List.of(
                new DisplayBand(
                    "LOW",
                    "Low",
                    BigDecimal.ZERO,
                    new BigDecimal("0.65"),
                    "quality-low"
                ),
                new DisplayBand(
                    "MEDIUM",
                    "Medium",
                    new BigDecimal("0.65"),
                    new BigDecimal("0.8"),
                    "quality-medium"
                ),
                new DisplayBand(
                    "HIGH",
                    "High",
                    new BigDecimal("0.8"),
                    BigDecimal.ONE,
                    "quality-high"
                )
            ),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1),
            List.of()
        );
        return new ScoreFormulaSnapshot(
            PushScoreSnapshotContracts.FORMULA_SNAPSHOT_VERSION,
            PushScoreFormulaContracts.FORMULA_ENGINE_VERSION,
            definition,
            digest
        );
    }

    private static EvaluatorWeight evaluatorWeight(
        String code,
        UUID versionId,
        int weight
    ) {
        return new EvaluatorWeight(
            code,
            versionId,
            "QUALITY",
            weight,
            EvaluatorAggregation.AVERAGE,
            true,
            true
        );
    }

    private static EvaluatorResultEnvelope numericCompleted(
        String code,
        UUID versionId,
        String score
    ) {
        BigDecimal raw = new BigDecimal(score);
        return new EvaluatorResultEnvelope(
            code,
            versionId,
            2,
            "d".repeat(64),
            "CONTENT_QUALITY",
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
            "Exact bounded reason",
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

    private static PushEvaluationAggregator aggregator() {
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
        return new PushEvaluationAggregator(new PushSoftScoringAdapter(engine));
    }
}
