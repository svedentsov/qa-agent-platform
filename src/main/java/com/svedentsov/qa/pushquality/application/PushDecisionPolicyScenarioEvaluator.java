package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.scoring.PushNumericRowScoreCalculator;

import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .PolicyScenarioResult;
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
    .RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Backend-authoritative scenario factory for profile preview. Synthetic cells
 * use the production numeric envelope, formula engine and row aggregator;
 * BLOCK requires an explicit profile floor/zone rule or a deterministic
 * CRITICAL hard-gate signal carrying evidence; numeric scores alone do not
 * bypass the configured policy.
 */
@Service
public final class PushDecisionPolicyScenarioEvaluator {

    private static final String PREVIEW_DEFINITION_DIGEST = "c".repeat(64);
    private static final String PREVIEW_EVIDENCE_DIGEST = "e".repeat(64);

    private final PushEvaluationAggregator aggregator;

    public PushDecisionPolicyScenarioEvaluator(
        PushEvaluationAggregator aggregator
    ) {
        this.aggregator = Objects.requireNonNull(aggregator, "aggregator");
    }

    public PolicyScenarioResult evaluate(
        ScoreFormulaSnapshot formula,
        ScoreDecisionPolicySnapshot decisionPolicy,
        List<ScenarioEvaluatorCell> cells,
        ScenarioSignals signals
    ) {
        ScoreFormulaSnapshot exactFormula = Objects.requireNonNull(
            formula,
            "formula"
        );
        ScoreDecisionPolicySnapshot exactPolicy = Objects.requireNonNull(
            decisionPolicy,
            "decisionPolicy"
        );
        ScenarioSignals scenarioSignals = signals == null
            ? ScenarioSignals.none()
            : signals;
        List<EvaluatorResultEnvelope> results = List.copyOf(
            Objects.requireNonNull(cells, "cells")
        ).stream().map(PushDecisionPolicyScenarioEvaluator::envelope)
            .toList();
        var score = PushNumericRowScoreCalculator.calculate(
            exactFormula,
            results
        );
        UUID rowId = UUID.nameUUIDFromBytes((
            exactFormula.formulaDigest()
                + exactPolicy.policyDigest()
                + results
                + scenarioSignals
        ).getBytes(StandardCharsets.UTF_8));
        RowInput input = new RowInput(
            rowId,
            findings(scenarioSignals),
            Map.of(),
            scenarioSignals.semanticIncomplete()
        );
        var rowDecision = score.score() == null
            ? aggregator.aggregateUnavailableNumericEvaluatorRowWithPolicy(
            input,
            score,
            results,
            exactPolicy
        )
            : aggregator.aggregateNumericEvaluatorRowWithPolicy(
            input,
            score,
            results,
            exactPolicy
        );
        return new PolicyScenarioResult(score, rowDecision, results);
    }

    private static List<RuleFinding> findings(ScenarioSignals signals) {
        Severity severity = signals.deterministicCriticalHardGate()
            ? Severity.CRITICAL
            : signals.maximumSeverity() == null
            && signals.requiresHumanReview()
            ? Severity.INFO
            : signals.maximumSeverity();
        if (severity == null) {
            return List.of();
        }
        return List.of(new RuleFinding(
            "PREVIEW_SIGNAL",
            "push-decision-policy-preview-v1",
            severity,
            signals.deterministicCriticalHardGate(),
            signals.requiresHumanReview(),
            List.of(new RuleEvidence(
                ContentField.ROW,
                0,
                0,
                PREVIEW_EVIDENCE_DIGEST
            )),
            Map.of("syntheticPreview", true)
        ));
    }

    private static EvaluatorResultEnvelope envelope(
        ScenarioEvaluatorCell cell
    ) {
        ScenarioExecutionState state = cell.executionState();
        boolean completed = state == ScenarioExecutionState.COMPLETED;
        boolean applicable = state != ScenarioExecutionState.NOT_APPLICABLE;
        EvaluatorResultStatus resultStatus = switch (state) {
            case COMPLETED -> EvaluatorResultStatus.COMPLETED;
            case NOT_APPLICABLE -> EvaluatorResultStatus.SKIPPED;
            case NOT_CALLED -> EvaluatorResultStatus.UNAVAILABLE;
            case TIMED_OUT, MODEL_ERROR, INVALID_RESPONSE, CANCELLED ->
                EvaluatorResultStatus.FAILED;
        };
        EvaluatorExecutionStatus execution = switch (state) {
            case COMPLETED -> EvaluatorExecutionStatus.COMPLETED;
            case NOT_APPLICABLE, NOT_CALLED ->
                EvaluatorExecutionStatus.NOT_CALLED;
            case TIMED_OUT -> EvaluatorExecutionStatus.TIMED_OUT;
            case MODEL_ERROR -> EvaluatorExecutionStatus.MODEL_ERROR;
            case INVALID_RESPONSE -> EvaluatorExecutionStatus.INVALID_RESPONSE;
            case CANCELLED -> EvaluatorExecutionStatus.CANCELLED;
        };
        BigDecimal raw = cell.score();
        return new EvaluatorResultEnvelope(
            cell.evaluatorCode(),
            cell.evaluatorVersionId(),
            1,
            PREVIEW_DEFINITION_DIGEST,
            "PREVIEW",
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            resultStatus,
            applicable,
            EvaluatorResultEnvelope.NUMERIC_RESULT_SCHEMA_VERSION,
            null,
            summaryCode(state),
            completed ? raw.multiply(BigDecimal.valueOf(100)) : null,
            null,
            null,
            completed ? "DECISION_ELIGIBLE" : "NOT_AVAILABLE",
            raw,
            completed ? "Synthetic backend preview score" : null,
            List.of(),
            completed ? "push-evaluator-score-scale-v1" : null,
            applicable
                ? EvaluatorApplicability.APPLICABLE
                : EvaluatorApplicability.NOT_APPLICABLE,
            execution,
            null,
            null,
            null,
            null
        );
    }

    private static String summaryCode(ScenarioExecutionState state) {
        return switch (state) {
            case COMPLETED -> "PREVIEW_SCORE_AVAILABLE";
            case NOT_APPLICABLE -> "EVALUATOR_NOT_APPLICABLE";
            case NOT_CALLED -> "EVALUATOR_NOT_CALLED";
            case TIMED_OUT -> "EVALUATOR_EXECUTION_TIMED_OUT";
            case MODEL_ERROR -> "EVALUATOR_MODEL_ERROR";
            case INVALID_RESPONSE -> "EVALUATOR_INVALID_RESPONSE";
            case CANCELLED -> "EVALUATOR_CANCELLED";
        };
    }
}
