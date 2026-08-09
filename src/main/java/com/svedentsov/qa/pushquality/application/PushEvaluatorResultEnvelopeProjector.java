package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushConfigurableEvaluatorExecutionService.EvaluationResult;
import com.svedentsov.qa.pushquality.application
        .PushConfigurableEvaluatorSelector.Selection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts
        .EvaluationApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts
        .SemanticFamilyStatus;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorOutcome;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Projects every exact evaluator version into one explicit result envelope. */
final class PushEvaluatorResultEnvelopeProjector {

    private static final String NOT_APPLICABLE_AUTHORITY = "NOT_APPLICABLE";
    private static final String NOT_AVAILABLE_AUTHORITY = "NOT_AVAILABLE";

    private PushEvaluatorResultEnvelopeProjector() {
    }

    /**
     * A publication is the complete result allowlist. No configured evaluator
     * can disappear merely because its call was skipped or failed.
     */
    static List<EvaluatorResultEnvelope> project(
            ProfileRuntimeSnapshot profile,
            Selection selection,
            EvaluationResult execution
    ) {
        if (profile == null || profile.evaluatorPublication() == null) {
            return List.of();
        }
        Map<String, MaterializedRule> configurable =
                configurableResults(execution);
        List<EvaluatorResultEnvelope> raw = profile.evaluatorPublication()
                .bindings().stream()
                .map(binding -> configurable(
                        binding,
                        selection,
                        execution,
                        configurable.get(binding.evaluatorCode())
                ))
                .toList();
        return withEqualContributions(raw);
    }

    private static EvaluatorResultEnvelope configurable(
            EvaluatorBinding binding,
            Selection selection,
            EvaluationResult execution,
            MaterializedRule materialized
    ) {
        if (selection == null || execution == null) {
            return unavailable(binding, "EVALUATOR_RESULT_NOT_MATERIALIZED");
        }
        if (selection.applicability()
                == EvaluationApplicability.NOT_APPLICABLE) {
            return skipped(binding, "EVALUATOR_NOT_APPLICABLE");
        }
        if (!selection.enabledRuleCodes().contains(binding.evaluatorCode())) {
            return unavailable(binding, "EVALUATOR_SELECTION_MISMATCH");
        }
        if (materialized == null) {
            return unavailable(binding, "EVALUATOR_MECHANISM_NOT_CONFIGURED");
        }
        if (materialized.status() == SemanticFamilyStatus.NOT_CALLED) {
            return unavailable(binding, "EVALUATOR_NOT_CALLED");
        }
        if (materialized.status() != SemanticFamilyStatus.COMPLETED) {
            return failed(binding, switch (materialized.status()) {
                case TIMED_OUT -> "EVALUATOR_EXECUTION_TIMED_OUT";
                case INVALID_OUTPUT -> "EVALUATOR_OUTPUT_INVALID";
                case FAILED -> "EVALUATOR_EXECUTION_FAILED";
                case NOT_CALLED -> "EVALUATOR_NOT_CALLED";
                case COMPLETED -> throw new IllegalStateException(
                        "completed result handled above"
                );
            });
        }
        ConfigurableEvaluatorResult result = materialized.result();
        if (result == null) {
            return failed(binding, "EVALUATOR_OUTPUT_RESULT_MISSING");
        }
        String summary = result.reasonCode() == null
                ? result.outcome().name()
                : result.reasonCode().name();
        if (result.outcome() == EvaluatorOutcome.ABSTAIN) {
            return envelope(
                    binding,
                    EvaluatorResultStatus.ABSTAINED,
                    true,
                    result.outcome().name(),
                    summary,
                    null,
                    null,
                    null,
                    execution.semantic().authority().name()
            );
        }
        return envelope(
                binding,
                EvaluatorResultStatus.COMPLETED,
                true,
                result.outcome().name(),
                summary,
                score(result.outcome()),
                null,
                null,
                execution.semantic().authority().name()
        );
    }

    private static Map<String, MaterializedRule> configurableResults(
            EvaluationResult execution
    ) {
        if (execution == null) {
            return Map.of();
        }
        Map<String, MaterializedRule> results = new LinkedHashMap<>();
        execution.semantic().families().forEach(family -> {
            Map<String, ConfigurableEvaluatorResult> output =
                    new LinkedHashMap<>();
            if (family.output() != null) {
                family.output().results().forEach(result -> output.put(
                        result.ruleCode().name(),
                        result
                ));
            }
            family.ruleStatuses().forEach((rule, status) -> results.put(
                    rule.name(),
                    new MaterializedRule(status, output.get(rule.name()))
            ));
        });
        return Map.copyOf(results);
    }

    private static EvaluatorResultEnvelope skipped(
            EvaluatorBinding binding,
            String summaryCode
    ) {
        return envelope(
                binding,
                EvaluatorResultStatus.SKIPPED,
                false,
                null,
                summaryCode,
                null,
                null,
                null,
                NOT_APPLICABLE_AUTHORITY
        );
    }

    private static EvaluatorResultEnvelope unavailable(
            EvaluatorBinding binding,
            String summaryCode
    ) {
        return envelope(
                binding,
                EvaluatorResultStatus.UNAVAILABLE,
                true,
                null,
                summaryCode,
                null,
                null,
                null,
                NOT_AVAILABLE_AUTHORITY
        );
    }

    private static EvaluatorResultEnvelope failed(
            EvaluatorBinding binding,
            String summaryCode
    ) {
        return envelope(
                binding,
                EvaluatorResultStatus.FAILED,
                true,
                null,
                summaryCode,
                null,
                null,
                null,
                NOT_AVAILABLE_AUTHORITY
        );
    }

    private static EvaluatorResultEnvelope envelope(
            EvaluatorBinding binding,
            EvaluatorResultStatus status,
            boolean applicable,
            String outcomeCode,
            String summaryCode,
            BigDecimal score,
            BigDecimal scoreContribution,
            BigDecimal penaltyContribution,
            String decisionAuthority
    ) {
        return new EvaluatorResultEnvelope(
                binding.evaluatorCode(),
                binding.evaluatorVersionId(),
                binding.evaluatorVersion(),
                binding.definitionDigest(),
                binding.familyCode(),
                binding.taskType(),
                status,
                applicable,
                EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION,
                outcomeCode,
                summaryCode,
                score,
                scoreContribution,
                penaltyContribution,
                decisionAuthority
        );
    }

    private static BigDecimal score(EvaluatorOutcome outcome) {
        return switch (outcome) {
            case COMPLIANT -> BigDecimal.valueOf(100);
            case MINOR_DEVIATION -> BigDecimal.valueOf(75);
            case MAJOR_DEVIATION -> BigDecimal.valueOf(40);
            case VIOLATION -> BigDecimal.ZERO;
            case REVIEW, ABSTAIN -> null;
        };
    }

    private static List<EvaluatorResultEnvelope> withEqualContributions(
            List<EvaluatorResultEnvelope> results
    ) {
        long scored = results.stream()
                .filter(result -> result.status()
                        == EvaluatorResultStatus.COMPLETED)
                .filter(result -> result.score() != null)
                .count();
        if (scored == 0) {
            return List.copyOf(results);
        }
        BigDecimal divisor = BigDecimal.valueOf(scored);
        return results.stream().map(result -> {
            if (result.status() != EvaluatorResultStatus.COMPLETED
                    || result.score() == null) {
                return result;
            }
            BigDecimal contribution = result.score().divide(
                    divisor,
                    3,
                    RoundingMode.HALF_UP
            );
            BigDecimal penalty = BigDecimal.valueOf(100)
                    .subtract(result.score())
                    .divide(divisor, 3, RoundingMode.HALF_UP);
            return new EvaluatorResultEnvelope(
                    result.evaluatorCode(),
                    result.evaluatorVersionId(),
                    result.evaluatorVersion(),
                    result.definitionDigest(),
                    result.familyCode(),
                    result.taskType(),
                    result.status(),
                    result.applicable(),
                    result.resultSchemaVersion(),
                    result.outcomeCode(),
                    result.safeSummaryCode(),
                    result.score(),
                    contribution,
                    penalty,
                    result.decisionAuthority()
            );
        }).toList();
    }

    private record MaterializedRule(
            SemanticFamilyStatus status,
            ConfigurableEvaluatorResult result
    ) {
    }
}
