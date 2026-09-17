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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
                baselineInput, instruction(baselineInput)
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
                baselineInput, instruction(baselineInput)
        ).digest()).isNotEqualTo(baseline.digest());
        assertThat(factory.create(
                access(
                        "2".repeat(64),
                        "5".repeat(64),
                        baselineInput
                ),
                baselineInput, instruction(baselineInput)
        ).digest()).isNotEqualTo(baseline.digest());
        ContentTaskInput changedInput = input(List.of("RULE_B"));
        assertThat(factory.create(
                access(
                        "2".repeat(64),
                        "3".repeat(64),
                        changedInput
                ),
                changedInput, instruction(changedInput)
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
                simple, instruction(simple)
        );
        var conciseFingerprint = factory.create(
                access(
                        "2".repeat(64),
                        "3".repeat(64),
                        concise
                ),
                concise, instruction(concise)
        );

        assertThat(simpleFingerprint.components()).containsEntry(
                FingerprintComponent.OUTPUT_SCHEMA_DIGEST,
                SCHEMAS.responseSchema(simple).schemaDigest()
        );
        assertThat(simpleFingerprint.components()).containsEntry(
                FingerprintComponent.MAX_OUTPUT_TOKENS,
                "4096"
        );
        assertThat(simpleFingerprint.components()).containsEntry(
                FingerprintComponent.CONTEXT_WINDOW,
                "32768"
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

    @Test
    void fingerprintsActualCallOptionsAndRejectsOtherInstructionIdentity() {
        var factory = new PushSemanticEvaluationFingerprintFactory(CONTRACTS);
        var input = toneOfVoiceInput(SIMPLE_LANGUAGE_RULE);
        var baseline = instruction(input);
        var configured = new PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction(
            input.taskType(), baseline.versionBinding(), baseline.rawInstruction(), null,
            baseline.promptDigest(), new com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
                .ModelConfiguration(new java.math.BigDecimal("0.35"), 1280));
        var manifest = PushSemanticResolvedInferenceManifest.resolve(input.taskType(), configured.modelConfiguration());
        var access = access("2".repeat(64), "3".repeat(64), input, manifest);
        var baselineAccess = access(
            "2".repeat(64),
            "3".repeat(64),
            input,
            PushSemanticResolvedInferenceManifest.resolve(
                input.taskType(),
                baseline.modelConfiguration()
            )
        );
        var result = factory.create(access, input, configured);
        assertThat(result.components()).containsEntry(FingerprintComponent.TEMPERATURE, "0.35")
            .containsEntry(FingerprintComponent.TOP_K, "1")
            .containsEntry(FingerprintComponent.MAX_OUTPUT_TOKENS, "1280")
            .containsEntry(FingerprintComponent.INFERENCE_MANIFEST_VERSION, manifest.manifestVersion())
            .containsEntry(FingerprintComponent.INFERENCE_MANIFEST_DIGEST, manifest.manifestDigest())
            .containsEntry(FingerprintComponent.RUNTIME_POLICY_VERSION, manifest.runtimePolicyVersion())
            .containsEntry(FingerprintComponent.PROMPT_DIGEST, configured.promptDigest());
        assertThat(result.digest()).isNotEqualTo(
            factory.create(baselineAccess, input, baseline).digest()
        );
        assertThat(com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts.FINGERPRINT_VERSION)
            .isEqualTo("push-semantic-evaluation-fingerprint-v4");
        var wrong = new PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction(input.taskType(),
            "another-version", baseline.rawInstruction(), baseline.promptDigest());
        assertThatThrownBy(() -> factory.create(access, input, wrong))
            .hasMessageContaining("instruction binding is invalid");
        assertThatThrownBy(() -> factory.create(access, input, instruction(input(List.of()))))
            .hasMessageContaining("instruction task binding is invalid");
        assertThatThrownBy(() -> factory.create(access, input(List.of()), baseline))
            .hasMessageContaining("task binding is invalid");
    }

    private static ContentTaskInput input(List<String> signals) {
        return new ContentTaskInput(
                SemanticTaskType.CLAIM_EXTRACT,
                List.of(new SemanticContentItem(
                        SUBJECT_ID.toString(),
                        CONTENT_HASH,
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
        return access(
            configFingerprint,
            modelFingerprint,
            input,
            PushSemanticResolvedInferenceManifest.resolve(
                input.taskType(),
                instruction(input).modelConfiguration()
            )
        );
    }

    private static PushSemanticBatchAccess access(
            String configFingerprint,
            String modelFingerprint,
            SemanticTaskInput input,
            PushSemanticResolvedInferenceManifest.Manifest frozenInference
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
                        instruction(input).promptDigest(),
                        contract.rubric().rubricVersion(),
                        contract.rubric().rubricDigest(),
                        contract.outputSchema().outputContractVersion(),
                        contract.outputSchema().schemaDigest(),
                        PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                        modelFingerprint,
                        PushSemanticBatchSanitizer.VERSION,
                        "content-only-v1",
                        frozenInference
                ),
                Instant.parse("2026-07-30T00:00:00Z"),
                List.of(new PushSemanticBatchAccess.ExpectedReference(
                        SUBJECT_ID.toString(),
                        CONTENT_HASH,
                        null
                ))
        );
    }

    private static PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction instruction(SemanticTaskInput input) {
        return new PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction(
            input.taskType(), input instanceof ConfigurableEvaluatorTaskInput evaluator
                ? evaluator.evaluatorVersion() : "claim-extract-prompt-v1",
            "Evaluate this content.", PushSemanticPromptEnvelopeFactory.rawSha256("Evaluate this content."));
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
                )),
                null,
                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
        );
    }
}
