package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticOllamaCapabilityProbe.CapabilityDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationMetadata;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Temporary fail-closed issuer for the pinned uncalibrated runtime profile.
 * Calibrated/degraded receipts remain exclusively the responsibility of the
 * calibration registry introduced by PCQG-E2-21.
 */
@Component
public final class PushSemanticRuntimeCalibrationIssuer {

    public PushSemanticCalibrationReceipt issueUncalibrated(
            CapabilityDecision capability,
            String calibrationProfileVersion
    ) {
        CapabilityDecision required = Objects.requireNonNull(
                capability,
                "capability"
        );
        if (!required.compatible()
                || required.calibrationStatus()
                != CalibrationStatus.UNCALIBRATED
                || required.gatingMode() != GatingMode.ADVISORY_ONLY) {
            throw new IllegalArgumentException(
                    "runtime is not eligible for an uncalibrated receipt"
            );
        }
        return new PushSemanticCalibrationReceipt(
                new CalibrationMetadata(
                        CalibrationStatus.UNCALIBRATED,
                        null,
                        calibrationProfileVersion
                )
        );
    }
}
