package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.scoring.PushSoftScoringPort;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.*;

import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.*;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaDefinitionFactory.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** Native engine/aggregator checks; all synthetic inputs remain in memory. */
class PushScoreZoneActionsTest {
    private final PushDecisionPolicyScenarioEvaluator evaluator =
        new PushDecisionPolicyScenarioEvaluator(new PushEvaluationAggregator(mock(PushSoftScoringPort.class)));

    @ParameterizedTest(name = "zone matrix case {index}")
    @MethodSource("matrix")
    void appliesOnlyTheMatchingZoneAndNeverWeakensTheVerdict(
        ScoreZoneScope scope, ScoreQualityZone zone, ScoreZoneAction action, String value
    ) throws Exception {
        var rule = new ScoreZoneRule(scope, zone, action);
        var result = evaluate(formula(false, MissingResultPolicy.EXCLUDE_WITH_COVERAGE, List.of()),
            List.of(rule), List.of(cell("A", value), cell("B", value)), ScenarioSignals.none());
        BigDecimal score = new BigDecimal(value);
        ScoreQualityZone actual = score.compareTo(new BigDecimal("0.5")) < 0 ? ScoreQualityZone.LOW
            : score.compareTo(new BigDecimal("0.8")) < 0 ? ScoreQualityZone.MEDIUM : ScoreQualityZone.HIGH;
        Verdict base = score.compareTo(new BigDecimal("0.65")) < 0 ? Verdict.REVIEW
            : score.compareTo(new BigDecimal("0.8")) < 0 ? Verdict.WARN : Verdict.PASS;
        Verdict expected = actual == zone ? Verdict.worst(base, Verdict.valueOf(action.name())) : base;
        var outcome = result.rowDecision().provenance();
        assertThat(result.rowDecision().decision().verdict()).isEqualTo(expected);
        assertThat(outcome.zoneEvaluations()).hasSize(actual != zone ? 0 : scope == ScoreZoneScope.EVALUATOR ? 2 : 1);
        assertThat(outcome.zoneEvaluations()).allSatisfy(item -> {
            assertThat(item.scope()).isEqualTo(scope);
            assertThat(item.zone()).isEqualTo(zone);
            assertThat(item.action()).isEqualTo(action);
        });
        assertThat(outcome.decisionSources()).doesNotContain(DecisionPolicySource.PROFILE_HARD_GATE);
        ObjectMapper mapper = new ObjectMapper();
        assertThat(mapper.readValue(mapper.writeValueAsBytes(outcome), RowDecisionProvenance.class)).isEqualTo(outcome);
    }

    static Stream<Arguments> matrix() {
        return Arrays.stream(ScoreZoneScope.values()).flatMap(scope ->
            Arrays.stream(ScoreQualityZone.values()).flatMap(zone ->
                Arrays.stream(ScoreZoneAction.values()).flatMap(action ->
                    Stream.of("0", "0.4999", "0.5", "0.7999", "0.8", "1")
                        .map(score -> Arguments.of(scope, zone, action, score)))));
    }

    @Test
    void usesLocalBoundariesAndRecordsTheTargets() {
        var formula = formula(false, MissingResultPolicy.EXCLUDE_WITH_COVERAGE, List.of(
            new ScoreBandOverride(ScoreBandScope.GROUP, "QUALITY", BigDecimal.ZERO, new BigDecimal("0.2"), new BigDecimal("0.7")),
            new ScoreBandOverride(ScoreBandScope.EVALUATOR, "A", BigDecimal.ZERO, new BigDecimal("0.6"), new BigDecimal("0.9"))));
        var result = evaluate(formula, List.of(
            new ScoreZoneRule(ScoreZoneScope.GROUP, ScoreQualityZone.HIGH, ScoreZoneAction.BLOCK),
            new ScoreZoneRule(ScoreZoneScope.EVALUATOR, ScoreQualityZone.MEDIUM, ScoreZoneAction.REVIEW)),
            List.of(cell("A", "0.75"), cell("B", "0.75")), ScenarioSignals.none());
        assertThat(result.rowDecision().provenance().zoneEvaluations())
            .extracting(item -> item.scope() + ":" + item.target() + ":" + item.zone())
            .containsExactly("GROUP:QUALITY:HIGH", "EVALUATOR:A:MEDIUM", "EVALUATOR:B:MEDIUM");
        assertThat(result.rowDecision().decision().verdict()).isEqualTo(Verdict.BLOCK);
    }

    @Test
    void ignoresExcludedChecksAndMembersOfDisabledGroups() {
        var result = evaluate(formula(true, MissingResultPolicy.EXCLUDE_WITH_COVERAGE, List.of()),
            lowBlockRules(), List.of(cell("A", "1"), cell("B", "1"), cell("OFF", "0"), cell("IGNORED", "0")),
            ScenarioSignals.none());
        assertThat(result.rowDecision().provenance().zoneEvaluations()).isEmpty();
        assertThat(result.rowDecision().decision().verdict()).isEqualTo(Verdict.PASS);
    }

    @ParameterizedTest(name = "unavailable execution case {index}")
    @EnumSource(value = ScenarioExecutionState.class, names = {"COMPLETED"}, mode = EnumSource.Mode.EXCLUDE)
    void doesNotInterpretMissingOrFailedResultsAsRed(ScenarioExecutionState state) {
        var result = evaluate(formula(false, MissingResultPolicy.EXCLUDE_WITH_COVERAGE, List.of()), lowBlockRules(),
            List.of(new ScenarioEvaluatorCell("A", id("A"), state, null),
                new ScenarioEvaluatorCell("B", id("B"), state, null)), ScenarioSignals.none());
        assertThat(result.rowDecision().provenance().zoneEvaluations()).isEmpty();
        assertThat(result.rowDecision().decision().verdict()).isEqualTo(Verdict.REVIEW);
    }

    @Test
    void aNonScoringCheckCanBlockOnlyThroughItsExplicitFloor() {
        var formula = formula(false, MissingResultPolicy.EXCLUDE_WITH_COVERAGE, List.of());
        var cells = List.of(cell("A", "1"), cell("B", "1"), cell("EXTRA", "0"));
        assertThat(evaluate(formula, lowBlockRules(), cells, ScenarioSignals.none()).rowDecision().decision().verdict())
            .isEqualTo(Verdict.PASS);
        var base = policy(lowBlockRules());
        var withFloor = new ScoreDecisionPolicy(base.schemaVersion(), base.rowVerdictBands(), List.of(
            new ScoreFloorRule(ScoreFloorScope.EVALUATOR, List.of("EXTRA"), new BigDecimal("0.5"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL, ReviewAction.REVIEW, true, true)),
            base.incompleteResultAction(), base.batchPolicy(), base.platformHardGatePolicyVersion(), base.zoneRules());
        var result = evaluator.evaluate(formula, new ScoreDecisionPolicySnapshot(DECISION_POLICY_SNAPSHOT_VERSION,
            withFloor, "b".repeat(64)), cells, ScenarioSignals.none());
        assertThat(result.rowDecision().decision().verdict()).isEqualTo(Verdict.BLOCK);
        assertThat(result.rowDecision().provenance().zoneEvaluations()).isEmpty();
        assertThat(result.rowDecision().provenance().decisionSources()).contains(DecisionPolicySource.PROFILE_HARD_GATE);
    }

    @ParameterizedTest(name = "partial formula case {index}")
    @EnumSource(MissingResultPolicy.class)
    void completedTargetsCanActEvenWhenTheOverallScoreIsIncomplete(MissingResultPolicy missing) {
        var result = evaluate(formula(false, missing, List.of()), lowBlockRules(),
            List.of(cell("A", "0"), new ScenarioEvaluatorCell("B", id("B"), ScenarioExecutionState.MODEL_ERROR, null)),
            ScenarioSignals.none());
        assertThat(result.rowDecision().provenance().zoneEvaluations())
            .anySatisfy(item -> { assertThat(item.scope()).isEqualTo(ScoreZoneScope.EVALUATOR); assertThat(item.target()).isEqualTo("A"); })
            .noneSatisfy(item -> assertThat(item.scope()).isEqualTo(ScoreZoneScope.ROW));
        if (missing == MissingResultPolicy.EXCLUDE_WITH_COVERAGE) {
            assertThat(result.rowDecision().provenance().zoneEvaluations())
                .anySatisfy(item -> assertThat(item.scope()).isEqualTo(ScoreZoneScope.GROUP));
        }
        assertThat(result.rowDecision().decision().verdict()).isEqualTo(Verdict.BLOCK);
    }

    @Test
    void leavesDeterministicHardGatesStrongerThanZoneWarnings() {
        var result = evaluate(formula(false, MissingResultPolicy.EXCLUDE_WITH_COVERAGE, List.of()),
            List.of(new ScoreZoneRule(ScoreZoneScope.ROW, ScoreQualityZone.HIGH, ScoreZoneAction.WARN)),
            List.of(cell("A", "1"), cell("B", "1")), new ScenarioSignals(false, false,
                com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity.CRITICAL, true));
        assertThat(result.rowDecision().decision().verdict()).isEqualTo(Verdict.BLOCK);
        assertThat(result.rowDecision().provenance().decisionSources())
            .contains(DecisionPolicySource.SCORE_ZONE_RULE, DecisionPolicySource.DETERMINISTIC_CRITICAL_HARD_GATE);
    }

    @Test
    void validatesAllNineCellsAndRejectsDuplicateUnknownOrExtraRules() throws Exception {
        List<ScoreZoneRule> nine = Arrays.stream(ScoreZoneScope.values()).flatMap(scope ->
            Arrays.stream(ScoreQualityZone.values()).map(zone -> new ScoreZoneRule(scope, zone, ScoreZoneAction.BLOCK))).toList();
        var configured = policy(nine);
        configured.validateAgainst(formula(false, MissingResultPolicy.EXCLUDE_WITH_COVERAGE, List.of()).definition(), Set.of("A", "B"));
        assertThatThrownBy(() -> policy(List.of(nine.get(0), nine.get(0)))).isInstanceOf(IllegalArgumentException.class);
        var ten = new ArrayList<>(nine); ten.add(nine.get(0));
        assertThatThrownBy(() -> policy(ten)).isInstanceOf(IllegalArgumentException.class);
        ObjectMapper mapper = new ObjectMapper();
        var json = mapper.valueToTree(configured);
        assertThat(mapper.treeToValue(json, ScoreDecisionPolicy.class)).isEqualTo(configured);
        ((com.fasterxml.jackson.databind.node.ObjectNode) json.path("zoneRules").get(0)).put("action", "UNKNOWN");
        assertThatThrownBy(() -> mapper.treeToValue(json, ScoreDecisionPolicy.class)).isInstanceOf(Exception.class);
        assertThat(mapper.valueToTree(policy(List.of())).has("zoneRules")).isFalse();
    }

    @Test
    void rejectsNonStandardQualityBandsInsteadOfFailingDuringAnAudit() {
        var source = formula(false, MissingResultPolicy.EXCLUDE_WITH_COVERAGE, List.of()).definition();
        var invalid = new ScoreFormulaDefinition(source.schemaVersion(), source.reducer(), source.groups(), source.evaluatorWeights(),
            source.missingResultPolicy(), source.minimumCoverage(), List.of(
                new DisplayBand("LOW", "L", BigDecimal.ZERO, new BigDecimal("0.2"), "danger"),
                new DisplayBand("MEDIUM", "M", new BigDecimal("0.2"), new BigDecimal("0.5"), "warning"),
                new DisplayBand("HIGH", "H", new BigDecimal("0.5"), new BigDecimal("0.8"), "success"),
                new DisplayBand("EXTRA", "X", new BigDecimal("0.8"), BigDecimal.ONE, "neutral")), source.roundingPolicy(), List.of());
        assertThatThrownBy(() -> policy(lowBlockRules()).validateAgainst(invalid, Set.of("A", "B")))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("exactly LOW, MEDIUM and HIGH");
    }

    private PolicyScenarioResult evaluate(ScoreFormulaSnapshot formula, List<ScoreZoneRule> rules,
        List<ScenarioEvaluatorCell> cells, ScenarioSignals signals) {
        return evaluator.evaluate(formula, new ScoreDecisionPolicySnapshot(DECISION_POLICY_SNAPSHOT_VERSION,
            policy(rules), "a".repeat(64)), cells, signals);
    }

    private static ScoreDecisionPolicy policy(List<ScoreZoneRule> rules) {
        var baseline = migratedCurrentBehaviorDecisionPolicy();
        return new ScoreDecisionPolicy(baseline.schemaVersion(), baseline.rowVerdictBands(), List.of(),
            baseline.incompleteResultAction(), baseline.batchPolicy(), baseline.platformHardGatePolicyVersion(), rules);
    }

    private static List<ScoreZoneRule> lowBlockRules() {
        return Arrays.stream(ScoreZoneScope.values())
            .map(scope -> new ScoreZoneRule(scope, ScoreQualityZone.LOW, ScoreZoneAction.BLOCK)).toList();
    }

    private static ScoreFormulaSnapshot formula(boolean ignored, MissingResultPolicy missing, List<ScoreBandOverride> overrides) {
        var groups = new ArrayList<>(List.of(new ScoreGroup("QUALITY", "Quality", ignored ? 50 : 100, 0, GroupAggregation.AVERAGE, true, true)));
        var members = new ArrayList<>(List.of(
            new EvaluatorWeight("A", id("A"), "QUALITY", 50, EvaluatorAggregation.AVERAGE, true, true),
            new EvaluatorWeight("B", id("B"), "QUALITY", 50, EvaluatorAggregation.AVERAGE, true, true)));
        if (ignored) {
            groups.add(new ScoreGroup("DISABLED", "Disabled", 49, 1, GroupAggregation.AVERAGE, false, true));
            members.add(new EvaluatorWeight("OFF", id("OFF"), "DISABLED", 100, EvaluatorAggregation.AVERAGE, true, true));
            members.add(new EvaluatorWeight("IGNORED", id("IGNORED"), null, 1, EvaluatorAggregation.AVERAGE, false, true));
        }
        return new ScoreFormulaSnapshot(FORMULA_SNAPSHOT_VERSION, FORMULA_ENGINE_VERSION,
            new ScoreFormulaDefinition(FORMULA_SCHEMA_VERSION, Reducer.WEIGHTED_MEAN, groups, members, missing,
                new BigDecimal("0.9"), List.of(
                    new DisplayBand("LOW", "Low", BigDecimal.ZERO, new BigDecimal("0.5"), "danger"),
                    new DisplayBand("MEDIUM", "Medium", new BigDecimal("0.5"), new BigDecimal("0.8"), "warning"),
                    new DisplayBand("HIGH", "High", new BigDecimal("0.8"), BigDecimal.ONE, "success")),
                new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1), overrides), "f".repeat(64));
    }

    private static ScenarioEvaluatorCell cell(String code, String value) {
        return new ScenarioEvaluatorCell(code, id(code), ScenarioExecutionState.COMPLETED, new BigDecimal(value));
    }

    private static UUID id(String code) { return UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8)); }
}
