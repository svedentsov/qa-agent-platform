package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationReason;

import java.util.Objects;

/**
 * Canonical backend-owned trust state for narrow semantic task results.
 */
public final class PushSemanticDecisionContracts {

    public static final String REVIEW_ROUTING_POLICY_VERSION =
            "push-semantic-review-routing-v1";

    private PushSemanticDecisionContracts() {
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
        VERIFIER_ABSTAINED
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

}
