package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionService.EvaluationResult;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector.Selection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.EvaluationApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticFamilyStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorOutcome;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Projects every exact evaluator version into one explicit result envelope.
 */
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
        if (!selection.enabledRuleCodes().contains(binding.evaluatorCode())) {
            return unavailable(binding, "EVALUATOR_SELECTION_MISMATCH");
        }
        if (selection.applicabilityFor(binding.evaluatorCode())
            == EvaluationApplicability.NOT_APPLICABLE) {
            return skipped(binding, "EVALUATOR_NOT_APPLICABLE");
        }
        if (materialized == null) {
            return unavailable(binding, "EVALUATOR_MECHANISM_NOT_CONFIGURED");
        }
        if (materialized.status() == SemanticFamilyStatus.NOT_CALLED) {
            return unavailable(
                binding,
                "EVALUATOR_NOT_CALLED",
                EvaluatorExecutionStatus.NOT_CALLED
            );
        }
        if (materialized.status() != SemanticFamilyStatus.COMPLETED) {
            return switch (materialized.status()) {
                case TIMED_OUT -> failed(
                    binding,
                    "EVALUATOR_EXECUTION_TIMED_OUT",
                    EvaluatorExecutionStatus.TIMED_OUT
                );
                case INVALID_OUTPUT -> failed(
                    binding,
                    "EVALUATOR_OUTPUT_INVALID",
                    EvaluatorExecutionStatus.INVALID_RESPONSE
                );
                case FAILED -> failed(
                    binding,
                    "EVALUATOR_EXECUTION_FAILED",
                    EvaluatorExecutionStatus.MODEL_ERROR
                );
                case NOT_CALLED -> unavailable(
                    binding,
                    "EVALUATOR_NOT_CALLED",
                    EvaluatorExecutionStatus.NOT_CALLED
                );
                case COMPLETED -> throw new IllegalStateException(
                    "completed result handled above"
                );
            };
        }
        ConfigurableEvaluatorScoreResult numericResult =
            materialized.numericResult();
        if (numericResult != null) {
            BigDecimal normalized = numericResult.score()
                .multiply(BigDecimal.valueOf(100))
                .setScale(3, RoundingMode.HALF_UP);
            return new EvaluatorResultEnvelope(
                binding.evaluatorCode(),
                binding.evaluatorVersionId(),
                binding.evaluatorVersion(),
                binding.definitionDigest(),
                binding.familyCode(),
                binding.taskType(),
                EvaluatorResultStatus.COMPLETED,
                true,
                EvaluatorResultEnvelope.NUMERIC_RESULT_SCHEMA_VERSION,
                null,
                "EVALUATOR_SCORE_AVAILABLE",
                normalized,
                null,
                null,
                execution.semantic().authority().name(),
                numericResult.score(),
                numericResult.reason(),
                numericResult.evidence(),
                binding.executionConfiguration().output()
                    .scoreScale().scaleVersion(),
                EvaluatorApplicability.APPLICABLE,
                EvaluatorExecutionStatus.COMPLETED,
                null,
                null,
                null,
                null
            );
        }
        ConfigurableEvaluatorResult result = materialized.categoricalResult();
        if (result == null) {
            return failed(
                binding,
                "EVALUATOR_OUTPUT_RESULT_MISSING",
                EvaluatorExecutionStatus.INVALID_RESPONSE
            );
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
            Map<String, ConfigurableEvaluatorResult> categorical =
                new LinkedHashMap<>();
            Map<String, ConfigurableEvaluatorScoreResult> numeric =
                new LinkedHashMap<>();
            family.outputs().forEach(output -> {
                if (output
                    instanceof ConfigurableEvaluatorOutput categoricalOutput) {
                    categoricalOutput.results().forEach(result ->
                        categorical.put(result.ruleCode().name(), result));
                } else if (output
                    instanceof ConfigurableEvaluatorScoreOutput numericOutput) {
                    numericOutput.results().forEach(result ->
                        numeric.put(result.ruleCode().name(), result));
                }
            });
            family.ruleStatuses().forEach((rule, status) -> results.put(
                rule.name(),
                new MaterializedRule(
                    status,
                    categorical.get(rule.name()),
                    numeric.get(rule.name())
                )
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
            NOT_APPLICABLE_AUTHORITY,
            EvaluatorApplicability.NOT_APPLICABLE,
            EvaluatorExecutionStatus.NOT_CALLED
        );
    }

    private static EvaluatorResultEnvelope unavailable(
        EvaluatorBinding binding,
        String summaryCode
    ) {
        return unavailable(
            binding,
            summaryCode,
            EvaluatorExecutionStatus.NOT_CALLED
        );
    }

    private static EvaluatorResultEnvelope unavailable(
        EvaluatorBinding binding,
        String summaryCode,
        EvaluatorExecutionStatus executionStatus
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
            NOT_AVAILABLE_AUTHORITY,
            EvaluatorApplicability.APPLICABLE,
            executionStatus
        );
    }

    private static EvaluatorResultEnvelope failed(
        EvaluatorBinding binding,
        String summaryCode,
        EvaluatorExecutionStatus executionStatus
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
            NOT_AVAILABLE_AUTHORITY,
            EvaluatorApplicability.APPLICABLE,
            executionStatus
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
        return envelope(
            binding,
            status,
            applicable,
            outcomeCode,
            summaryCode,
            score,
            scoreContribution,
            penaltyContribution,
            decisionAuthority,
            applicable
                ? EvaluatorApplicability.APPLICABLE
                : EvaluatorApplicability.NOT_APPLICABLE,
            status == EvaluatorResultStatus.COMPLETED
                || status == EvaluatorResultStatus.ABSTAINED
                ? EvaluatorExecutionStatus.COMPLETED
                : EvaluatorExecutionStatus.NOT_CALLED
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
        String decisionAuthority,
        EvaluatorApplicability applicability,
        EvaluatorExecutionStatus executionStatus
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
            binding.executionConfiguration().output().numeric()
                ? EvaluatorResultEnvelope.NUMERIC_RESULT_SCHEMA_VERSION
                : EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION,
            outcomeCode,
            summaryCode,
            score,
            scoreContribution,
            penaltyContribution,
            decisionAuthority,
            null,
            null,
            List.of(),
            null,
            applicability,
            executionStatus,
            null,
            null,
            null,
            null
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
        if (results.stream().anyMatch(result ->
            EvaluatorResultEnvelope.NUMERIC_RESULT_SCHEMA_VERSION.equals(
                result.resultSchemaVersion()
            ))) {
            return List.copyOf(results);
        }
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
        ConfigurableEvaluatorResult categoricalResult,
        ConfigurableEvaluatorScoreResult numericResult
    ) {
        private MaterializedRule {
            if (categoricalResult != null && numericResult != null) {
                throw new IllegalArgumentException(
                    "Evaluator result cannot be categorical and numeric"
                );
            }
        }
    }
}
