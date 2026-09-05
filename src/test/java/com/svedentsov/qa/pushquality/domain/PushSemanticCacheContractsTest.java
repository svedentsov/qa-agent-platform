package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FingerprintComponent;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FullEvaluationFingerprint;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticCacheContractsTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "00000000-0000-0000-0000-000000000101"
    );
    private static final String CONTENT_HASH = "1".repeat(64);

    @Test
    void everyRequiredDimensionChangesTheEvaluationFingerprint() {
        FullEvaluationFingerprint baseline = fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                components()
        );

        for (FingerprintComponent component : FingerprintComponent.values()) {
            EnumMap<FingerprintComponent, String> changed =
                    new EnumMap<>(components());
            changed.put(component, alternative(component));

            assertThat(fingerprint(
                    PROJECT_ID,
                    CONTENT_HASH,
                    SemanticTaskType.CLAIM_EXTRACT,
                    changed
            ).digest())
                    .as("component %s", component)
                    .isNotEqualTo(baseline.digest());
        }
    }

    @Test
    void projectContentAndTaskAreExactIdentityDimensions() {
        FullEvaluationFingerprint baseline = fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                components()
        );

        assertThat(fingerprint(
                UUID.fromString(
                        "00000000-0000-0000-0000-000000000102"
                ),
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                components()
        ).digest()).isNotEqualTo(baseline.digest());
        assertThat(fingerprint(
                PROJECT_ID,
                "2".repeat(64),
                SemanticTaskType.CLAIM_EXTRACT,
                components()
        ).digest()).isNotEqualTo(baseline.digest());
        assertThat(fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.TONE_SAFETY_CLASSIFY,
                components()
        ).digest()).isNotEqualTo(baseline.digest());
    }

    @Test
    void registryRejectsAnyMissingDimension() {
        EnumMap<FingerprintComponent, String> incomplete =
                new EnumMap<>(components());
        incomplete.remove(FingerprintComponent.SANITIZER_VERSION);

        assertThatThrownBy(() -> fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                incomplete
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("SANITIZER_VERSION");
    }

    @Test
    void canonicalFormsProduceOneStableDigest() {
        EnumMap<FingerprintComponent, String> left =
                new EnumMap<>(components());
        left.put(FingerprintComponent.MODEL_PROVIDER, "fcm");
        left.put(FingerprintComponent.TEMPERATURE, "1.00");
        left.put(FingerprintComponent.TOP_K, "001");
        left.put(
                FingerprintComponent.MODEL_WEIGHTS_DIGEST,
                "sha256:" + "A".repeat(64)
        );

        EnumMap<FingerprintComponent, String> right =
                new EnumMap<>(components());
        right.put(FingerprintComponent.MODEL_PROVIDER, "FCM");
        right.put(FingerprintComponent.TEMPERATURE, "1");
        right.put(FingerprintComponent.TOP_K, "1");
        right.put(
                FingerprintComponent.MODEL_WEIGHTS_DIGEST,
                "a".repeat(64)
        );

        assertThat(fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                left
        ).digest()).isEqualTo(fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                right
        ).digest());
    }

    @Test
    void manifestAndStringRepresentationCannotCarryManualOrPrivateState() {
        EnumMap<FingerprintComponent, String> manifest =
                new EnumMap<>(components());
        manifest.put(
                FingerprintComponent.PROMPT_VERSION,
                "private-looking-token-v1"
        );
        FullEvaluationFingerprint fingerprint = fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                manifest
        );

        assertThat(java.util.List.of(FingerprintComponent.values()))
                .extracting(Enum::name)
                .noneMatch(name -> name.contains("MANUAL"))
                .noneMatch(name -> name.contains("VERDICT"))
                .noneMatch(name -> name.contains("USER_ID"))
                .noneMatch(name -> name.contains("TITLE"))
                .noneMatch(name -> name.contains("BODY"))
                .noneMatch(name -> name.contains("CALIBRATION"));
        assertThat(fingerprint.toString())
                .doesNotContain(CONTENT_HASH)
                .doesNotContain("private-looking-token-v1")
                .contains("[VERSIONED_MANIFEST_REDACTED]");
    }

    @Test
    void registryExplicitlyPinsRuntimePromptAndValidatorContent() {
        assertThat(java.util.Set.of(FingerprintComponent.values()))
                .contains(
                        FingerprintComponent.PROMPT_DIGEST,
                        FingerprintComponent.RUBRIC_DIGEST,
                        FingerprintComponent.TAXONOMY_DIGEST,
                        FingerprintComponent.RUNTIME_CONTAINER_IMAGE_DIGEST,
                        FingerprintComponent.RUNTIME_PARALLELISM,
                        FingerprintComponent.RUN_BUDGET_POLICY_VERSION,
                        FingerprintComponent.SCHEMA_VALIDATOR_VERSION,
                        FingerprintComponent.OUTPUT_VALIDATOR_VERSION
                );
    }

    @Test
    void canonicalFingerprintHasAFrozenCompatibilityVector() {
        // v4 deliberately invalidates v3 keys: resolved inference identity and
        // explicitly named policy timeout are now mandatory manifest components.
        assertThat(PushSemanticCacheContracts.FINGERPRINT_VERSION)
                .isEqualTo("push-semantic-evaluation-fingerprint-v4");
        assertThat(fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                components()
        ).digest()).isEqualTo(
                "1fc373289cf39ff01ef726d23519589fd8989d0d7c46f4be5fd60b91a6514f90"
        ).isNotEqualTo("489f3d05328f16b7ef44033acf34c35344636a80818fe064742cbae171165679");
    }

    @Test
    void canonicalizationRejectsUnboundedDecimalsAndMalformedTokens() {
        EnumMap<FingerprintComponent, String> decimalBomb =
                new EnumMap<>(components());
        decimalBomb.put(
                FingerprintComponent.TEMPERATURE,
                "1E-100000000"
        );
        EnumMap<FingerprintComponent, String> unicodeCode =
                new EnumMap<>(components());
        unicodeCode.put(FingerprintComponent.MODEL_PROVIDER, "paß");
        EnumMap<FingerprintComponent, String> versionBomb =
                new EnumMap<>(components());
        versionBomb.put(
                FingerprintComponent.OUTPUT_VALIDATOR_VERSION,
                "v".repeat(257)
        );

        assertThatThrownBy(() -> fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                decimalBomb
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                unicodeCode
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                versionBomb
        )).isInstanceOf(IllegalArgumentException.class);
    }

    static FullEvaluationFingerprint fingerprint(
            UUID projectId,
            String contentHash,
            SemanticTaskType taskType,
            Map<FingerprintComponent, String> components
    ) {
        return new FullEvaluationFingerprint(
                projectId,
                contentHash,
                taskType,
                components
        );
    }

    static EnumMap<FingerprintComponent, String> components() {
        EnumMap<FingerprintComponent, String> result =
                new EnumMap<>(FingerprintComponent.class);
        for (FingerprintComponent component : FingerprintComponent.values()) {
            result.put(component, baseValue(component));
        }
        result.put(
                FingerprintComponent.OUTPUT_SCHEMA_VERSION,
                "claim-extract-v1"
        );
        return result;
    }

    private static String baseValue(FingerprintComponent component) {
        return switch (component.valueKind()) {
            case CODE -> "PINNED";
            case VERSION -> "pinned-v1";
            case SHA256 -> "a".repeat(64);
            case UNSIGNED_INTEGER -> "1";
            case SIGNED_INTEGER -> "424242";
            case DECIMAL -> "1.0";
            case BOOLEAN -> "false";
        };
    }

    private static String alternative(FingerprintComponent component) {
        return switch (component.valueKind()) {
            case CODE -> "CHANGED";
            case VERSION -> "changed-v2";
            case SHA256 -> "b".repeat(64);
            case UNSIGNED_INTEGER -> "2";
            case SIGNED_INTEGER -> "424243";
            case DECIMAL -> "2.5";
            case BOOLEAN -> "true";
        };
    }
}
