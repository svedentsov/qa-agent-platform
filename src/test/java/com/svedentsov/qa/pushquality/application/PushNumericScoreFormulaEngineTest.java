package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .AuditRowScore;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .DisplayBand;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .DisplayRoundingMode;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .EvaluatorContribution;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .EvaluatorWeight;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .MissingResultPolicy;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .Reducer;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .RoundingPolicy;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaDefinition;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreGroup;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.FORMULA_ENGINE_VERSION;
import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.FORMULA_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.FORMULA_SNAPSHOT_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushNumericScoreFormulaEngineTest {

    private static final UUID A = UUID.fromString(
        "00000000-0000-0000-0000-000000000001"
    );
    private static final UUID B = UUID.fromString(
        "00000000-0000-0000-0000-000000000002"
    );
    private static final UUID C = UUID.fromString(
        "00000000-0000-0000-0000-000000000003"
    );

    @Test
    void previewUsesExactEvaluatorPinsAndTheProductionFormulaPath() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(
                new ScoreGroup("CONTENT", "Content", 60, 0),
                new ScoreGroup("STYLE", "Style", 40, 1)
            ),
            List.of(
                new EvaluatorWeight("CHECK_A", A, "CONTENT", 25),
                new EvaluatorWeight("CHECK_B", B, "CONTENT", 75),
                new EvaluatorWeight("CHECK_C", C, "STYLE", 100)
            )
        );

        var result = PushNumericScoreFormulaEngine.calculatePreview(
            formula,
            Map.of(
                "CHECK_A", BigDecimal.ONE,
                "CHECK_B", new BigDecimal("0.5"),
                "CHECK_C", new BigDecimal("0.25")
            )
        );

        assertThat(result.score()).isEqualByComparingTo("0.475");
        assertThat(result.displayScore()).isEqualByComparingTo("47.5");
        assertThat(result.evaluatorContributions())
            .extracting(contribution -> contribution.evaluatorVersionId())
            .containsExactly(A, B, C);
        assertThatThrownBy(() ->
            PushNumericScoreFormulaEngine.calculatePreview(
                formula,
                Map.of("CHECK_A", BigDecimal.ONE)
            )
        ).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("exact evaluators");
    }

    @Test
    void calculatesTwoLevelWeightedMeanWithoutIntermediateRounding() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(
                new ScoreGroup("CONTENT", "Content", 60, 0),
                new ScoreGroup("STYLE", "Style", 40, 1)
            ),
            List.of(
                new EvaluatorWeight("CHECK_A", A, "CONTENT", 25),
                new EvaluatorWeight("CHECK_B", B, "CONTENT", 75),
                new EvaluatorWeight("CHECK_C", C, "STYLE", 100)
            )
        );

        List<EvaluatorResultEnvelope> evaluatorResults = List.of(
            completed("CHECK_A", A, "1"),
            completed("CHECK_B", B, "0.5"),
            completed("CHECK_C", C, "0.25")
        );
        var result = PushNumericScoreFormulaEngine.calculate(
            formula,
            evaluatorResults
        );

        assertThat(result.state()).isEqualTo(ScoreState.COMPLETE);
        assertThat(result.score()).isEqualByComparingTo("0.475");
        assertThat(result.displayScore()).isEqualByComparingTo("47.5");
        assertThat(result.coverage()).isEqualByComparingTo("1");
        assertThat(result.bandCode()).isEqualTo("NEEDS_ATTENTION");
        assertThat(result.groups()).extracting(group -> group.score())
            .containsExactly(
                new BigDecimal("0.625"),
                new BigDecimal("0.25")
            );
        assertThat(result.evaluatorContributions())
            .extracting(contribution -> contribution.weightedContribution())
            .containsExactly(
                new BigDecimal("0.15"),
                new BigDecimal("0.225"),
                new BigDecimal("0.1")
            );
        var persisted = PushNumericScoreFormulaEngine.attachContributions(
            evaluatorResults,
            result
        );
        assertThat(persisted).extracting(
            EvaluatorResultEnvelope::scoreGroupId
        ).containsExactly("CONTENT", "CONTENT", "STYLE");
        assertThat(persisted).extracting(
            EvaluatorResultEnvelope::scoreContribution
        ).containsExactly(
            new BigDecimal("15.000"),
            new BigDecimal("22.500"),
            new BigDecimal("10.000")
        );
    }

    @Test
    void keepsSelectedAdvisoryEvaluatorOutsideFormulaAndCoverage() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(new EvaluatorWeight("CHECK_A", A, "QUALITY", 100))
        );
        List<EvaluatorResultEnvelope> evaluatorResults = List.of(
            completed("CHECK_A", A, "0.8"),
            completed("CHECK_B", B, "0.1")
        );

        var score = PushNumericScoreFormulaEngine.calculate(
            formula,
            evaluatorResults
        );
        var persisted = PushNumericScoreFormulaEngine.attachContributions(
            evaluatorResults,
            score
        );

        assertThat(score.score()).isEqualByComparingTo("0.8");
        assertThat(score.coverage()).isEqualByComparingTo("1");
        assertThat(score.evaluatorContributions())
            .extracting(EvaluatorContribution::evaluatorCode)
            .containsExactly("CHECK_A");
        assertThat(persisted.get(0).scoreGroupId()).isEqualTo("QUALITY");
        assertThat(persisted.get(1).scoreGroupId()).isNull();
        assertThat(persisted.get(1).rawScore()).isEqualByComparingTo("0.1");
    }

    @Test
    void technicalFailureLowersCoverageButNeverBecomesZero() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "0.5",
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(
                new EvaluatorWeight("CHECK_A", A, "QUALITY", 50),
                new EvaluatorWeight("CHECK_B", B, "QUALITY", 50)
            )
        );

        var result = PushNumericScoreFormulaEngine.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "1"),
                timedOut("CHECK_B", B)
            )
        );

        assertThat(result.state()).isEqualTo(ScoreState.COMPLETE);
        assertThat(result.score()).isEqualByComparingTo("1");
        assertThat(result.coverage()).isEqualByComparingTo("0.5");
        assertThat(result.failedWeight()).isEqualByComparingTo("0.5");
        assertThat(result.evaluatorContributions().get(1).rawScore()).isNull();
        assertThat(result.evaluatorContributions().get(1)
            .weightedContribution()).isNull();
    }

    @Test
    void partialWeightsAreCanonicalizedBeforeCreatingTheSnapshot() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "0.5",
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(
                new EvaluatorWeight("CHECK_A", A, "QUALITY", 34),
                new EvaluatorWeight("CHECK_B", B, "QUALITY", 33),
                new EvaluatorWeight("CHECK_C", C, "QUALITY", 33)
            )
        );

        List<EvaluatorResultEnvelope> evaluatorResults = List.of(
            completed("CHECK_A", A, "0.3333"),
            completed("CHECK_B", B, "0.7777"),
            timedOut("CHECK_C", C)
        );
        var result = PushNumericScoreFormulaEngine.calculate(
            formula,
            evaluatorResults
        );

        assertThat(result.state()).isEqualTo(ScoreState.COMPLETE);
        assertThat(result.coverage()).isEqualByComparingTo("0.67");
        assertThat(result.evaluatorContributions())
            .filteredOn(contribution ->
                contribution.weightedContribution() != null
            )
            .allSatisfy(contribution -> {
                assertThat(contribution.effectiveWeight().scale())
                    .isLessThanOrEqualTo(12);
                assertThat(contribution.weightedContribution().scale())
                    .isLessThanOrEqualTo(12);
            });
        BigDecimal contributionTotal = result.evaluatorContributions()
            .stream()
            .map(contribution -> contribution.weightedContribution())
            .filter(java.util.Objects::nonNull)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(contributionTotal.subtract(result.score()).abs())
            .isLessThanOrEqualTo(new BigDecimal("0.000000000002"));
        var persisted = PushNumericScoreFormulaEngine.attachContributions(
            evaluatorResults,
            result
        );
        assertThat(persisted)
            .filteredOn(envelope -> envelope.effectiveFormulaWeight() != null)
            .allSatisfy(envelope -> {
                assertThat(envelope.effectiveFormulaWeight().scale())
                    .isLessThanOrEqualTo(12);
                assertThat(envelope.weightedFormulaContribution().scale())
                    .isLessThanOrEqualTo(12);
            });
    }

    @Test
    void minimumCoverageMarksProvisionalScoreIncompleteWithoutAssigningBand() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "0.75",
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(
                new EvaluatorWeight("CHECK_A", A, "QUALITY", 50),
                new EvaluatorWeight("CHECK_B", B, "QUALITY", 50)
            )
        );

        var result = PushNumericScoreFormulaEngine.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "1"),
                timedOut("CHECK_B", B)
            )
        );

        assertThat(result.state()).isEqualTo(ScoreState.INCOMPLETE);
        assertThat(result.score()).isEqualByComparingTo("1");
        assertThat(result.displayScore()).isEqualByComparingTo("100");
        assertThat(result.bandCode()).isNull();
    }

    @Test
    void strictMissingPolicySuppressesScoreInsteadOfInventingValue() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.NO_SCORE_IF_INCOMPLETE,
            "0.5",
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(
                new EvaluatorWeight("CHECK_A", A, "QUALITY", 50),
                new EvaluatorWeight("CHECK_B", B, "QUALITY", 50)
            )
        );

        var result = PushNumericScoreFormulaEngine.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "1"),
                timedOut("CHECK_B", B)
            )
        );

        assertThat(result.state()).isEqualTo(ScoreState.INCOMPLETE);
        assertThat(result.score()).isNull();
        assertThat(result.displayScore()).isNull();
        assertThat(result.bandCode()).isNull();
    }

    @Test
    void notApplicableIsExcludedWhileValidZeroRemainsARealScore() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(
                new EvaluatorWeight("CHECK_A", A, "QUALITY", 50),
                new EvaluatorWeight("CHECK_B", B, "QUALITY", 50)
            )
        );

        var result = PushNumericScoreFormulaEngine.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "0"),
                notApplicable("CHECK_B", B)
            )
        );

        assertThat(result.state()).isEqualTo(ScoreState.COMPLETE);
        assertThat(result.score()).isEqualByComparingTo("0");
        assertThat(result.coverage()).isEqualByComparingTo("1");
        assertThat(result.notApplicableWeight()).isEqualByComparingTo("0.5");
        assertThat(result.bandCode()).isEqualTo("NEEDS_ATTENTION");
    }

    @Test
    void rejectsMissingOrWrongExactEvaluatorVersion() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(new EvaluatorWeight("CHECK_A", A, "QUALITY", 100))
        );

        assertThatThrownBy(() -> PushNumericScoreFormulaEngine.calculate(
            formula,
            List.of(completed("CHECK_A", B, "1"))
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("exact version");
    }

    @Test
    void auditUsesRowScoresButKeepsEveryEvaluatorCellInCoverage() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "0.5",
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(
                new EvaluatorWeight("CHECK_A", A, "QUALITY", 50),
                new EvaluatorWeight("CHECK_B", B, "QUALITY", 50)
            )
        );
        var first = PushNumericScoreFormulaEngine.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "1"),
                timedOut("CHECK_B", B)
            )
        );
        var second = PushNumericScoreFormulaEngine.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "0"),
                completed("CHECK_B", B, "1")
            )
        );

        var audit = PushNumericScoreFormulaEngine.calculateAudit(
            formula,
            List.of(
                new AuditRowScore(UUID.randomUUID(), first),
                new AuditRowScore(UUID.randomUUID(), second)
            )
        );

        assertThat(audit.state()).isEqualTo(ScoreState.COMPLETE);
        assertThat(audit.score()).isEqualByComparingTo("0.75");
        assertThat(audit.displayScore()).isEqualByComparingTo("75");
        assertThat(audit.coverage()).isEqualByComparingTo("0.75");
        assertThat(audit.failedWeight()).isEqualByComparingTo("0.25");
        assertThat(audit.totalRowCount()).isEqualTo(2);
        assertThat(audit.scoredRowCount()).isEqualTo(2);
        assertThat(audit.groups()).singleElement().satisfies(group -> {
            assertThat(group.score()).isEqualByComparingTo("0.75");
            assertThat(group.coverage()).isEqualByComparingTo("0.75");
            assertThat(group.failedWeight()).isEqualByComparingTo("0.25");
        });
    }

    @Test
    void missingRowSnapshotCannotDisappearFromAuditDenominator() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "0.75",
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(new EvaluatorWeight("CHECK_A", A, "QUALITY", 100))
        );
        var completed = PushNumericScoreFormulaEngine.calculate(
            formula,
            List.of(completed("CHECK_A", A, "1"))
        );

        var audit = PushNumericScoreFormulaEngine.calculateAudit(
            formula,
            List.of(
                new AuditRowScore(UUID.randomUUID(), completed),
                new AuditRowScore(UUID.randomUUID(), null)
            )
        );

        assertThat(audit.state()).isEqualTo(ScoreState.INCOMPLETE);
        assertThat(audit.score()).isEqualByComparingTo("1");
        assertThat(audit.coverage()).isEqualByComparingTo("0.5");
        assertThat(audit.failedWeight()).isEqualByComparingTo("0.5");
        assertThat(audit.incompleteRowCount()).isEqualTo(1);
        assertThat(audit.unavailableRowCount()).isEqualTo(1);
        assertThat(audit.bandCode()).isNull();
    }

    @Test
    void strictAuditMissingPolicyDoesNotExposeAProvisionalScore() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.NO_SCORE_IF_INCOMPLETE,
            "0.5",
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(new EvaluatorWeight("CHECK_A", A, "QUALITY", 100))
        );
        var completed = PushNumericScoreFormulaEngine.calculate(
            formula,
            List.of(completed("CHECK_A", A, "1"))
        );

        var audit = PushNumericScoreFormulaEngine.calculateAudit(
            formula,
            List.of(
                new AuditRowScore(UUID.randomUUID(), completed),
                new AuditRowScore(UUID.randomUUID(), null)
            )
        );

        assertThat(audit.state()).isEqualTo(ScoreState.INCOMPLETE);
        assertThat(audit.score()).isNull();
        assertThat(audit.displayScore()).isNull();
    }

    private static ScoreFormulaSnapshot formula(
        MissingResultPolicy missingPolicy,
        String minimumCoverage,
        List<ScoreGroup> groups,
        List<EvaluatorWeight> weights
    ) {
        return new ScoreFormulaSnapshot(
            FORMULA_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            new ScoreFormulaDefinition(
                FORMULA_SCHEMA_VERSION,
                Reducer.WEIGHTED_MEAN,
                groups,
                weights,
                missingPolicy,
                new BigDecimal(minimumCoverage),
                List.of(
                    new DisplayBand(
                        "NEEDS_ATTENTION",
                        "Needs attention",
                        BigDecimal.ZERO,
                        new BigDecimal("0.5"),
                        "quality-low"
                    ),
                    new DisplayBand(
                        "GOOD",
                        "Good",
                        new BigDecimal("0.5"),
                        BigDecimal.ONE,
                        "quality-good"
                    )
                ),
                new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1)
            ),
            "f".repeat(64)
        );
    }

    private static EvaluatorResultEnvelope completed(
        String code,
        UUID versionId,
        String score
    ) {
        BigDecimal raw = new BigDecimal(score);
        return envelope(
            code,
            versionId,
            EvaluatorResultStatus.COMPLETED,
            true,
            raw.multiply(BigDecimal.valueOf(100)),
            raw,
            "Score reason",
            EvaluatorApplicability.APPLICABLE,
            EvaluatorExecutionStatus.COMPLETED,
            "EVALUATOR_SCORE_AVAILABLE"
        );
    }

    private static EvaluatorResultEnvelope timedOut(
        String code,
        UUID versionId
    ) {
        return envelope(
            code,
            versionId,
            EvaluatorResultStatus.FAILED,
            true,
            null,
            null,
            null,
            EvaluatorApplicability.APPLICABLE,
            EvaluatorExecutionStatus.TIMED_OUT,
            "EVALUATOR_EXECUTION_TIMED_OUT"
        );
    }

    private static EvaluatorResultEnvelope notApplicable(
        String code,
        UUID versionId
    ) {
        return envelope(
            code,
            versionId,
            EvaluatorResultStatus.SKIPPED,
            false,
            null,
            null,
            null,
            EvaluatorApplicability.NOT_APPLICABLE,
            EvaluatorExecutionStatus.NOT_CALLED,
            "EVALUATOR_NOT_APPLICABLE"
        );
    }

    private static EvaluatorResultEnvelope envelope(
        String code,
        UUID versionId,
        EvaluatorResultStatus status,
        boolean applicable,
        BigDecimal normalizedScore,
        BigDecimal rawScore,
        String reason,
        EvaluatorApplicability applicability,
        EvaluatorExecutionStatus executionStatus,
        String summary
    ) {
        return new EvaluatorResultEnvelope(
            code,
            versionId,
            2,
            "d".repeat(64),
            "QUALITY",
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            status,
            applicable,
            EvaluatorResultEnvelope.NUMERIC_RESULT_SCHEMA_VERSION,
            null,
            summary,
            normalizedScore,
            null,
            null,
            status == EvaluatorResultStatus.COMPLETED
                ? "DECISION_ELIGIBLE"
                : "NOT_AVAILABLE",
            rawScore,
            reason,
            List.of(),
            rawScore == null ? null : "push-evaluator-score-scale-v1",
            applicability,
            executionStatus,
            null,
            null,
            null,
            null
        );
    }
}
