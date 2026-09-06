package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.scoring.PushSoftScoringPort;

import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ScenarioEvaluatorCell;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ScenarioExecutionState;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ScenarioSignals;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
    .Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .Verdict;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes
    .PROFILE_EDIT;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.DECISION_POLICY_SCHEMA_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.DECISION_POLICY_SNAPSHOT_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.FORMULA_ENGINE_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.FORMULA_SNAPSHOT_VERSION;

import static com.svedentsov.qa.pushquality.domain
    .PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushScoreFormulaPreviewServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_A = UUID.fromString(
        "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_B = UUID.fromString(
        "20000000-0000-0000-0000-000000000002"
    );

    private PushProjectScopeAuthorizer authorizer;
    private PushPermissionPort permissions;
    private PushProfilePublicationCompiler compiler;
    private PushDecisionPolicyScenarioEvaluator scenarioEvaluator;
    private PushScoreFormulaPreviewService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PushPermissionPort.class);
        compiler = mock(PushProfilePublicationCompiler.class);
        scenarioEvaluator = mock(PushDecisionPolicyScenarioEvaluator.class);
        service = new PushScoreFormulaPreviewService(
            authorizer,
            permissions,
            compiler,
            scenarioEvaluator
        );
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor("user-id", java.util.Optional.ofNullable("user@example.test"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED))
        );
        when(permissions.require(PROFILE_EDIT))
            .thenReturn(Mono.empty());
    }

    @Test
    void typedScenarioDistinguishesRealZeroNaAndAdvisoryInputs() {
        ScoreFormulaDefinition definition = definition();
        ScoreDecisionPolicy policy = policy();
        when(compiler.compileScoreFormula(definition)).thenReturn(
            new ScoreFormulaSnapshot(
                FORMULA_SNAPSHOT_VERSION,
                FORMULA_ENGINE_VERSION,
                definition,
                "a".repeat(64)
            )
        );
        when(compiler.compileDecisionPolicy(policy)).thenReturn(
            new ScoreDecisionPolicySnapshot(
                DECISION_POLICY_SNAPSHOT_VERSION,
                policy,
                "b".repeat(64)
            )
        );
        var realScenarioEvaluator = new PushDecisionPolicyScenarioEvaluator(
            new PushEvaluationAggregator(mock(PushSoftScoringPort.class))
        );
        var typedService = new PushScoreFormulaPreviewService(
            authorizer,
            permissions,
            compiler,
            realScenarioEvaluator
        );
        UUID advisoryZero = UUID.fromString(
            "20000000-0000-0000-0000-000000000003"
        );
        UUID advisoryNa = UUID.fromString(
            "20000000-0000-0000-0000-000000000004"
        );

        StepVerifier.create(typedService.preview(
                PROJECT_ID,
                definition,
                null,
                policy,
                List.of(
                    new ScenarioEvaluatorCell(
                        "CHECK_A", VERSION_A,
                        ScenarioExecutionState.COMPLETED,
                        BigDecimal.ZERO
                    ),
                    new ScenarioEvaluatorCell(
                        "CHECK_B", VERSION_B,
                        ScenarioExecutionState.NOT_APPLICABLE,
                        null
                    ),
                    new ScenarioEvaluatorCell(
                        "CHECK_ADVISORY_ZERO", advisoryZero,
                        ScenarioExecutionState.COMPLETED,
                        BigDecimal.ZERO
                    ),
                    new ScenarioEvaluatorCell(
                        "CHECK_ADVISORY_NA", advisoryNa,
                        ScenarioExecutionState.NOT_APPLICABLE,
                        null
                    )
                ),
                ScenarioSignals.none()
            ))
            .assertNext(result -> {
                assertThat(result.score()).isEqualByComparingTo("0");
                assertThat(result.coverage()).isEqualByComparingTo("1");
                assertThat(result.scoreState().name()).isEqualTo("COMPLETE");
                assertThat(result.finalVerdict()).isEqualTo(Verdict.REVIEW);
                assertThat(result.decisionPolicyVersion())
                    .isEqualTo(DECISION_POLICY_SCHEMA_VERSION);
                assertThat(result.decisionPolicyDigest())
                    .isEqualTo("b".repeat(64));
                assertThat(result.decisionPolicyOutcome()
                    .policySnapshotVersion())
                    .isEqualTo(DECISION_POLICY_SNAPSHOT_VERSION);
                assertThat(result.evaluators())
                    .filteredOn(value -> value.evaluatorCode()
                        .equals("CHECK_ADVISORY_ZERO"))
                    .singleElement()
                    .satisfies(value -> {
                        assertThat(value.rawScore())
                            .isEqualByComparingTo("0");
                        assertThat(value.effectiveWeight()).isNull();
                        assertThat(value.weightedContribution()).isNull();
                    });
                assertThat(result.evaluators())
                    .filteredOn(value -> value.evaluatorCode()
                        .equals("CHECK_ADVISORY_NA"))
                    .singleElement()
                    .satisfies(value -> {
                        assertThat(value.rawScore()).isNull();
                        assertThat(value.applicability())
                            .isEqualTo("NOT_APPLICABLE");
                        assertThat(value.executionStatus())
                            .isEqualTo("NOT_CALLED");
                    });
            })
            .verifyComplete();
    }

    @Test
    void fullyNaScenarioIsUnavailableAndOnlyHardGateCanBlock() {
        ScoreFormulaDefinition definition = definition();
        ScoreDecisionPolicy policy = policy();
        when(compiler.compileScoreFormula(definition)).thenReturn(
            new ScoreFormulaSnapshot(
                FORMULA_SNAPSHOT_VERSION,
                FORMULA_ENGINE_VERSION,
                definition,
                "a".repeat(64)
            )
        );
        when(compiler.compileDecisionPolicy(policy)).thenReturn(
            new ScoreDecisionPolicySnapshot(
                DECISION_POLICY_SNAPSHOT_VERSION,
                policy,
                "b".repeat(64)
            )
        );
        var typedService = new PushScoreFormulaPreviewService(
            authorizer,
            permissions,
            compiler,
            new PushDecisionPolicyScenarioEvaluator(
                new PushEvaluationAggregator(
                    mock(PushSoftScoringPort.class)
                )
            )
        );
        List<ScenarioEvaluatorCell> cells = List.of(
            new ScenarioEvaluatorCell(
                "CHECK_A", VERSION_A,
                ScenarioExecutionState.NOT_APPLICABLE,
                null
            ),
            new ScenarioEvaluatorCell(
                "CHECK_B", VERSION_B,
                ScenarioExecutionState.NOT_APPLICABLE,
                null
            )
        );

        StepVerifier.create(typedService.preview(
                PROJECT_ID,
                definition,
                null,
                policy,
                cells,
                new ScenarioSignals(
                    false, false, Severity.CRITICAL, true
                )
            ))
            .assertNext(result -> {
                assertThat(result.score()).isNull();
                assertThat(result.groups()).singleElement()
                    .satisfies(group -> assertThat(group.score()).isNull());
                assertThat(result.scoreState().name())
                    .isEqualTo("UNAVAILABLE");
                assertThat(result.finalVerdict()).isEqualTo(Verdict.BLOCK);
                assertThat(result.decisionPolicyOutcome().policyVerdict())
                    .isEqualTo(Verdict.REVIEW);
                assertThat(result.reasonCodes())
                    .contains("DETERMINISTIC_CRITICAL_HARD_GATE");
            })
            .verifyComplete();
    }

    @Test
    void policyAwarePreviewRejectsLegacyScoreMap() {
        assertThatThrownBy(() -> service.preview(
            PROJECT_ID,
            definition(),
            Map.of("CHECK_A", BigDecimal.ONE),
            policy(),
            null,
            null
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("use typed scenario inputs");
    }

    private static ScoreDecisionPolicy policy() {
        return new ScoreDecisionPolicy(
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
            List.of(),
            ReviewAction.REVIEW,
            new BatchDecisionPolicy(
                true,
                Verdict.REVIEW,
                Verdict.REVIEW,
                BigDecimal.ZERO,
                Verdict.REVIEW
            ),
            HARD_GATE_POLICY_VERSION,
            List.of()
        );
    }

    static ScoreFormulaDefinition definition() {
        return new ScoreFormulaDefinition(
            FORMULA_SCHEMA_VERSION,
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true, true)),
            List.of(
                new EvaluatorWeight("CHECK_A", VERSION_A, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true, true),
                new EvaluatorWeight("CHECK_B", VERSION_B, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true, true)
            ),
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            BigDecimal.ONE,
            List.of(
                new DisplayBand(
                    "LOW",
                    "Low",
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
            List.of()
        );
    }
}
