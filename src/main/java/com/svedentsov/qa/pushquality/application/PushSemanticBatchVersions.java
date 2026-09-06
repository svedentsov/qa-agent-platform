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
    String sanitizerVersion,
    String referenceSnapshotVersion,
    @com.fasterxml.jackson.annotation.JsonInclude(
        com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL
    ) PushSemanticResolvedInferenceManifest.Manifest resolvedInferenceManifest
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
        sanitizerVersion = version(
            sanitizerVersion,
            "sanitizerVersion"
        );
        referenceSnapshotVersion = version(
            referenceSnapshotVersion,
            "referenceSnapshotVersion"
        );
        if (resolvedInferenceManifest != null
            && resolvedInferenceManifest.runtimeObservation() != null
            && (!modelCapabilityProfileVersion.equals(
                resolvedInferenceManifest.runtimeObservation()
                    .observationVersion())
            || !modelFingerprint.equals(
                resolvedInferenceManifest.runtimeObservation()
                    .fingerprint()))) {
            throw new IllegalArgumentException(
                "Observed inference does not match model capability pins"
            );
        }
    }
    public PushSemanticBatchVersions withResolvedInferenceManifest(
        PushSemanticResolvedInferenceManifest.Manifest inference
    ) {
        var exact = java.util.Objects.requireNonNull(
            inference,
            "resolvedInferenceManifest"
        );
        if (resolvedInferenceManifest != null
            && !resolvedInferenceManifest.equals(exact)) {
            throw new IllegalArgumentException(
                "Semantic batch inference is already frozen"
            );
        }
        String resolvedCapabilityVersion = exact.runtimeObservation() == null
            ? modelCapabilityProfileVersion
            : exact.runtimeObservation().observationVersion();
        String resolvedModelFingerprint = exact.runtimeObservation() == null
            ? modelFingerprint
            : exact.runtimeObservation().fingerprint();
        return resolvedInferenceManifest == null
            ? new PushSemanticBatchVersions(
                evaluationProfileVersion,
                promptVersion,
                promptDigest,
                rubricVersion,
                rubricDigest,
                outputSchemaVersion,
                outputSchemaDigest,
                resolvedCapabilityVersion,
                resolvedModelFingerprint,
                sanitizerVersion,
                referenceSnapshotVersion,
                exact
            )
            : this;
    }

    /**
     * Verifies that this per-call version set is an exact resolution of a
     * run-level base. An observed model may replace only the two legacy model
     * capability columns; every other pin remains byte-for-byte unchanged.
     */
    public boolean resolvedFrom(PushSemanticBatchVersions baseVersions) {
        PushSemanticBatchVersions base = java.util.Objects.requireNonNull(
            baseVersions,
            "baseVersions"
        );
        if (base.resolvedInferenceManifest != null
            && !java.util.Objects.equals(
                base.resolvedInferenceManifest,
                resolvedInferenceManifest
            )) {
            return false;
        }
        var observation = resolvedInferenceManifest == null
            ? null : resolvedInferenceManifest.runtimeObservation();
        String expectedCapability = observation == null
            ? base.modelCapabilityProfileVersion
            : observation.observationVersion();
        String expectedFingerprint = observation == null
            ? base.modelFingerprint
            : observation.fingerprint();
        return evaluationProfileVersion.equals(base.evaluationProfileVersion)
            && promptVersion.equals(base.promptVersion)
            && promptDigest.equals(base.promptDigest)
            && rubricVersion.equals(base.rubricVersion)
            && rubricDigest.equals(base.rubricDigest)
            && outputSchemaVersion.equals(base.outputSchemaVersion)
            && outputSchemaDigest.equals(base.outputSchemaDigest)
            && modelCapabilityProfileVersion.equals(expectedCapability)
            && modelFingerprint.equals(expectedFingerprint)
            && sanitizerVersion.equals(base.sanitizerVersion)
            && referenceSnapshotVersion.equals(base.referenceSnapshotVersion);
    }

    public PushSemanticBatchVersions withoutResolvedInferenceManifest() {
        return resolvedInferenceManifest == null
            ? this
            : new PushSemanticBatchVersions(
                evaluationProfileVersion,
                promptVersion,
                promptDigest,
                rubricVersion,
                rubricDigest,
                outputSchemaVersion,
                outputSchemaDigest,
                modelCapabilityProfileVersion,
                modelFingerprint,
                sanitizerVersion,
                referenceSnapshotVersion,
                null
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
