package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FingerprintComponent;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticEvaluationFingerprintFactoryTest {

    private static final UUID PROJECT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID =
            UUID.fromString("20000000-0000-0000-0000-000000000002");
    private static final UUID SUBJECT_ID =
            UUID.fromString("30000000-0000-0000-0000-000000000003");
    private static final String CONTENT_HASH = "1".repeat(64);

    @Test
    void buildsExactProductionManifestAndBindsTaskInputAndModel() {
        PushSemanticEvaluationFingerprintFactory factory =
                new PushSemanticEvaluationFingerprintFactory();
        ContentTaskInput baselineInput = input(List.of("RULE_A"));
        var baseline = factory.create(
                access(
                        "2".repeat(64),
                        "3".repeat(64),
                        baselineInput
                ),
                baselineInput
        );

        assertThat(baseline.projectId()).isEqualTo(PROJECT_ID);
        assertThat(baseline.contentHash()).isEqualTo(CONTENT_HASH);
        assertThat(baseline.taskType())
                .isEqualTo(SemanticTaskType.CLAIM_EXTRACT);
        assertThat(baseline.components())
                .containsOnlyKeys(FingerprintComponent.values());
        assertThat(baseline.components())
                .containsEntry(
                        FingerprintComponent.RUNTIME_CONTAINER_IMAGE_DIGEST,
                        "5a5d014aa774f78ebe1340c0d4afc2e35afc12a2c3b34c84e71f78ea20af4ba3"
                )
                .containsEntry(
                        FingerprintComponent.MODEL_WEIGHTS_DIGEST,
                        "e7b273f9636059a689e3ddcab3716e4f65abe0143ac978e46673ad0e52d09efb"
                )
                .containsEntry(
                        FingerprintComponent.MODEL_CAPABILITY_PROFILE_VERSION,
                        PushSemanticOllamaCapabilityProbe.PROFILE_VERSION
                                + "@"
                                + "3".repeat(64)
                )
                .containsEntry(
                        FingerprintComponent.TASK_INPUT_FINGERPRINT,
                        PushSemanticTaskInputFingerprint.digest(
                                baselineInput
                        )
                )
                .containsEntry(
                        FingerprintComponent.TOOLS_ENABLED,
                        "false"
                )
                .containsEntry(
                        FingerprintComponent.STREAM_ENABLED,
                        "false"
                );

        assertThat(factory.create(
                access(
                        "4".repeat(64),
                        "3".repeat(64),
                        baselineInput
                ),
                baselineInput
        ).digest()).isNotEqualTo(baseline.digest());
        assertThat(factory.create(
                access(
                        "2".repeat(64),
                        "5".repeat(64),
                        baselineInput
                ),
                baselineInput
        ).digest()).isNotEqualTo(baseline.digest());
        ContentTaskInput changedInput = input(List.of("RULE_B"));
        assertThat(factory.create(
                access(
                        "2".repeat(64),
                        "3".repeat(64),
                        changedInput
                ),
                changedInput
        ).digest()).isNotEqualTo(baseline.digest());
    }

    private static ContentTaskInput input(List<String> signals) {
        return new ContentTaskInput(
                SemanticTaskType.CLAIM_EXTRACT,
                List.of(new SemanticContentItem(
                        SUBJECT_ID.toString(),
                        CONTENT_HASH,
                        "ru-RU",
                        "PROMO",
                        "provider-limits-profile-v1",
                        "Заголовок",
                        "Описание",
                        signals
                ))
        );
    }

    private static PushSemanticBatchAccess access(
            String configFingerprint,
            String modelFingerprint,
            ContentTaskInput input
    ) {
        return new PushSemanticBatchAccess(
                PROJECT_ID,
                RUN_ID,
                PushSemanticBatchAccess.EvaluationSubjectType.ROW_REVISION,
                SUBJECT_ID,
                UUID.fromString(
                        "40000000-0000-0000-0000-000000000004"
                ),
                UUID.fromString(
                        "50000000-0000-0000-0000-000000000005"
                ),
                SemanticTaskType.CLAIM_EXTRACT,
                configFingerprint,
                PushSemanticTaskInputFingerprint.digest(input),
                new PushSemanticBatchVersions(
                        "push-content-v1",
                        "claim-extract-prompt-v1",
                        "6".repeat(64),
                        "claim-extract-rubric-v1",
                        "7".repeat(64),
                        "claim-extract-v1",
                        "8".repeat(64),
                        PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                        modelFingerprint,
                        "gpt-oss-20b-ru-v1",
                        "push-remediation-v1",
                        PushSemanticBatchSanitizer.VERSION,
                        "content-only-v1"
                ),
                Instant.parse("2026-07-30T00:00:00Z"),
                List.of(new PushSemanticBatchAccess.ExpectedReference(
                        SUBJECT_ID.toString(),
                        CONTENT_HASH,
                        null
                ))
        );
    }
}
