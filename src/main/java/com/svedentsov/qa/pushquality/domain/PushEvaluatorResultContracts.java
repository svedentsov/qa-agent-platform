package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .EvaluatorContribution;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.row
    .PushRowEvaluationContractPolicy.bounded;
import static com.svedentsov.qa.pushquality.domain.row
    .PushRowEvaluationContractPolicy.machineCode;
import static com.svedentsov.qa.pushquality.domain.row
    .PushRowEvaluationContractPolicy.requireHash;

/**
 * Version-aware, safe result contract for one exact evaluator binding.
 *
 * <p>The contract is owned independently from row lifecycle DTOs because it
 * is shared by execution, scoring, persistence, history and export.</p>
 */
public final class PushEvaluatorResultContracts {

    private PushEvaluatorResultContracts() {
    }

    public enum EvaluatorResultStatus {
        COMPLETED,
        ABSTAINED,
        SKIPPED,
        UNAVAILABLE,
        FAILED
    }

    /** Backend-owned applicability, never authored by the model. */
    public enum EvaluatorApplicability {
        APPLICABLE,
        NOT_APPLICABLE
    }

    /**
     * Final execution state kept separately from the evaluator score. A
     * provider or validation failure is therefore never represented by zero.
     */
    public enum EvaluatorExecutionStatus {
        COMPLETED,
        NOT_CALLED,
        TIMED_OUT,
        MODEL_ERROR,
        INVALID_RESPONSE,
        CANCELLED
    }

    /**
     * Safe evaluator-owned result envelope. Raw prompts, provider payloads and
     * model reasoning deliberately remain outside this projection.
     */
    public record EvaluatorResultEnvelope(
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersion,
        String definitionDigest,
        String familyCode,
        SemanticTaskType taskType,
        EvaluatorResultStatus status,
        boolean applicable,
        String resultSchemaVersion,
        String outcomeCode,
        String safeSummaryCode,
        BigDecimal score,
        BigDecimal scoreContribution,
        BigDecimal penaltyContribution,
        String decisionAuthority,
        BigDecimal rawScore,
        String reason,
        List<EvaluatorScoreEvidence> evidence,
        String scoreScaleVersion,
        EvaluatorApplicability applicability,
        EvaluatorExecutionStatus executionStatus,
        String scoreGroupId,
        BigDecimal configuredFormulaWeight,
        BigDecimal effectiveFormulaWeight,
        BigDecimal weightedFormulaContribution
    ) {

        public static final String RESULT_SCHEMA_VERSION =
            "push-evaluator-result-envelope-v1";
        public static final String NUMERIC_RESULT_SCHEMA_VERSION =
            "push-evaluator-result-envelope-v2";

        public EvaluatorResultEnvelope(
            String evaluatorCode,
            UUID evaluatorVersionId,
            int evaluatorVersion,
            String definitionDigest,
            String familyCode,
            SemanticTaskType taskType,
            EvaluatorResultStatus status,
            boolean applicable,
            String resultSchemaVersion,
            String outcomeCode,
            String safeSummaryCode,
            BigDecimal score,
            BigDecimal scoreContribution,
            BigDecimal penaltyContribution,
            String decisionAuthority
        ) {
            this(
                evaluatorCode,
                evaluatorVersionId,
                evaluatorVersion,
                definitionDigest,
                familyCode,
                taskType,
                status,
                applicable,
                resultSchemaVersion,
                outcomeCode,
                safeSummaryCode,
                score,
                scoreContribution,
                penaltyContribution,
                decisionAuthority,
                null,
                null,
                List.of(),
                null,
                null,
                null,
                null,
                null,
                null,
                null
            );
        }

        public EvaluatorResultEnvelope {
            evaluatorCode = evaluatorCode(evaluatorCode);
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            if (evaluatorVersion < 1) {
                throw new IllegalArgumentException(
                    "evaluatorVersion must be positive"
                );
            }
            requireHash(definitionDigest, "definitionDigest");
            familyCode = familyCode(familyCode);
            taskType = Objects.requireNonNull(taskType, "taskType");
            status = Objects.requireNonNull(status, "status");
            if ((status == EvaluatorResultStatus.SKIPPED) != !applicable) {
                throw new IllegalArgumentException(
                    "evaluator applicability does not match status"
                );
            }
            applicability = applicability == null
                ? (applicable
                ? EvaluatorApplicability.APPLICABLE
                : EvaluatorApplicability.NOT_APPLICABLE)
                : applicability;
            if ((applicability == EvaluatorApplicability.APPLICABLE)
                != applicable) {
                throw new IllegalArgumentException(
                    "explicit evaluator applicability does not match legacy projection"
                );
            }
            executionStatus = executionStatus == null
                ? legacyExecutionStatus(status)
                : executionStatus;
            if (executionStatus == EvaluatorExecutionStatus.COMPLETED
                && status != EvaluatorResultStatus.COMPLETED
                && status != EvaluatorResultStatus.ABSTAINED) {
                throw new IllegalArgumentException(
                    "completed execution requires a completed model response"
                );
            }
            if (applicability == EvaluatorApplicability.NOT_APPLICABLE
                && executionStatus != EvaluatorExecutionStatus.NOT_CALLED) {
                throw new IllegalArgumentException(
                    "not-applicable evaluator must not be called"
                );
            }
            boolean numeric = NUMERIC_RESULT_SCHEMA_VERSION.equals(
                resultSchemaVersion
            );
            if (!RESULT_SCHEMA_VERSION.equals(resultSchemaVersion)
                && !numeric) {
                throw new IllegalArgumentException(
                    "unsupported evaluator result schema"
                );
            }
            if (outcomeCode != null) {
                outcomeCode = machineCode(outcomeCode, "outcomeCode");
            }
            safeSummaryCode = machineCode(
                safeSummaryCode,
                "safeSummaryCode"
            );
            decisionAuthority = machineCode(
                decisionAuthority,
                "decisionAuthority"
            );
            evidence = evidence == null ? List.of() : List.copyOf(evidence);
            if (evidence.size() > 4
                || evidence.stream().anyMatch(Objects::isNull)
                || evidence.size() != evidence.stream().distinct().count()) {
                throw new IllegalArgumentException(
                    "numeric evaluator evidence exceeds its bound"
                );
            }
            if (status != EvaluatorResultStatus.COMPLETED) {
                if (score != null || scoreContribution != null
                    || penaltyContribution != null || rawScore != null
                    || reason != null || !evidence.isEmpty()
                    || scoreScaleVersion != null) {
                    throw new IllegalArgumentException(
                        "non-completed evaluator cannot contribute"
                    );
                }
                if (status != EvaluatorResultStatus.ABSTAINED
                    && outcomeCode != null) {
                    throw new IllegalArgumentException(
                        "unfinished evaluator cannot carry an outcome"
                    );
                }
            } else {
                score = optionalPercentage(score, "score");
                scoreContribution = optionalPercentage(
                    scoreContribution,
                    "scoreContribution"
                );
                penaltyContribution = optionalPercentage(
                    penaltyContribution,
                    "penaltyContribution"
                );
            }
            if (numeric) {
                if (outcomeCode != null) {
                    throw new IllegalArgumentException(
                        "numeric evaluator result cannot carry an outcome"
                    );
                }
                if (status == EvaluatorResultStatus.COMPLETED) {
                    if (score == null || rawScore == null || reason == null
                        || scoreScaleVersion == null) {
                        throw new IllegalArgumentException(
                            "completed numeric evaluator requires score lineage"
                        );
                    }
                    rawScore = numericFraction(rawScore, "rawScore");
                    reason = bounded(reason, "reason", 1_000);
                    scoreScaleVersion = bounded(
                        scoreScaleVersion,
                        "scoreScaleVersion",
                        160
                    );
                    if (penaltyContribution != null) {
                        throw new IllegalArgumentException(
                            "numeric evaluator does not own penalty contribution"
                        );
                    }
                }
                if (scoreGroupId != null) {
                    scoreGroupId = machineCode(scoreGroupId, "scoreGroupId");
                    configuredFormulaWeight = formulaFraction(
                        configuredFormulaWeight,
                        "configuredFormulaWeight"
                    );
                    effectiveFormulaWeight = optionalFormulaFraction(
                        effectiveFormulaWeight,
                        "effectiveFormulaWeight"
                    );
                    weightedFormulaContribution = optionalFormulaFraction(
                        weightedFormulaContribution,
                        "weightedFormulaContribution"
                    );
                    if ((effectiveFormulaWeight == null)
                        != (weightedFormulaContribution == null)
                        || effectiveFormulaWeight != null
                        && rawScore == null) {
                        throw new IllegalArgumentException(
                            "numeric formula contribution is incomplete"
                        );
                    }
                } else if (configuredFormulaWeight != null
                    || effectiveFormulaWeight != null
                    || weightedFormulaContribution != null) {
                    throw new IllegalArgumentException(
                        "numeric formula weights require a score group"
                    );
                }
            } else if (rawScore != null || reason != null
                || !evidence.isEmpty() || scoreScaleVersion != null
                || scoreGroupId != null || configuredFormulaWeight != null
                || effectiveFormulaWeight != null
                || weightedFormulaContribution != null) {
                throw new IllegalArgumentException(
                    "categorical evaluator cannot carry numeric result fields"
                );
            }
        }

        public EvaluatorResultEnvelope withFormulaContribution(
            EvaluatorContribution contribution
        ) {
            Objects.requireNonNull(contribution, "contribution");
            if (!evaluatorCode.equals(contribution.evaluatorCode())
                || !evaluatorVersionId.equals(
                contribution.evaluatorVersionId()
            ) || applicability != contribution.applicability()
                || executionStatus != contribution.executionStatus()) {
                throw new IllegalArgumentException(
                    "formula contribution does not match evaluator result"
                );
            }
            return new EvaluatorResultEnvelope(
                evaluatorCode,
                evaluatorVersionId,
                evaluatorVersion,
                definitionDigest,
                familyCode,
                taskType,
                status,
                applicable,
                resultSchemaVersion,
                outcomeCode,
                safeSummaryCode,
                score,
                contribution.weightedContribution() == null
                    ? null
                    : contribution.weightedContribution().multiply(
                    BigDecimal.valueOf(100)
                ),
                penaltyContribution,
                decisionAuthority,
                rawScore,
                reason,
                evidence,
                scoreScaleVersion,
                applicability,
                executionStatus,
                contribution.groupId(),
                contribution.configuredWeight(),
                contribution.effectiveWeight(),
                contribution.weightedContribution()
            );
        }

        private static EvaluatorExecutionStatus legacyExecutionStatus(
            EvaluatorResultStatus value
        ) {
            return switch (value) {
                case COMPLETED, ABSTAINED ->
                    EvaluatorExecutionStatus.COMPLETED;
                case SKIPPED, UNAVAILABLE ->
                    EvaluatorExecutionStatus.NOT_CALLED;
                case FAILED -> EvaluatorExecutionStatus.MODEL_ERROR;
            };
        }

        private static String evaluatorCode(String value) {
            String normalized = bounded(value, "evaluatorCode", 120);
            if (!normalized.matches("[A-Z][A-Z0-9_]*")) {
                throw new IllegalArgumentException("evaluatorCode is invalid");
            }
            return normalized;
        }

        private static String familyCode(String value) {
            String normalized = bounded(value, "familyCode", 80);
            if (!normalized.matches("[A-Z][A-Z0-9_]*")) {
                throw new IllegalArgumentException("familyCode is invalid");
            }
            return normalized;
        }

        private static BigDecimal optionalPercentage(
            BigDecimal value,
            String field
        ) {
            if (value == null) {
                return null;
            }
            if (value.compareTo(BigDecimal.ZERO) < 0
                || value.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new IllegalArgumentException(
                    field + " must be within [0, 100]"
                );
            }
            return value.setScale(3, RoundingMode.HALF_UP);
        }

        private static BigDecimal numericFraction(
            BigDecimal value,
            String field
        ) {
            if (value.compareTo(BigDecimal.ZERO) < 0
                || value.compareTo(BigDecimal.ONE) > 0
                || value.stripTrailingZeros().scale() > 4) {
                throw new IllegalArgumentException(
                    field + " must be a bounded score within [0, 1]"
                );
            }
            return value.stripTrailingZeros();
        }

        private static BigDecimal formulaFraction(
            BigDecimal value,
            String field
        ) {
            if (value.compareTo(BigDecimal.ZERO) < 0
                || value.compareTo(BigDecimal.ONE) > 0
                || value.stripTrailingZeros().scale() > 12) {
                throw new IllegalArgumentException(
                    field + " must be a bounded formula value within [0, 1]"
                );
            }
            return value.stripTrailingZeros();
        }

        private static BigDecimal optionalFormulaFraction(
            BigDecimal value,
            String field
        ) {
            return value == null ? null : formulaFraction(value, field);
        }
    }
}
