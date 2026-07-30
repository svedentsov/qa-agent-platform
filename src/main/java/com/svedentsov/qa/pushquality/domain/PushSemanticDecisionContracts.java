package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationReason;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Canonical backend-owned trust state for narrow semantic task results.
 */
public final class PushSemanticDecisionContracts {

    public static final String REVIEW_ROUTING_POLICY_VERSION =
            "push-semantic-review-routing-v1";

    private PushSemanticDecisionContracts() {
    }

    public enum CalibrationStatus {
        NOT_APPLICABLE,
        UNCALIBRATED,
        CALIBRATED,
        DEGRADED
    }

    public enum VerificationStatus {
        NOT_REQUIRED,
        ACCEPT,
        REJECT,
        ABSTAIN;

        public static VerificationStatus fromModelDecision(
                VerificationDecision decision
        ) {
            return switch (Objects.requireNonNull(decision, "decision")) {
                case ACCEPT -> ACCEPT;
                case REJECT -> REJECT;
                case ABSTAIN -> ABSTAIN;
            };
        }
    }

    public enum GatingMode {
        AUTOMATIC_GATE_ELIGIBLE,
        ADVISORY_ONLY
    }

    public enum ManualReviewReason {
        TASK_ABSTAINED,
        VERIFIER_ABSTAINED,
        UNCALIBRATED_PROFILE,
        DEGRADED_PROFILE
    }

    /**
     * Historical backend calibration metadata, never a per-item probability.
     */
    public record CalibrationMetadata(
            CalibrationStatus calibrationStatus,
            BigDecimal calibratedReliability,
            String calibrationProfileVersion
    ) {

        public CalibrationMetadata {
            calibrationStatus = Objects.requireNonNull(
                    calibrationStatus,
                    "calibrationStatus"
            );
            if (calibrationStatus == CalibrationStatus.NOT_APPLICABLE) {
                if (calibratedReliability != null
                        || calibrationProfileVersion != null) {
                    throw new IllegalArgumentException(
                            "non-model scope cannot carry calibration data"
                    );
                }
            } else {
                calibrationProfileVersion = version(
                        calibrationProfileVersion
                );
            }
            if (calibrationStatus == CalibrationStatus.CALIBRATED) {
                calibratedReliability = reliability(
                        calibratedReliability,
                        true
                );
            } else if (calibrationStatus == CalibrationStatus.DEGRADED) {
                calibratedReliability = reliability(
                        calibratedReliability,
                        false
                );
            } else if (calibratedReliability != null) {
                throw new IllegalArgumentException(
                        "uncalibrated scope cannot expose reliability"
                );
            }
        }
    }

    /**
     * Server-classified semantic state. No raw content or evidence is accepted.
     */
    public record SemanticReviewInput(
            ItemResultStatus taskStatus,
            AbstainReason abstainReason,
            boolean verificationRequired,
            VerificationStatus verificationStatus,
            VerificationReason verificationReason
    ) {

        public SemanticReviewInput {
            taskStatus = Objects.requireNonNull(taskStatus, "taskStatus");
            verificationStatus = Objects.requireNonNull(
                    verificationStatus,
                    "verificationStatus"
            );
            boolean taskAbstained = taskStatus == ItemResultStatus.ABSTAIN;
            if (taskAbstained != (abstainReason != null)) {
                throw new IllegalArgumentException(
                        "task abstention state is inconsistent"
                );
            }
            if (taskStatus != ItemResultStatus.COMPLETED
                    && verificationRequired) {
                throw new IllegalArgumentException(
                        "only a completed candidate can require verification"
                );
            }
            validateVerification(
                    verificationRequired,
                    verificationStatus,
                    verificationReason
            );
        }
    }

    private static void validateVerification(
            boolean required,
            VerificationStatus status,
            VerificationReason reason
    ) {
        if (!required) {
            if (status != VerificationStatus.NOT_REQUIRED || reason != null) {
                throw new IllegalArgumentException(
                        "non-applicable verification must be NOT_REQUIRED"
                );
            }
            return;
        }
        boolean accepted = status == VerificationStatus.ACCEPT
                && reason == VerificationReason.EVIDENCE_SUPPORTS_RULE;
        boolean rejected = status == VerificationStatus.REJECT
                && (reason
                == VerificationReason.EVIDENCE_DOES_NOT_SUPPORT_RULE
                || reason == VerificationReason.CANDIDATE_OUT_OF_SCOPE);
        boolean abstained = status == VerificationStatus.ABSTAIN
                && reason == VerificationReason.INSUFFICIENT_CONTEXT;
        if (!accepted && !rejected && !abstained) {
            throw new IllegalArgumentException(
                    "verification state is inconsistent"
            );
        }
    }

    private static BigDecimal reliability(
            BigDecimal value,
            boolean required
    ) {
        if (value == null) {
            if (required) {
                throw new IllegalArgumentException(
                        "calibrated profile requires historical reliability"
                );
            }
            return null;
        }
        if (value.compareTo(BigDecimal.ZERO) < 0
                || value.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException(
                    "calibrated reliability must be between zero and one"
            );
        }
        try {
            return value.setScale(6, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException excessivePrecision) {
            throw new IllegalArgumentException(
                    "calibrated reliability exceeds storage precision",
                    excessivePrecision
            );
        }
    }

    private static String version(String value) {
        if (value == null
                || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,79}")) {
            throw new IllegalArgumentException(
                    "calibration profile version is required and bounded"
            );
        }
        return value;
    }
}
