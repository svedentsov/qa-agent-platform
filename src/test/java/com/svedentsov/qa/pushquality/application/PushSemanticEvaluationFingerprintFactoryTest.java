package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FingerprintComponent;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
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
    private static final EvaluatorRuleGroup STYLE_GROUP =
            EvaluatorRuleGroup.valueOf("STYLE");
    private static final EvaluatorRuleCode SIMPLE_LANGUAGE_RULE =
            EvaluatorRuleCode.of("TOV_SIMPLE_LANGUAGE", STYLE_GROUP);
    private static final EvaluatorRuleCode CONCISE_STYLE_RULE =
            EvaluatorRuleCode.of("TOV_CONCISE_STYLE", STYLE_GROUP);
    private static final PushSemanticOutputSchemaRegistry SCHEMAS =
            new PushSemanticOutputSchemaRegistry();
    private static final PushSemanticTaskContractRegistry CONTRACTS =
            new PushSemanticTaskContractRegistry(
                    new PushSemanticRubricRegistry(),
                    SCHEMAS
            );

    @Test
    void buildsExactProductionManifestAndBindsTaskInputAndModel() {
        PushSemanticEvaluationFingerprintFactory factory =
                new PushSemanticEvaluationFingerprintFactory(CONTRACTS);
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
                )
                .containsEntry(
                        FingerprintComponent.OUTPUT_VALIDATOR_VERSION,
                        PushSemanticOutputValidator.fingerprintVersion(
                                baselineInput.taskType()
                        )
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

    @Test
    void fingerprintsExactEvaluatorBindingWithSharedCompactSchema() {
        PushSemanticEvaluationFingerprintFactory factory =
                new PushSemanticEvaluationFingerprintFactory(CONTRACTS);
        ConfigurableEvaluatorTaskInput simple = toneOfVoiceInput(
                SIMPLE_LANGUAGE_RULE
        );
        ConfigurableEvaluatorTaskInput concise = toneOfVoiceInput(
                CONCISE_STYLE_RULE
        );

        var simpleFingerprint = factory.create(
                access(
                        "2".repeat(64),
                        "3".repeat(64),
                        simple
                ),
                simple
        );
        var conciseFingerprint = factory.create(
                access(
                        "2".repeat(64),
                        "3".repeat(64),
                        concise
                ),
                concise
        );

        assertThat(simpleFingerprint.components()).containsEntry(
                FingerprintComponent.OUTPUT_SCHEMA_DIGEST,
                SCHEMAS.responseSchema(simple).schemaDigest()
        );
        assertThat(simpleFingerprint.components()).containsEntry(
                FingerprintComponent.MAX_OUTPUT_TOKENS,
                "6144"
        );
        assertThat(simpleFingerprint.components()).containsEntry(
                FingerprintComponent.CONTEXT_WINDOW,
                "24576"
        );
        assertThat(conciseFingerprint.components()).containsEntry(
                FingerprintComponent.OUTPUT_SCHEMA_DIGEST,
                SCHEMAS.responseSchema(concise).schemaDigest()
        );
        assertThat(SCHEMAS.responseSchema(simple).schemaDigest())
                .isEqualTo(
                        SCHEMAS.responseSchema(concise).schemaDigest()
                );
        assertThat(simpleFingerprint.components().get(
                FingerprintComponent.TASK_INPUT_FINGERPRINT
        )).isNotEqualTo(conciseFingerprint.components().get(
                FingerprintComponent.TASK_INPUT_FINGERPRINT
        ));
        assertThat(simpleFingerprint.digest())
                .isNotEqualTo(conciseFingerprint.digest());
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
            SemanticTaskInput input
    ) {
        var contract = CONTRACTS.require(input.taskType());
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
                input.taskType(),
                configFingerprint,
                PushSemanticTaskInputFingerprint.digest(input),
                new PushSemanticBatchVersions(
                        "profile:" + PROJECT_ID + ":v1",
                        input.taskType()
                                == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                                ? "evaluator-set:" + "6".repeat(64)
                                : "claim-extract-prompt-v1",
                        "6".repeat(64),
                        contract.rubric().rubricVersion(),
                        contract.rubric().rubricDigest(),
                        contract.outputSchema().outputContractVersion(),
                        contract.outputSchema().schemaDigest(),
                        PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                        modelFingerprint,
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

    private static ConfigurableEvaluatorTaskInput toneOfVoiceInput(
            EvaluatorRuleCode ruleCode
    ) {
        SemanticContentItem content = input(List.of()).items().getFirst();
        EvidenceSpan evidence = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                content.title().codePointCount(0, content.title().length()),
                content.title()
        );
        return new ConfigurableEvaluatorTaskInput(
                STYLE_GROUP,
                "tone-of-voice-style-v1",
                List.of(new ConfigurableEvaluatorItem(
                        "tov-" + ruleCode.name().toLowerCase(
                                java.util.Locale.ROOT
                        ),
                        content.contentHash(),
                        ruleCode,
                        content,
                        List.of(evidence)
                ))
        );
    }
}
