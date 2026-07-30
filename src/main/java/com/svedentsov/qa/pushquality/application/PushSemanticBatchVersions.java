package com.svedentsov.qa.pushquality.application;

/**
 * Complete immutable version binding for one private semantic batch.
 */
public record PushSemanticBatchVersions(
        String evaluationProfileVersion,
        String promptVersion,
        String promptDigest,
        String rubricVersion,
        String rubricDigest,
        String outputSchemaVersion,
        String outputSchemaDigest,
        String modelCapabilityProfileVersion,
        String modelFingerprint,
        String calibrationProfileVersion,
        String recommendationPolicyVersion,
        String sanitizerVersion,
        String referenceSnapshotVersion
) {

    public PushSemanticBatchVersions {
        evaluationProfileVersion = version(
                evaluationProfileVersion,
                "evaluationProfileVersion"
        );
        promptVersion = version(promptVersion, "promptVersion");
        promptDigest = hash(promptDigest, "promptDigest");
        rubricVersion = version(rubricVersion, "rubricVersion");
        rubricDigest = hash(rubricDigest, "rubricDigest");
        outputSchemaVersion = version(
                outputSchemaVersion,
                "outputSchemaVersion"
        );
        outputSchemaDigest = hash(
                outputSchemaDigest,
                "outputSchemaDigest"
        );
        modelCapabilityProfileVersion = version(
                modelCapabilityProfileVersion,
                "modelCapabilityProfileVersion"
        );
        modelFingerprint = hash(
                modelFingerprint,
                "modelFingerprint"
        );
        calibrationProfileVersion = version(
                calibrationProfileVersion,
                "calibrationProfileVersion"
        );
        recommendationPolicyVersion = version(
                recommendationPolicyVersion,
                "recommendationPolicyVersion"
        );
        sanitizerVersion = version(
                sanitizerVersion,
                "sanitizerVersion"
        );
        referenceSnapshotVersion = version(
                referenceSnapshotVersion,
                "referenceSnapshotVersion"
        );
    }

    private static String version(String value, String field) {
        if (value == null
                || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(
                    field + " must be a bounded version"
            );
        }
        return value;
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256 hash"
            );
        }
        return value;
    }
}
