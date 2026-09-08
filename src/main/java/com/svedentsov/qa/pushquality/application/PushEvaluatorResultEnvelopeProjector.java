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
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushStableIds;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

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
        return projectBindings(profile.evaluatorPublication().bindings(),selection,execution);
    }

    /** Same canonical envelopes for an exact saved version, without a fake publication. */
    static List<EvaluatorResultEnvelope> projectMaterial(PushEvaluatorExecutionMaterial material,Selection selection,EvaluationResult execution) {
        return projectBindings(java.util.Objects.requireNonNull(material).bindings(),selection,execution);
    }

    /**
     * Rebinds persisted evaluator outputs to a new profile without invoking
     * the execution service. Only an exact evaluator identity and output
     * schema can be reused. A newly selected or changed evaluator is emitted
     * as unavailable, which keeps the rescore fail-closed and model-free.
     */
    static List<EvaluatorResultEnvelope> projectReused(
        ProfileRuntimeSnapshot profile,
        Selection selection,
        List<EvaluatorResultEnvelope> savedResults,
        String decisionAuthority
    ) {
        if (profile == null || profile.evaluatorPublication() == null) {
            return List.of();
        }
        Objects.requireNonNull(decisionAuthority, "decisionAuthority");
        Map<String, EvaluatorResultEnvelope> savedByCode =
            new LinkedHashMap<>();
        for (EvaluatorResultEnvelope saved : List.copyOf(
            savedResults == null ? List.of() : savedResults
        )) {
            if (savedByCode.put(saved.evaluatorCode(), saved) != null) {
                throw new IllegalArgumentException(
                    "saved evaluator results must be unique per code"
                );
            }
        }
        List<EvaluatorResultEnvelope> raw = profile.evaluatorPublication()
            .bindings()
            .stream()
            .map(binding -> reused(
                binding,
                selection,
                savedByCode.get(binding.evaluatorCode()),
                decisionAuthority
            ))
            .toList();
        return withEqualContributions(raw);
    }

    private static EvaluatorResultEnvelope reused(
        EvaluatorBinding binding,
        Selection selection,
        EvaluatorResultEnvelope saved,
        String decisionAuthority
    ) {
        if (selection == null || !selection.enabledRuleCodes().contains(
            binding.evaluatorCode()
        )) {
            return unavailable(
                binding,
                "EVALUATOR_SELECTION_MISMATCH"
            );
        }
        if (selection.applicabilityFor(binding.evaluatorCode())
            == EvaluationApplicability.NOT_APPLICABLE) {
            return skipped(binding, "EVALUATOR_NOT_APPLICABLE");
        }
        if (saved == null || !sameEvaluator(binding, saved)
            || !saved.applicable()
            || saved.status() == EvaluatorResultStatus.SKIPPED) {
            return unavailable(
                binding,
                "EVALUATOR_RESULT_NOT_AVAILABLE_FOR_PROFILE"
            );
        }
        return new EvaluatorResultEnvelope(
            binding.evaluatorCode(),
            binding.evaluatorVersionId(),
            binding.evaluatorVersion(),
            binding.definitionDigest(),
            binding.familyCode(),
            binding.taskType(),
            saved.status(),
            true,
            saved.resultSchemaVersion(),
            saved.outcomeCode(),
            saved.safeSummaryCode(),
            saved.score(),
            null,
            null,
            decisionAuthority,
            saved.rawScore(),
            saved.reason(),
            saved.evidence(),
            saved.scoreScaleVersion(),
            EvaluatorApplicability.APPLICABLE,
            saved.executionStatus(),
            null,
            null,
            null,
            null
        );
    }

    private static boolean sameEvaluator(
        EvaluatorBinding binding,
        EvaluatorResultEnvelope saved
    ) {
        String expectedSchema = binding.executionConfiguration().output()
            .numeric()
            ? EvaluatorResultEnvelope.NUMERIC_RESULT_SCHEMA_VERSION
            : EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION;
        return binding.evaluatorCode().equals(saved.evaluatorCode())
            && binding.evaluatorVersionId().equals(saved.evaluatorVersionId())
            && binding.evaluatorVersion() == saved.evaluatorVersion()
            && binding.definitionDigest().equals(saved.definitionDigest())
            && binding.familyCode().equals(saved.familyCode())
            && binding.taskType() == saved.taskType()
            && expectedSchema.equals(saved.resultSchemaVersion());
    }

    private static List<EvaluatorResultEnvelope> projectBindings(
        List<EvaluatorBinding> bindings,
        Selection selection,
        EvaluationResult execution
    ) {
        Map<String, MaterializedRule> configurable = configurableResults(execution);
        Map<String, String> exactFailureCodes = exactFailureCodes(execution);
        List<EvaluatorResultEnvelope> raw = bindings.stream()
            .map(binding -> configurable(
                binding,
                selection,
                execution,
                exactFailureCodes,
                configurable.get(binding.evaluatorCode())
            ))
            .toList();
        return withEqualContributions(raw);
    }

    private static EvaluatorResultEnvelope configurable(
        EvaluatorBinding binding,
        Selection selection,
        EvaluationResult execution,
        Map<String, String> exactFailureCodes,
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
            String exactFailureCode = exactFailureCodes.get(
                binding.evaluatorCode()
            );
            return switch (materialized.status()) {
                case TIMED_OUT -> failed(
                    binding,
                    fallback(
                        exactFailureCode,
                        "EVALUATOR_EXECUTION_TIMED_OUT"
                    ),
                    EvaluatorExecutionStatus.TIMED_OUT
                );
                case INVALID_OUTPUT -> failed(
                    binding,
                    fallback(
                        exactFailureCode,
                        "EVALUATOR_OUTPUT_INVALID"
                    ),
                    EvaluatorExecutionStatus.INVALID_RESPONSE
                );
                case FAILED -> failed(
                    binding,
                    fallback(
                        exactFailureCode,
                        "EVALUATOR_EXECUTION_FAILED"
                    ),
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

    /**
     * Execution collects one receipt per planned call with concatMap, so the
     * ordinal is the logical call identity.  Exact execution identity is
     * still checked, including the deterministic chain of retry IDs, before a
     * bounded receipt code can be attributed to any evaluator member.
     */
    private static Map<String, String> exactFailureCodes(
        EvaluationResult execution
    ) {
        if (execution == null || execution.plan() == null
            || execution.plan().calls().size()
            != execution.receipts().size()) {
            return Map.of();
        }
        List<PushSemanticStagePlanner.PlannedCall> calls =
            execution.plan().calls();
        List<PushSemanticStageReceipt> receipts = execution.receipts();
        Map<String, String> result = new LinkedHashMap<>();
        for (int index = 0; index < calls.size(); index++) {
            PushSemanticStagePlanner.PlannedCall call = calls.get(index);
            PushSemanticStageReceipt receipt = receipts.get(index);
            if (!sameLogicalCall(call, receipt)) {
                return Map.of();
            }
            if (receipt.status() != PushSemanticStageReceipt.Status.FAILED) {
                continue;
            }
            String failureCode = receipt.failureCode();
            if (!boundedMachineCode(failureCode)
                || call.batchCommand() == null
                || !(call.batchCommand().taskInput()
                instanceof ConfigurableEvaluatorTaskInput input)) {
                continue;
            }
            for (var item : input.items()) {
                String evaluatorCode = item.ruleCode().name();
                String previous = result.putIfAbsent(
                    evaluatorCode,
                    failureCode
                );
                if (previous != null) {
                    return Map.of();
                }
            }
        }
        return Map.copyOf(result);
    }

    private static boolean sameLogicalCall(
        PushSemanticStagePlanner.PlannedCall call,
        PushSemanticStageReceipt receipt
    ) {
        if (call == null || receipt == null
            || call.plannedCallId() == null
            || receipt.semanticExecutionId() == null
            || call.taskType() == null
            || receipt.taskType() != call.taskType()) {
            return false;
        }
        UUID candidate = call.plannedCallId();
        if (candidate.equals(receipt.semanticExecutionId())) {
            return true;
        }
        for (int attempt = 2;
             attempt <= PushSemanticRetryPolicy.MAX_ATTEMPTS;
             attempt++) {
            candidate = PushStableIds.forFact(
                candidate,
                PushSemanticRetryPolicy.VERSION,
                Integer.toString(attempt)
            );
            if (candidate.equals(receipt.semanticExecutionId())) {
                return true;
            }
        }
        return false;
    }

    private static boolean boundedMachineCode(String value) {
        return value != null && value.matches("[A-Z][A-Z0-9_]{0,79}");
    }

    private static String fallback(String exact, String generic) {
        return boundedMachineCode(exact) ? exact : generic;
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
                result.decisionAuthority(),
                result.rawScore(),
                result.reason(),
                result.evidence(),
                result.scoreScaleVersion(),
                result.applicability(),
                result.executionStatus(),
                result.scoreGroupId(),
                result.configuredFormulaWeight(),
                result.effectiveFormulaWeight(),
                result.weightedFormulaContribution()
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
