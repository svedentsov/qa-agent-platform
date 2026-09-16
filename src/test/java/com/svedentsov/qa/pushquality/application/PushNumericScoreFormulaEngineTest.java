package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.scoring.PushNumericAuditScoreCalculator;
import com.svedentsov.qa.pushquality.application.scoring.PushNumericRowScoreCalculator;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.AuditRowScore;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayBand;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayRoundingMode;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.EvaluatorContribution;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorAggregation;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorWeight;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.GroupAggregation;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.MissingResultPolicy;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.Reducer;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.RoundingPolicy;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreFormulaDefinition;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreBandOverride;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreBandScope;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreGroup;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreState;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
    .EvaluatorSelection;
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
import java.util.Set;
import java.util.UUID;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaDefinitionFactory;

import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreFormulaContracts.FORMULA_ENGINE_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreSnapshotContracts.FORMULA_SNAPSHOT_VERSION;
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
    void excludedGroupDoesNotReserveBudgetButRetainsItsSettings() {
        var snapshot = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE, "1",
            List.of(scoreGroup("CONTENT", "Content", 100, 0, GroupAggregation.AVERAGE, true),
                scoreGroup("STYLE", "Style", 40, 1, GroupAggregation.AVERAGE, false)),
            List.of(evaluatorWeight("CHECK_A", A, "CONTENT", 100, EvaluatorAggregation.AVERAGE, true),
                evaluatorWeight("CHECK_B", B, "STYLE", 100, EvaluatorAggregation.AVERAGE, true))
        );
        snapshot.definition().requireBalancedParticipatingWeights();
        assertThat(snapshot.definition().participatingTopLevelWeight()).isEqualTo(100);
        var result = PushNumericRowScoreCalculator.calculatePreview(snapshot,
            Map.of("CHECK_A", new BigDecimal("0.8"), "CHECK_B", BigDecimal.ZERO));
        assertThat(result.score()).isEqualByComparingTo("0.8");
        var unbalanced = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE, "1",
            List.of(scoreGroup("CONTENT", "Content", 60, 0, GroupAggregation.AVERAGE, true),
                scoreGroup("STYLE", "Style", 40, 1, GroupAggregation.AVERAGE, false)),
            snapshot.definition().evaluatorWeights()
        );
        assertThatThrownBy(() -> unbalanced.definition().requireBalancedParticipatingWeights())
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void previewUsesExactEvaluatorPinsAndTheProductionFormulaPath() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(
                scoreGroup("CONTENT", "Content", 60, 0, GroupAggregation.AVERAGE, true),
                scoreGroup("STYLE", "Style", 40, 1, GroupAggregation.AVERAGE, true)
            ),
            List.of(
                evaluatorWeight("CHECK_A", A, "CONTENT", 25, EvaluatorAggregation.AVERAGE, true),
                evaluatorWeight("CHECK_B", B, "CONTENT", 75, EvaluatorAggregation.AVERAGE, true),
                evaluatorWeight("CHECK_C", C, "STYLE", 100, EvaluatorAggregation.AVERAGE, true)
            )
        );

        var result = PushNumericRowScoreCalculator.calculatePreview(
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
            PushNumericRowScoreCalculator.calculatePreview(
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
                scoreGroup("CONTENT", "Content", 60, 0, GroupAggregation.AVERAGE, true),
                scoreGroup("STYLE", "Style", 40, 1, GroupAggregation.AVERAGE, true)
            ),
            List.of(
                evaluatorWeight("CHECK_A", A, "CONTENT", 25, EvaluatorAggregation.AVERAGE, true),
                evaluatorWeight("CHECK_B", B, "CONTENT", 75, EvaluatorAggregation.AVERAGE, true),
                evaluatorWeight("CHECK_C", C, "STYLE", 100, EvaluatorAggregation.AVERAGE, true)
            )
        );

        List<EvaluatorResultEnvelope> evaluatorResults = List.of(
            completed("CHECK_A", A, "1"),
            completed("CHECK_B", B, "0.5"),
            completed("CHECK_C", C, "0.25")
        );
        var result = PushNumericRowScoreCalculator.calculate(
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
        var persisted = PushNumericRowScoreCalculator.attachContributions(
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
    void selectedEvaluatorOutsideExplicitGroupChangesThePublishedStyleScore() {
        ScoreFormulaDefinition definition = new ScoreFormulaDefinition(
            FORMULA_SCHEMA_VERSION,
            Reducer.WEIGHTED_MEAN,
            List.of(scoreGroup(
                "QUALITY",
                "Quality",
                100,
                0,
                GroupAggregation.AVERAGE,
                true
            )),
            List.of(evaluatorWeight(
                "CHECK_A",
                A,
                "QUALITY",
                100,
                EvaluatorAggregation.AVERAGE,
                true
            )),
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            BigDecimal.ONE,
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
        ScoreFormulaDefinition effective =
            com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaDefinitionFactory.assignUnassignedEvaluators(
                    definition,
                    List.of(
                        new EvaluatorSelection("CHECK_A", A),
                        new EvaluatorSelection("CHECK_B", B)
                    ),
                    Set.of()
                );

        var result = PushNumericRowScoreCalculator.calculate(
            new ScoreFormulaSnapshot(
                FORMULA_SNAPSHOT_VERSION,
                FORMULA_ENGINE_VERSION,
                effective,
                "f".repeat(64)
            ),
            List.of(
                completed("CHECK_A", A, "0.8"),
                completed("CHECK_B", B, "0.2")
            )
        );

        assertThat(effective.groups())
            .extracting(ScoreGroup::weight)
            .containsExactly(99);
        assertThat(result.score()).isEqualByComparingTo("0.794");
        assertThat(result.coverage()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evaluatorContributions())
            .extracting(EvaluatorContribution::evaluatorCode)
            .containsExactly("CHECK_A", "CHECK_B");
    }

    @Test
    void groupAggregationControlsScoreAndExplainedContributors() {
        List<EvaluatorWeight> weights = List.of(
            evaluatorWeight("CHECK_A", A, "QUALITY", 25, EvaluatorAggregation.AVERAGE, true),
            evaluatorWeight("CHECK_B", B, "QUALITY", 75, EvaluatorAggregation.AVERAGE, true)
        );
        Map<String, BigDecimal> scores = Map.of(
            "CHECK_A", new BigDecimal("0.2"),
            "CHECK_B", new BigDecimal("0.8")
        );

        var average = PushNumericRowScoreCalculator.calculatePreview(
            formula(
                MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
                "1",
                List.of(scoreGroup(
                    "QUALITY",
                    "Quality",
                    100,
                    0,
                    GroupAggregation.AVERAGE,
                    true
                )),
                weights
            ),
            scores
        );
        var maximum = PushNumericRowScoreCalculator.calculatePreview(
            formula(
                MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
                "1",
                List.of(scoreGroup(
                    "QUALITY",
                    "Quality",
                    100,
                    0,
                    GroupAggregation.MAXIMUM,
                    true
                )),
                weights
            ),
            scores
        );
        var minimum = PushNumericRowScoreCalculator.calculatePreview(
            formula(
                MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
                "1",
                List.of(scoreGroup(
                    "QUALITY",
                    "Quality",
                    100,
                    0,
                    GroupAggregation.MINIMUM,
                    true
                )),
                weights
            ),
            scores
        );

        assertThat(average.score()).isEqualByComparingTo("0.65");
        assertThat(average.evaluatorContributions())
            .extracting(EvaluatorContribution::weightedContribution)
            .containsExactly(
                new BigDecimal("0.05"),
                new BigDecimal("0.6")
            );

        assertThat(maximum.score()).isEqualByComparingTo("0.8");
        assertThat(maximum.evaluatorContributions().get(0).weightedContribution())
            .isNull();
        assertThat(maximum.evaluatorContributions().get(1).weightedContribution())
            .isEqualByComparingTo("0.8");

        assertThat(minimum.score()).isEqualByComparingTo("0.2");
        assertThat(minimum.evaluatorContributions().get(0).weightedContribution())
            .isEqualByComparingTo("0.2");
        assertThat(minimum.evaluatorContributions().get(1).weightedContribution())
            .isNull();
    }

    @Test
    void localBandOverridesClassifyGroupsAndEvaluatorsAtInclusiveBoundaries() {
        ScoreFormulaSnapshot base = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(scoreGroup(
                "QUALITY",
                "Quality",
                100,
                0,
                GroupAggregation.AVERAGE,
                true
            )),
            List.of(evaluatorWeight(
                "CHECK_A",
                A,
                "QUALITY",
                100,
                EvaluatorAggregation.AVERAGE,
                true
            ))
        );
        ScoreFormulaDefinition definition = new ScoreFormulaDefinition(
            base.definition().schemaVersion(),
            base.definition().reducer(),
            base.definition().groups(),
            base.definition().evaluatorWeights(),
            base.definition().missingResultPolicy(),
            base.definition().minimumCoverage(),
            base.definition().displayBands(),
            base.definition().roundingPolicy(),
            List.of(
                new ScoreBandOverride(
                    ScoreBandScope.GROUP,
                    "QUALITY",
                    new BigDecimal("0.10"),
                    new BigDecimal("0.40"),
                    new BigDecimal("0.90")
                ),
                new ScoreBandOverride(
                    ScoreBandScope.EVALUATOR,
                    "CHECK_A",
                    new BigDecimal("0.05"),
                    new BigDecimal("0.30"),
                    new BigDecimal("0.80")
                )
            )
        );
        ScoreFormulaSnapshot overridden = new ScoreFormulaSnapshot(
            base.snapshotVersion(),
            base.engineVersion(),
            definition,
            "f".repeat(64)
        );

        var yellow = PushNumericRowScoreCalculator.calculatePreview(
            overridden,
            Map.of("CHECK_A", new BigDecimal("0.40"))
        );
        assertThat(yellow.localBandCodes()).containsEntry(
            "GROUP:QUALITY",
            "MEDIUM"
        ).containsEntry("EVALUATOR:CHECK_A", "MEDIUM");

        var green = PushNumericRowScoreCalculator.calculatePreview(
            overridden,
            Map.of("CHECK_A", new BigDecimal("0.90"))
        );
        assertThat(green.localBandCodes()).containsEntry(
            "GROUP:QUALITY",
            "HIGH"
        ).containsEntry("EVALUATOR:CHECK_A", "HIGH");

        var red = PushNumericRowScoreCalculator.calculatePreview(
            overridden,
            Map.of("CHECK_A", new BigDecimal("0.29"))
        );
        assertThat(red.localBandCodes()).containsEntry(
            "GROUP:QUALITY",
            "LOW"
        ).containsEntry("EVALUATOR:CHECK_A", "LOW");

        var audit = PushNumericAuditScoreCalculator.calculateAudit(
            overridden,
            List.of(new AuditRowScore(UUID.randomUUID(), yellow))
        );
        assertThat(audit.localBandCodes()).containsEntry(
            "GROUP:QUALITY",
            "MEDIUM"
        );
    }

    @Test
    void localBandOverrideRejectsInvalidOrderAndOneAsGreenLowerBound() {
        assertThatThrownBy(() -> new ScoreBandOverride(
            ScoreBandScope.GROUP,
            "QUALITY",
            new BigDecimal("0.60"),
            new BigDecimal("0.40"),
            new BigDecimal("0.80")
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("0 <= red <= yellow <= green < 1");

        assertThatThrownBy(() -> new ScoreBandOverride(
            ScoreBandScope.GROUP,
            "QUALITY",
            BigDecimal.ZERO,
            new BigDecimal("0.40"),
            BigDecimal.ONE
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("0 <= red <= yellow <= green < 1");
    }

    @Test
    void disabledStandaloneEvaluatorIsOptionalAndLeavesNoFormulaArtifacts() {
        ScoreFormulaSnapshot formula = formula(
            FORMULA_SCHEMA_VERSION,
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(),
            List.of(
                evaluatorWeight(
                    "ACTIVE_CHECK",
                    A,
                    null,
                    70,
                    EvaluatorAggregation.AVERAGE,
                    true,
                    true
                ),
                evaluatorWeight(
                    "DISABLED_CHECK",
                    B,
                    null,
                    30,
                    EvaluatorAggregation.AVERAGE,
                    true,
                    false
                )
            ),
            List.of(new ScoreBandOverride(
                ScoreBandScope.EVALUATOR,
                "DISABLED_CHECK",
                BigDecimal.ZERO,
                new BigDecimal("0.40"),
                new BigDecimal("0.80")
            ))
        );

        var rowWithoutDisabledResult = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(completed("ACTIVE_CHECK", A, "0.4"))
        );
        var row = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(
                completed("ACTIVE_CHECK", A, "0.4"),
                completed("DISABLED_CHECK", A, "0"),
                completed("DISABLED_CHECK", B, "1")
            )
        );
        var preview = PushNumericRowScoreCalculator.calculatePreview(
            formula,
            Map.of(
                "ACTIVE_CHECK", new BigDecimal("0.4"),
                "DISABLED_CHECK", BigDecimal.ONE
            )
        );
        EvaluatorResultEnvelope staleDisabled = completed(
            "DISABLED_CHECK",
            B,
            "1"
        ).withFormulaContribution(new EvaluatorContribution(
            "DISABLED_CHECK",
            B,
            null,
            EvaluatorApplicability.APPLICABLE,
            EvaluatorExecutionStatus.COMPLETED,
            new BigDecimal("0.3"),
            new BigDecimal("0.3"),
            BigDecimal.ONE,
            new BigDecimal("0.3"),
            true
        ));
        List<EvaluatorResultEnvelope> attached =
            PushNumericRowScoreCalculator.attachContributions(
                List.of(completed("ACTIVE_CHECK", A, "0.4"), staleDisabled),
                row
            );

        assertThat(row.score()).isEqualByComparingTo("0.4");
        assertThat(row.coverage()).isEqualByComparingTo("1");
        assertThat(row.applicableWeight()).isEqualByComparingTo("0.7");
        assertThat(row.completedWeight()).isEqualByComparingTo("0.7");
        assertThat(rowWithoutDisabledResult.score())
            .isEqualByComparingTo(row.score());
        assertThat(rowWithoutDisabledResult.coverage())
            .isEqualByComparingTo(row.coverage());
        assertThat(row.evaluatorContributions())
            .extracting(contribution -> contribution.evaluatorCode())
            .containsExactly("ACTIVE_CHECK");
        assertThat(row.localBandCodes())
            .doesNotContainKey("EVALUATOR:DISABLED_CHECK");
        assertThat(preview.score()).isEqualByComparingTo("0.4");
        assertThat(preview.evaluatorContributions())
            .extracting(contribution -> contribution.evaluatorCode())
            .containsExactly("ACTIVE_CHECK");
        assertThat(attached.get(1).scoreContribution()).isNull();
        assertThat(attached.get(1).scoreGroupId()).isNull();
        assertThat(attached.get(1).configuredFormulaWeight()).isNull();
        assertThat(attached.get(1).effectiveFormulaWeight()).isNull();
        assertThat(attached.get(1).weightedFormulaContribution()).isNull();
    }

    @Test
    void disabledGroupCascadesToEnabledMembersAndAuditOutput() {
        ScoreFormulaSnapshot formula = formula(
            FORMULA_SCHEMA_VERSION,
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(
                scoreGroup(
                    "ACTIVE_GROUP",
                    "Active",
                    60,
                    0,
                    GroupAggregation.AVERAGE,
                    true,
                    true
                ),
                scoreGroup(
                    "DISABLED_GROUP",
                    "Disabled",
                    40,
                    1,
                    GroupAggregation.AVERAGE,
                    true,
                    false
                )
            ),
            List.of(
                evaluatorWeight(
                    "ACTIVE_CHECK",
                    A,
                    "ACTIVE_GROUP",
                    100,
                    EvaluatorAggregation.AVERAGE,
                    true,
                    true
                ),
                evaluatorWeight(
                    "CASCADED_CHECK",
                    B,
                    "DISABLED_GROUP",
                    100,
                    EvaluatorAggregation.AVERAGE,
                    true,
                    true
                )
            ),
            List.of(
                new ScoreBandOverride(
                    ScoreBandScope.GROUP,
                    "DISABLED_GROUP",
                    BigDecimal.ZERO,
                    new BigDecimal("0.40"),
                    new BigDecimal("0.80")
                ),
                new ScoreBandOverride(
                    ScoreBandScope.EVALUATOR,
                    "CASCADED_CHECK",
                    BigDecimal.ZERO,
                    new BigDecimal("0.40"),
                    new BigDecimal("0.80")
                )
            )
        );

        var row = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(completed("ACTIVE_CHECK", A, "0.8"))
        );
        var audit = PushNumericAuditScoreCalculator.calculateAudit(
            formula,
            List.of(new AuditRowScore(UUID.randomUUID(), row))
        );

        assertThat(row.score()).isEqualByComparingTo("0.8");
        assertThat(row.coverage()).isEqualByComparingTo("1");
        assertThat(row.groups())
            .extracting(group -> group.groupId())
            .containsExactly("ACTIVE_GROUP");
        assertThat(row.evaluatorContributions())
            .extracting(contribution -> contribution.evaluatorCode())
            .containsExactly("ACTIVE_CHECK");
        assertThat(row.localBandCodes())
            .doesNotContainKey("GROUP:DISABLED_GROUP")
            .doesNotContainKey("EVALUATOR:CASCADED_CHECK");
        assertThat(audit.groups())
            .extracting(group -> group.groupId())
            .containsExactly("ACTIVE_GROUP");
        assertThat(audit.localBandCodes())
            .doesNotContainKey("GROUP:DISABLED_GROUP");
    }

    @Test
    void disabledCheckInsideEnabledGroupIsAbsentFromCoverageAndLocalBands() {
        ScoreFormulaSnapshot formula = formula(
            FORMULA_SCHEMA_VERSION,
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(scoreGroup(
                "QUALITY",
                "Quality",
                100,
                0,
                GroupAggregation.AVERAGE,
                true,
                true
            )),
            List.of(
                evaluatorWeight(
                    "ACTIVE_CHECK",
                    A,
                    "QUALITY",
                    50,
                    EvaluatorAggregation.AVERAGE,
                    true,
                    true
                ),
                evaluatorWeight(
                    "DISABLED_CHECK",
                    B,
                    "QUALITY",
                    50,
                    EvaluatorAggregation.AVERAGE,
                    true,
                    false
                )
            ),
            List.of(new ScoreBandOverride(
                ScoreBandScope.EVALUATOR,
                "DISABLED_CHECK",
                BigDecimal.ZERO,
                new BigDecimal("0.40"),
                new BigDecimal("0.80")
            ))
        );

        var row = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(
                completed("ACTIVE_CHECK", A, "0.4"),
                completed("DISABLED_CHECK", A, "0"),
                completed("DISABLED_CHECK", B, "1")
            )
        );

        assertThat(row.score()).isEqualByComparingTo("0.4");
        assertThat(row.coverage()).isEqualByComparingTo("1");
        assertThat(row.applicableWeight()).isEqualByComparingTo("0.5");
        assertThat(row.completedWeight()).isEqualByComparingTo("0.5");
        assertThat(row.groups()).singleElement()
            .satisfies(group -> {
                assertThat(group.score()).isEqualByComparingTo("0.4");
                assertThat(group.applicableWeight())
                    .isEqualByComparingTo("0.5");
            });
        assertThat(row.evaluatorContributions())
            .extracting(contribution -> contribution.evaluatorCode())
            .containsExactly("ACTIVE_CHECK");
        assertThat(row.localBandCodes())
            .doesNotContainKey("EVALUATOR:DISABLED_CHECK");
    }

    @Test
    void disabledCheckDoesNotChangeAuditCoverageOrAggregationDenominators() {
        ScoreFormulaSnapshot formula = formula(
            FORMULA_SCHEMA_VERSION,
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "0.75",
            List.of(scoreGroup(
                "QUALITY",
                "Quality",
                100,
                0,
                GroupAggregation.AVERAGE,
                true,
                true
            )),
            List.of(
                evaluatorWeight(
                    "CHECK_A",
                    A,
                    "QUALITY",
                    40,
                    EvaluatorAggregation.AVERAGE,
                    true,
                    true
                ),
                evaluatorWeight(
                    "CHECK_B",
                    B,
                    "QUALITY",
                    40,
                    EvaluatorAggregation.AVERAGE,
                    true,
                    true
                ),
                evaluatorWeight(
                    "DISABLED_CHECK",
                    C,
                    "QUALITY",
                    20,
                    EvaluatorAggregation.MAXIMUM,
                    true,
                    false
                )
            ),
            List.of()
        );
        var first = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "0.2"),
                completed("CHECK_B", B, "0.8"),
                completed("DISABLED_CHECK", C, "0.99")
            )
        );
        var second = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "0.2"),
                timedOut("CHECK_B", B),
                completed("DISABLED_CHECK", C, "0")
            )
        );

        assertThat(first.score()).isEqualByComparingTo("0.5");
        assertThat(second.score()).isEqualByComparingTo("0.2");
        assertThat(first.evaluatorContributions())
            .extracting(contribution -> contribution.evaluatorCode())
            .containsExactly("CHECK_A", "CHECK_B");
        var audit = PushNumericAuditScoreCalculator.calculateAudit(
            formula,
            List.of(
                new AuditRowScore(UUID.randomUUID(), first),
                new AuditRowScore(UUID.randomUUID(), second)
            )
        );
        var auditWithMissingRow = PushNumericAuditScoreCalculator.calculateAudit(
            formula,
            List.of(
                new AuditRowScore(UUID.randomUUID(), first),
                new AuditRowScore(UUID.randomUUID(), second),
                new AuditRowScore(UUID.randomUUID(), null)
            )
        );

        assertThat(audit.score()).isEqualByComparingTo("0.35");
        assertThat(audit.coverage()).isEqualByComparingTo("0.75");
        assertThat(audit.applicableWeight()).isEqualByComparingTo("0.8");
        assertThat(audit.failedWeight()).isEqualByComparingTo("0.2");
        assertThat(audit.groups()).singleElement().satisfies(group -> {
            assertThat(group.score()).isEqualByComparingTo("0.35");
            assertThat(group.coverage()).isEqualByComparingTo("0.75");
            assertThat(group.applicableWeight()).isEqualByComparingTo("0.8");
            assertThat(group.failedWeight()).isEqualByComparingTo("0.2");
        });
        assertThat(auditWithMissingRow.coverage())
            .isEqualByComparingTo("0.5");
        assertThat(auditWithMissingRow.applicableWeight())
            .isEqualByComparingTo("0.8");
        assertThat(auditWithMissingRow.failedWeight())
            .isEqualByComparingTo("0.4");
        assertThat(auditWithMissingRow.groups()).singleElement()
            .satisfies(group -> {
                assertThat(group.applicableWeight())
                    .isEqualByComparingTo("0.8");
                assertThat(group.failedWeight())
                    .isEqualByComparingTo("0.4");
            });
    }

    @Test
    void historicalV2NullEnabledValuesRemainEnabled() {
        ScoreFormulaSnapshot formula = formula(
            "push-profile-score-formula-v2",
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(scoreGroup(
                "QUALITY",
                "Quality",
                100,
                0,
                GroupAggregation.AVERAGE,
                true,
                null
            )),
            List.of(evaluatorWeight(
                "CHECK_A",
                A,
                "QUALITY",
                100,
                EvaluatorAggregation.AVERAGE,
                true,
                null
            )),
            List.of()
        );

        var row = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(completed("CHECK_A", A, "0.75"))
        );

        assertThat(row.score()).isEqualByComparingTo("0.75");
        assertThat(row.coverage()).isEqualByComparingTo("1");
        assertThat(row.groups()).singleElement()
            .extracting(group -> group.groupId())
            .isEqualTo("QUALITY");
        assertThat(row.evaluatorContributions())
            .extracting(contribution -> contribution.evaluatorCode())
            .containsExactly("CHECK_A");
    }

    @Test
    void excludedEvaluatorRemainsInExecutionInputButDoesNotAffectRowOrAudit() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(scoreGroup(
                "QUALITY",
                "Quality",
                100,
                0,
                GroupAggregation.AVERAGE,
                true
            )),
            List.of(
                evaluatorWeight(
                    "CHECK_A",
                    A,
                    "QUALITY",
                    50,
                    EvaluatorAggregation.AVERAGE,
                    true
                ),
                evaluatorWeight(
                    "CHECK_B",
                    B,
                    "QUALITY",
                    50,
                    EvaluatorAggregation.AVERAGE,
                    false
                )
            )
        );

        var first = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "0.2"),
                completed("CHECK_B", B, "0.9")
            )
        );
        var second = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "0.4"),
                completed("CHECK_B", B, "0.1")
            )
        );

        assertThat(first.score()).isEqualByComparingTo("0.2");
        assertThat(first.coverage()).isEqualByComparingTo("1");
        assertThat(first.evaluatorContributions())
            .filteredOn(contribution ->
                contribution.evaluatorCode().equals("CHECK_B")
            )
            .singleElement()
            .satisfies(contribution -> {
                assertThat(contribution.participatesInCalculation())
                    .isFalse();
                assertThat(contribution.rawScore())
                    .isEqualByComparingTo("0.9");
                assertThat(contribution.effectiveWeight()).isNull();
                assertThat(contribution.weightedContribution()).isNull();
            });

        assertThat(second.score()).isEqualByComparingTo("0.4");
        var audit = PushNumericAuditScoreCalculator.calculateAudit(
            formula,
            List.of(
                new AuditRowScore(UUID.randomUUID(), first),
                new AuditRowScore(UUID.randomUUID(), second)
            )
        );
        assertThat(audit.score()).isEqualByComparingTo("0.3");
        assertThat(audit.coverage()).isEqualByComparingTo("1");
    }

    @Test
    void excludedGroupLeavesItsChecksAvailableButRemovesGroupFromScore() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(scoreGroup(
                "QUALITY",
                "Quality",
                100,
                0,
                GroupAggregation.AVERAGE,
                false
            )),
            List.of(evaluatorWeight(
                "CHECK_A",
                A,
                "QUALITY",
                100,
                EvaluatorAggregation.AVERAGE,
                true
            ))
        );

        var result = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(completed("CHECK_A", A, "0.8"))
        );

        assertThat(result.score()).isNull();
        assertThat(result.state()).isEqualTo(ScoreState.UNAVAILABLE);
        assertThat(result.effectiveScoreWeight())
            .isEqualByComparingTo("0");
        assertThat(result.groups()).singleElement().satisfies(group -> {
            assertThat(group.score()).isNull();
            assertThat(group.applicableWeight())
                .isEqualByComparingTo("0");
        });
        assertThat(result.evaluatorContributions()).singleElement()
            .satisfies(contribution -> {
                assertThat(contribution.rawScore())
                    .isEqualByComparingTo("0.8");
                assertThat(contribution.participatesInCalculation())
                    .isFalse();
            });
    }

    @Test
    void percentileGroupAggregationUsesNearestRankAndSelectedContributors() {
        List<EvaluatorWeight> weights = List.of(
            evaluatorWeight("CHECK_A", A, "QUALITY", 34, EvaluatorAggregation.AVERAGE, true),
            evaluatorWeight("CHECK_B", B, "QUALITY", 33, EvaluatorAggregation.AVERAGE, true),
            evaluatorWeight("CHECK_C", C, "QUALITY", 33, EvaluatorAggregation.AVERAGE, true)
        );
        Map<String, BigDecimal> scores = Map.of(
            "CHECK_A", new BigDecimal("0.1"),
            "CHECK_B", new BigDecimal("0.5"),
            "CHECK_C", new BigDecimal("0.9")
        );
        Map<GroupAggregation, BigDecimal> expectedScores = Map.of(
            GroupAggregation.P50, new BigDecimal("0.5"),
            GroupAggregation.P95, new BigDecimal("0.9"),
            GroupAggregation.P99, new BigDecimal("0.9")
        );
        Map<GroupAggregation, String> expectedContributors = Map.of(
            GroupAggregation.P50, "CHECK_B",
            GroupAggregation.P95, "CHECK_C",
            GroupAggregation.P99, "CHECK_C"
        );

        expectedScores.forEach((aggregation, expectedScore) -> {
            var result = PushNumericRowScoreCalculator.calculatePreview(
                formula(
                    MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
                    "1",
                    List.of(scoreGroup(
                        "QUALITY",
                        "Quality",
                        100,
                        0,
                        aggregation,
                        true
                    )),
                    weights
                ),
                scores
            );

            assertThat(result.score()).isEqualByComparingTo(expectedScore);
            assertThat(result.evaluatorContributions())
                .filteredOn(contribution -> contribution.weightedContribution() != null)
                .extracting(EvaluatorContribution::evaluatorCode)
                .containsExactly(expectedContributors.get(aggregation));
        });
    }

    @Test
    void keepsSelectedAdvisoryEvaluatorOutsideFormulaAndCoverage() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(scoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true)),
            List.of(evaluatorWeight("CHECK_A", A, "QUALITY", 100, EvaluatorAggregation.AVERAGE, true))
        );
        List<EvaluatorResultEnvelope> evaluatorResults = List.of(
            completed("CHECK_A", A, "0.8"),
            completed("CHECK_B", B, "0.1")
        );

        var score = PushNumericRowScoreCalculator.calculate(
            formula,
            evaluatorResults
        );
        var persisted = PushNumericRowScoreCalculator.attachContributions(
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
            List.of(scoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true)),
            List.of(
                evaluatorWeight("CHECK_A", A, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true),
                evaluatorWeight("CHECK_B", B, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true)
            )
        );

        var result = PushNumericRowScoreCalculator.calculate(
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
            List.of(scoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true)),
            List.of(
                evaluatorWeight("CHECK_A", A, "QUALITY", 34, EvaluatorAggregation.AVERAGE, true),
                evaluatorWeight("CHECK_B", B, "QUALITY", 33, EvaluatorAggregation.AVERAGE, true),
                evaluatorWeight("CHECK_C", C, "QUALITY", 33, EvaluatorAggregation.AVERAGE, true)
            )
        );

        List<EvaluatorResultEnvelope> evaluatorResults = List.of(
            completed("CHECK_A", A, "0.3333"),
            completed("CHECK_B", B, "0.7777"),
            timedOut("CHECK_C", C)
        );
        var result = PushNumericRowScoreCalculator.calculate(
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
        var persisted = PushNumericRowScoreCalculator.attachContributions(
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
            List.of(scoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true)),
            List.of(
                evaluatorWeight("CHECK_A", A, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true),
                evaluatorWeight("CHECK_B", B, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true)
            )
        );

        var result = PushNumericRowScoreCalculator.calculate(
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
            List.of(scoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true)),
            List.of(
                evaluatorWeight("CHECK_A", A, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true),
                evaluatorWeight("CHECK_B", B, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true)
            )
        );

        var result = PushNumericRowScoreCalculator.calculate(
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
            List.of(scoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true)),
            List.of(
                evaluatorWeight("CHECK_A", A, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true),
                evaluatorWeight("CHECK_B", B, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true)
            )
        );

        var result = PushNumericRowScoreCalculator.calculate(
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
            List.of(scoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true)),
            List.of(evaluatorWeight("CHECK_A", A, "QUALITY", 100, EvaluatorAggregation.AVERAGE, true))
        );

        assertThatThrownBy(() -> PushNumericRowScoreCalculator.calculate(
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
            List.of(scoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true)),
            List.of(
                evaluatorWeight("CHECK_A", A, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true),
                evaluatorWeight("CHECK_B", B, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true)
            )
        );
        var first = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "1"),
                timedOut("CHECK_B", B)
            )
        );
        var second = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "0"),
                completed("CHECK_B", B, "1")
            )
        );

        var audit = PushNumericAuditScoreCalculator.calculateAudit(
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
    void evaluatorAggregationControlsTheAuditScoreAcrossRows() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "1",
            List.of(scoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true)),
            List.of(
                evaluatorWeight(
                    "CHECK_A",
                    A,
                    "QUALITY",
                    50,
                    EvaluatorAggregation.MAXIMUM,
                    true
                ),
                evaluatorWeight(
                    "CHECK_B",
                    B,
                    "QUALITY",
                    50,
                    EvaluatorAggregation.MINIMUM,
                    true
                )
            )
        );
        var first = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "0.2"),
                completed("CHECK_B", B, "0.8")
            )
        );
        var second = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(
                completed("CHECK_A", A, "0.9"),
                completed("CHECK_B", B, "0.9")
            )
        );

        var audit = PushNumericAuditScoreCalculator.calculateAudit(
            formula,
            List.of(
                new AuditRowScore(UUID.randomUUID(), first),
                new AuditRowScore(UUID.randomUUID(), second)
            )
        );

        assertThat(audit.score()).isEqualByComparingTo("0.85");
        assertThat(audit.displayScore()).isEqualByComparingTo("85");
        assertThat(audit.groups()).singleElement()
            .extracting(group -> group.score())
            .isEqualTo(new BigDecimal("0.85"));
    }

    @Test
    void percentileEvaluatorAggregationUsesNearestRankAcrossAuditRows() {
        Map<EvaluatorAggregation, BigDecimal> expectedScores = Map.of(
            EvaluatorAggregation.P50, new BigDecimal("0.5"),
            EvaluatorAggregation.P95, new BigDecimal("0.9"),
            EvaluatorAggregation.P99, new BigDecimal("0.9")
        );

        expectedScores.forEach((aggregation, expectedScore) -> {
            ScoreFormulaSnapshot formula = formula(
                MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
                "1",
                List.of(scoreGroup(
                    "QUALITY",
                    "Quality",
                    100,
                    0,
                    GroupAggregation.AVERAGE,
                    true
                )),
                List.of(evaluatorWeight(
                    "CHECK_A",
                    A,
                    "QUALITY",
                    100,
                    aggregation,
                    true
                ))
            );
            var first = PushNumericRowScoreCalculator.calculate(
                formula,
                List.of(completed("CHECK_A", A, "0.1"))
            );
            var second = PushNumericRowScoreCalculator.calculate(
                formula,
                List.of(completed("CHECK_A", A, "0.5"))
            );
            var third = PushNumericRowScoreCalculator.calculate(
                formula,
                List.of(completed("CHECK_A", A, "0.9"))
            );

            var audit = PushNumericAuditScoreCalculator.calculateAudit(
                formula,
                List.of(
                    new AuditRowScore(UUID.randomUUID(), first),
                    new AuditRowScore(UUID.randomUUID(), second),
                    new AuditRowScore(UUID.randomUUID(), third)
                )
            );

            assertThat(audit.score()).isEqualByComparingTo(expectedScore);
            assertThat(audit.groups()).singleElement()
                .extracting(group -> group.score())
                .isEqualTo(expectedScore);
        });
    }

    @Test
    void missingRowSnapshotCannotDisappearFromAuditDenominator() {
        ScoreFormulaSnapshot formula = formula(
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            "0.75",
            List.of(scoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true)),
            List.of(evaluatorWeight("CHECK_A", A, "QUALITY", 100, EvaluatorAggregation.AVERAGE, true))
        );
        var completed = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(completed("CHECK_A", A, "1"))
        );

        var audit = PushNumericAuditScoreCalculator.calculateAudit(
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
            List.of(scoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true)),
            List.of(evaluatorWeight("CHECK_A", A, "QUALITY", 100, EvaluatorAggregation.AVERAGE, true))
        );
        var completed = PushNumericRowScoreCalculator.calculate(
            formula,
            List.of(completed("CHECK_A", A, "1"))
        );

        var audit = PushNumericAuditScoreCalculator.calculateAudit(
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
        return formula(
            FORMULA_SCHEMA_VERSION,
            missingPolicy,
            minimumCoverage,
            groups,
            weights,
            List.of()
        );
    }

    private static ScoreFormulaSnapshot formula(
        String schemaVersion,
        MissingResultPolicy missingPolicy,
        String minimumCoverage,
        List<ScoreGroup> groups,
        List<EvaluatorWeight> weights,
        List<ScoreBandOverride> scoreBandOverrides
    ) {
        return new ScoreFormulaSnapshot(
            FORMULA_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            new ScoreFormulaDefinition(
                schemaVersion,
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
                new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1),
                scoreBandOverrides
            ),
            "f".repeat(64)
        );
    }

    private static ScoreGroup scoreGroup(
        String groupId,
        String label,
        int weight,
        int order,
        GroupAggregation aggregation,
        Boolean participatesInCalculation
    ) {
        return scoreGroup(
            groupId,
            label,
            weight,
            order,
            aggregation,
            participatesInCalculation,
            true
        );
    }

    private static ScoreGroup scoreGroup(
        String groupId,
        String label,
        int weight,
        int order,
        GroupAggregation aggregation,
        Boolean participatesInCalculation,
        Boolean enabled
    ) {
        return new ScoreGroup(
            groupId,
            label,
            weight,
            order,
            aggregation,
            participatesInCalculation,
            enabled
        );
    }

    private static EvaluatorWeight evaluatorWeight(
        String evaluatorCode,
        UUID evaluatorVersionId,
        String groupId,
        int weight,
        EvaluatorAggregation aggregation,
        Boolean participatesInCalculation
    ) {
        return evaluatorWeight(
            evaluatorCode,
            evaluatorVersionId,
            groupId,
            weight,
            aggregation,
            participatesInCalculation,
            true
        );
    }

    private static EvaluatorWeight evaluatorWeight(
        String evaluatorCode,
        UUID evaluatorVersionId,
        String groupId,
        int weight,
        EvaluatorAggregation aggregation,
        Boolean participatesInCalculation,
        Boolean enabled
    ) {
        return new EvaluatorWeight(
            evaluatorCode,
            evaluatorVersionId,
            groupId,
            weight,
            aggregation,
            participatesInCalculation,
            enabled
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
