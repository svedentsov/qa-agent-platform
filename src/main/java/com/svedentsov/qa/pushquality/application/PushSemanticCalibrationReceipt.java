package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationMetadata;

import java.util.Objects;

/**
 * Application-internal capability proving backend ownership of calibration.
 *
 * <p>The package-private constructor prevents API and infrastructure callers
 * from claiming a calibrated profile. The calibration registry introduced by
 * PCQG-E2-21 is the intended production issuer.</p>
 */
public final class PushSemanticCalibrationReceipt {

    private final CalibrationMetadata metadata;

    PushSemanticCalibrationReceipt(CalibrationMetadata metadata) {
        this.metadata = Objects.requireNonNull(metadata, "metadata");
    }

    public CalibrationMetadata metadata() {
        return metadata;
    }

    @Override
    public String toString() {
        return "PushSemanticCalibrationReceipt[status="
                + metadata.calibrationStatus()
                + ", profileVersion="
                + metadata.calibrationProfileVersion()
                + ", backendIssued=true]";
    }
}
