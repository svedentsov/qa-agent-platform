package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticBatchFingerprintTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID SUBJECT_ID = UUID.fromString(
        "30000000-0000-0000-0000-000000000001"
    );
    private static final UUID BATCH_ID = UUID.fromString(
        "40000000-0000-0000-0000-000000000001"
    );
    private static final UUID ARTIFACT_ID = UUID.fromString(
        "50000000-0000-0000-0000-000000000001"
    );
    private static final Instant RETENTION_DEADLINE = Instant.parse(
        "2026-09-21T00:00:00Z"
    );

    @Test
    void missingResolvedInferenceManifestIsAnExplicitTypedFailure() {
        assertThatThrownBy(() -> digest(versions(null)))
            .isInstanceOf(
                PushSemanticBatchFingerprint.FingerprintRejectedException.class
            )
            .satisfies(error -> {
                var rejected =
                    (PushSemanticBatchFingerprint.FingerprintRejectedException)
                        error;
                assertThat(rejected.violation()).isEqualTo(
                    PushSemanticBatchFingerprint.FingerprintViolation
                        .RESOLVED_INFERENCE_MANIFEST_MISSING
                );
            });
    }

    @Test
    void resolvedInferenceManifestIsPartOfTheCanonicalFingerprint() {
        var first = PushSemanticResolvedInferenceManifest.resolve(
            SemanticTaskType.CLAIM_EXTRACT,
            null
        );
        var second = PushSemanticResolvedInferenceManifest.resolve(
            SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
            null
        );

        assertThat(digest(versions(first)))
            .matches("[0-9a-f]{64}")
            .isNotEqualTo(digest(versions(second)));
    }

    private static String digest(PushSemanticBatchVersions versions) {
        return PushSemanticBatchFingerprint.digest(
            PROJECT_ID,
            RUN_ID,
            EvaluationSubjectType.BATCH_RUN,
            RUN_ID,
            BATCH_ID,
            ARTIFACT_ID,
            SemanticTaskType.CLAIM_EXTRACT,
            "1".repeat(64),
            "2".repeat(64),
            versions,
            RETENTION_DEADLINE,
            List.of()
        );
    }

    private static PushSemanticBatchVersions versions(
        PushSemanticResolvedInferenceManifest.Manifest manifest
    ) {
        return new PushSemanticBatchVersions(
            "profile-v1",
            "prompt-v1",
            "3".repeat(64),
            "rubric-v1",
            "4".repeat(64),
            "output-v1",
            "5".repeat(64),
            "capability-v1",
            "6".repeat(64),
            PushSemanticBatchSanitizer.VERSION,
            "references-v1",
            manifest
        );
    }
}
