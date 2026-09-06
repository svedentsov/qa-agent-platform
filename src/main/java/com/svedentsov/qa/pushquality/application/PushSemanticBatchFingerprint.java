package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.ExpectedReference;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;

import java.time.Instant;
import java.util.*;

/**
 * Canonical metadata fingerprint for a private semantic batch capability.
 */
public final class PushSemanticBatchFingerprint {

    public static final String RESOLVED_INFERENCE_VERSION =
        "push-semantic-private-batch-fingerprint-v2";

    private PushSemanticBatchFingerprint() {
    }

    public static String digest(
        UUID projectId,
        UUID runId,
        EvaluationSubjectType evaluationSubjectType,
        UUID evaluationSubjectId,
        UUID semanticBatchId,
        UUID artifactId,
        SemanticTaskType taskType,
        String configFingerprint,
        String taskInputFingerprint,
        PushSemanticBatchVersions versions,
        Instant retentionDeadline,
        List<ExpectedReference> expectedReferences
    ) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put(
            "projectId",
            Objects.requireNonNull(projectId, "projectId").toString()
        );
        root.put(
            "runId",
            Objects.requireNonNull(runId, "runId").toString()
        );
        root.put(
            "evaluationSubjectType",
            Objects.requireNonNull(
                evaluationSubjectType,
                "evaluationSubjectType"
            ).name()
        );
        root.put(
            "evaluationSubjectId",
            Objects.requireNonNull(
                evaluationSubjectId,
                "evaluationSubjectId"
            ).toString()
        );
        root.put(
            "semanticBatchId",
            Objects.requireNonNull(
                semanticBatchId,
                "semanticBatchId"
            ).toString()
        );
        root.put(
            "artifactId",
            Objects.requireNonNull(artifactId, "artifactId").toString()
        );
        root.put(
            "semanticTaskType",
            Objects.requireNonNull(taskType, "taskType").name()
        );
        root.put(
            "configFingerprint",
            requireHash(configFingerprint, "configFingerprint")
        );
        root.put(
            "taskInputFingerprint",
            requireHash(
                taskInputFingerprint,
                "taskInputFingerprint"
            )
        );
        PushSemanticBatchVersions exactVersions = Objects.requireNonNull(
            versions,
            "versions"
        );
        if (exactVersions.resolvedInferenceManifest() == null) {
            throw new FingerprintRejectedException(
                FingerprintViolation.RESOLVED_INFERENCE_MANIFEST_MISSING
            );
        }
        root.put("versions", exactVersions);
        root.put(
            "retentionDeadline",
            Objects.requireNonNull(
                retentionDeadline,
                "retentionDeadline"
            ).toString()
        );
        root.put(
            "expectedReferences",
            List.copyOf(expectedReferences)
        );
        return PushSemanticCanonicalTreeDigest.digest(
            RESOLVED_INFERENCE_VERSION,
            root
        );
    }

    public enum FingerprintViolation {
        RESOLVED_INFERENCE_MANIFEST_MISSING
    }

    public static final class FingerprintRejectedException
        extends IllegalStateException {

        private final FingerprintViolation violation;

        private FingerprintRejectedException(
            FingerprintViolation violation
        ) {
            super(
                "semantic batch fingerprint rejected: "
                    + violation.name()
            );
            this.violation = Objects.requireNonNull(
                violation,
                "violation"
            );
        }

        public FingerprintViolation violation() {
            return violation;
        }
    }

    private static String requireHash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                field + " must be a lowercase SHA-256 hash"
            );
        }
        return value;
    }
}
