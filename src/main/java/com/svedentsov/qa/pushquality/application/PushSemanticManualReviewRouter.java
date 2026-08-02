package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationMetadata;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .ManualReviewReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .SemanticReviewInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .VerificationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDecisionContracts.REVIEW_ROUTING_POLICY_VERSION;

/**
 * Pure fail-closed policy for semantic uncertainty and calibration state.
 */
@Component
public final class PushSemanticManualReviewRouter {

    public SemanticReviewRouting route(
            SemanticReviewInput input,
            PushSemanticCalibrationReceipt calibrationReceipt
    ) {
        SemanticReviewInput requiredInput = Objects.requireNonNull(
                input,
                "input"
        );
        CalibrationMetadata calibration = Objects.requireNonNull(
                calibrationReceipt,
                "calibrationReceipt"
        ).metadata();
        if (calibration.calibrationStatus()
                == CalibrationStatus.NOT_APPLICABLE) {
            throw new IllegalArgumentException(
                    "semantic model routing requires calibration metadata"
            );
        }

        EnumSet<ManualReviewReason> reasons = EnumSet.noneOf(
                ManualReviewReason.class
        );
        if (requiredInput.taskStatus() == ItemResultStatus.ABSTAIN) {
            reasons.add(ManualReviewReason.TASK_ABSTAINED);
        }
        if (requiredInput.verificationStatus()
                == VerificationStatus.ABSTAIN) {
            reasons.add(ManualReviewReason.VERIFIER_ABSTAINED);
        }
        if (calibration.calibrationStatus()
                == CalibrationStatus.UNCALIBRATED) {
            reasons.add(ManualReviewReason.UNCALIBRATED_PROFILE);
        } else if (calibration.calibrationStatus()
                == CalibrationStatus.DEGRADED) {
            reasons.add(ManualReviewReason.DEGRADED_PROFILE);
        }
        return new SemanticReviewRouting(reasons);
    }

    /**
     * Router-authored additive signal. It never decides row verdict or score.
     */
    public static final class SemanticReviewRouting {

        private final boolean requiresManualReview;
        private final GatingMode gatingMode;
        private final List<ManualReviewReason> reasonCodes;
        private final String policyVersion;

        private SemanticReviewRouting(
                EnumSet<ManualReviewReason> reasons
        ) {
            requiresManualReview = !reasons.isEmpty();
            gatingMode = requiresManualReview
                    ? GatingMode.ADVISORY_ONLY
                    : GatingMode.AUTOMATIC_GATE_ELIGIBLE;
            reasonCodes = List.copyOf(reasons);
            policyVersion = REVIEW_ROUTING_POLICY_VERSION;
        }

        public boolean requiresManualReview() {
            return requiresManualReview;
        }

        public boolean semanticIncomplete() {
            return requiresManualReview;
        }

        public GatingMode gatingMode() {
            return gatingMode;
        }

        public List<ManualReviewReason> reasonCodes() {
            return reasonCodes;
        }

        public String policyVersion() {
            return policyVersion;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof SemanticReviewRouting routing)) {
                return false;
            }
            return requiresManualReview == routing.requiresManualReview
                    && gatingMode == routing.gatingMode
                    && reasonCodes.equals(routing.reasonCodes)
                    && policyVersion.equals(routing.policyVersion);
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    requiresManualReview,
                    gatingMode,
                    reasonCodes,
                    policyVersion
            );
        }

        @Override
        public String toString() {
            return "SemanticReviewRouting[requiresManualReview="
                    + requiresManualReview
                    + ", gatingMode="
                    + gatingMode
                    + ", reasonCodes="
                    + reasonCodes
                    + ", policyVersion="
                    + policyVersion
                    + "]";
        }
    }
}
