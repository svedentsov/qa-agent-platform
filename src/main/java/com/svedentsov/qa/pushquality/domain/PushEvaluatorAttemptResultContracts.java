package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionAttemptSubject;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Immutable, allowlisted model results; never a row's final applicability or business verdict. */
public final class PushEvaluatorAttemptResultContracts {
    private PushEvaluatorAttemptResultContracts() { }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record AttemptResultEvidence(SemanticContentField field, String quote, Integer occurrence,
                                        Integer startCodePoint, Integer endCodePoint) {
        public AttemptResultEvidence {
            Objects.requireNonNull(field, "field");
            if (quote == null || quote.isBlank() || quote.codePointCount(0, quote.length()) > 1024) {
                throw new IllegalArgumentException("Attempt result evidence is invalid");
            }
            boolean numeric = occurrence != null && occurrence >= 1 && occurrence <= 32
                && startCodePoint == null && endCodePoint == null;
            boolean categorical = occurrence == null && startCodePoint != null && endCodePoint != null
                && startCodePoint >= 0 && endCodePoint > startCodePoint && endCodePoint <= 32768
                && quote.codePointCount(0, quote.length()) <= 512;
            if (!numeric && !categorical) throw new IllegalArgumentException("Attempt evidence coordinates are invalid");
        }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record AttemptResultValues(String outputSchemaVersion, BigDecimal rawScore, String reason,
        EvaluatorOutcome outcome, EvaluatorReasonCode reasonCode, EvaluatorRationaleCode rationaleCode,
        AbstainReason abstainReason, List<AttemptResultEvidence> evidence) {
        public AttemptResultValues {
            evidence = List.copyOf(evidence);
            if (evidence.stream().distinct().count() != evidence.size()) {
                throw new IllegalArgumentException("Attempt result evidence must be distinct");
            }
            boolean valid;
            if ("configurable-evaluator-score-v2".equals(outputSchemaVersion)) {
                valid = rawScore != null && rawScore.compareTo(BigDecimal.ZERO) >= 0
                    && rawScore.compareTo(BigDecimal.ONE) <= 0 && reason != null && !reason.isBlank()
                    && reason.codePointCount(0, reason.length()) <= 1000 && outcome == null && reasonCode == null
                    && rationaleCode == null && abstainReason == null && evidence.size() <= 4
                    && evidence.stream().allMatch(value -> value.occurrence() != null);
            } else if ("configurable-evaluator-v1".equals(outputSchemaVersion) && outcome != null) {
                EvaluatorReasonCode expected = switch (outcome) {
                    case COMPLIANT -> EvaluatorReasonCode.RULE_COMPLIANT;
                    case MINOR_DEVIATION -> EvaluatorReasonCode.MINOR_DEVIATION_OBSERVED;
                    case MAJOR_DEVIATION -> EvaluatorReasonCode.MAJOR_DEVIATION_OBSERVED;
                    case VIOLATION -> EvaluatorReasonCode.RULE_VIOLATION_OBSERVED;
                    case REVIEW -> EvaluatorReasonCode.MANUAL_REVIEW_REQUIRED;
                    case ABSTAIN -> null;
                };
                boolean negative = List.of(EvaluatorOutcome.MINOR_DEVIATION, EvaluatorOutcome.MAJOR_DEVIATION,
                    EvaluatorOutcome.VIOLATION).contains(outcome);
                valid = rawScore == null && reason == null && reasonCode == expected && evidence.size() <= 1
                    && evidence.stream().allMatch(value -> value.occurrence() == null)
                    && (outcome == EvaluatorOutcome.ABSTAIN
                        ? abstainReason != null && evidence.isEmpty() && rationaleCode == null
                        : abstainReason == null && (negative
                            ? evidence.isEmpty() == (rationaleCode == null)
                            : evidence.isEmpty() && rationaleCode == null));
            } else valid = false;
            if (!valid) throw new IllegalArgumentException("Attempt result values are inconsistent");
        }

        public static AttemptResultValues from(ConfigurableEvaluatorScoreResult value) {
            return new AttemptResultValues("configurable-evaluator-score-v2", value.score(), value.reason(),
                null, null, null, null, value.evidence().stream().map(e ->
                    new AttemptResultEvidence(e.field(), e.quote(), e.occurrence(), null, null)).toList());
        }

        public static AttemptResultValues from(ConfigurableEvaluatorResult value) {
            var e = value.evidence();
            return new AttemptResultValues("configurable-evaluator-v1", null, null, value.outcome(),
                value.reasonCode(), value.rationaleCode(), value.abstainReason(), e == null ? List.of()
                    : List.of(new AttemptResultEvidence(e.field(), e.excerpt(), null, e.startCodePoint(), e.endCodePoint())));
        }
    }

    public record ExecutionAttemptResult(String contractVersion, UUID projectId, String evaluatorCode,
        UUID evaluatorVersionId, UUID runId, UUID attemptId, String attemptStatus, ExecutionAttemptSubject subject,
        UUID stageResultId, String resultStatus, String unavailableReason, AttemptResultValues values) {
        public ExecutionAttemptResult {
            if (!PushEvaluatorExecutionContracts.CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException("Attempt result contract version is invalid");
            }
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = PushGlobalEvaluatorContracts.evaluatorCode(evaluatorCode);
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(attemptId, "attemptId");
            Objects.requireNonNull(subject, "subject");
            if (attemptStatus == null || attemptStatus.isBlank()) {
                throw new IllegalArgumentException("Attempt status is required");
            }
            boolean pending = "QUEUED".equals(attemptStatus) || "RUNNING".equals(attemptStatus);
            boolean valid = switch (resultStatus) {
                case "AVAILABLE" -> stageResultId != null && values != null && unavailableReason == null;
                case "UNAVAILABLE" -> stageResultId != null && values == null
                    && "RESULT_VALUES_NOT_PERSISTED".equals(unavailableReason);
                case "PENDING" -> stageResultId == null && values == null && pending
                    && "RESULT_PENDING".equals(unavailableReason);
                case "NOT_PRODUCED" -> stageResultId == null && values == null && !pending
                    && "RESULT_NOT_PRODUCED".equals(unavailableReason);
                default -> false;
            };
            if (!valid) throw new IllegalArgumentException("Attempt result state is inconsistent");
        }
    }
}
