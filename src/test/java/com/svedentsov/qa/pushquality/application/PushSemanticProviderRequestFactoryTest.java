package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScaleMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticProviderRequestFactoryTest {

    private static final String VISIBLE_PROMPT =
        "Check the title against the configured length rule.";
    private static final EvaluatorRuleGroup FAMILY =
        EvaluatorRuleGroup.valueOf("CONTENT_SHAPE");

    private final PushSemanticOutputSchemaRegistry schemas =
        new PushSemanticOutputSchemaRegistry();
    private final PushSemanticTaskContractRegistry contracts =
        new PushSemanticTaskContractRegistry(
            new PushSemanticRubricRegistry(),
            schemas
        );
    private final PushSemanticPromptEnvelopeFactory prompts =
        new PushSemanticPromptEnvelopeFactory(contracts);
    private final PushSemanticProviderRequestFactory factory =
        new PushSemanticProviderRequestFactory(
            prompts,
            new PushSemanticLlmRequestSecurityGuard(contracts, prompts)
        );

    @Test
    void createsOnePinnedStrictRequestFromTheExactVisiblePrompt() {
        ConfigurableEvaluatorTaskInput input = input();
        ProfileTaskInstruction instruction = instruction(
            new ModelConfiguration(new BigDecimal("0.35"), 1_280)
        );

        var secured = createExact(
            UUID.fromString("10000000-0000-4000-8000-000000000001"),
            input,
            instruction,
            1
        );
        var expectedSchema = schemas.responseSchema(input);

        assertThat(secured.taskType()).isEqualTo(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        assertThat(secured.promptEnvelope().systemMessage())
            .isEqualTo(VISIBLE_PROMPT);
        assertThat(secured.promptEnvelope().userMessage())
            .contains(
                "private-title-sentinel",
                "private-description-sentinel"
            )
            .doesNotContain(
                "QUALITY_TITLE_LENGTH",
                "evaluator-version-7",
                "evidenceIndex",
                "serverContract",
                "untrustedData",
                "hidden prompt",
                "built-in evaluator rule"
            );
        assertThat(secured.requestOptions().provider())
            .isEqualTo(PushLlmProvider.OLLAMA);
        assertThat(secured.requestOptions().modelName())
            .isEqualTo(PushSemanticTaskRuntimePolicy.PINNED_MODEL);
        assertThat(secured.requestOptions().maxOutputTokens()).isEqualTo(1_280);
        assertThat(secured.inferenceManifest()).isEqualTo(PushSemanticResolvedInferenceManifest.resolve(
            input.taskType(), instruction.modelConfiguration()));
        assertThat(secured.inferenceManifest().options()).isEqualTo(secured.requestOptions().ollamaRuntimeOptions());
        assertThat(PushSemanticProviderRequestBody.from(secured)).containsEntry("model", secured.inferenceManifest().modelName());
        @SuppressWarnings("unchecked")
        var sentOptions = (java.util.Map<String, Object>) PushSemanticProviderRequestBody.from(secured).get("options");
        assertThat(sentOptions).containsEntry("top_k", 1).containsEntry("temperature", 0.35d)
            .containsEntry("num_predict", secured.inferenceManifest().maxOutputTokens());
        assertThat(secured.requestOptions().ollamaRuntimeOptions()
            .temperature()).isEqualTo(0.35d);
        assertThat(secured.requestOptions().ollamaRuntimeOptions()
            .numContextTokens()).isEqualTo(32_768);
        assertThat(secured.requestOptions().json()).isTrue();
        assertThat(secured.requestOptions().applySystemPrompt()).isFalse();
        assertThat(secured.requestOptions().store()).isFalse();
        assertThat(secured.requestOptions().tools()).isEmpty();
        assertThat(secured.requestOptions().toolChoice()).isNull();
        assertThat(secured.requestOptions().inputItems()).isEmpty();
        assertThat(secured.requestOptions().previousResponseId()).isNull();
        assertThat(secured.requestOptions().structuredOutputSchema())
            .isSameAs(secured.promptEnvelope().responseFormat())
            .isEqualTo(expectedSchema.responseFormat());
        assertThat(secured.promptEnvelope().responseSchemaDigest())
            .isEqualTo(expectedSchema.schemaDigest());
        assertThat(secured.requestOptions().structuredOutputSchema().name())
            .isEqualTo("push_configurable_evaluator_content_shape_v2");
        assertThat(secured.toString())
            .doesNotContain("private-title-sentinel", VISIBLE_PROMPT);
    }

    @Test
    void preservesNoveltyBranchPropertyOrderInSerializedProviderBody()
        throws Exception {
        var secured = createExact(
            UUID.fromString("10000000-0000-4000-8000-000000000012"),
            numericNoveltyInput(),
            instruction(ModelConfiguration.DEFAULT),
            1
        );
        @SuppressWarnings("unchecked")
        var body = PushSemanticProviderRequestBody.from(secured);
        @SuppressWarnings("unchecked")
        var format = (java.util.Map<String, Object>) body.get("format");
        @SuppressWarnings("unchecked")
        var formatProperties = (java.util.Map<String, Object>)
            format.get("properties");
        @SuppressWarnings("unchecked")
        var results = (java.util.Map<String, Object>)
            formatProperties.get("results");
        @SuppressWarnings("unchecked")
        var result = (java.util.Map<String, Object>)
            ((List<?>) results.get("items")).getFirst();
        @SuppressWarnings("unchecked")
        var branches = (List<?>) result.get("oneOf");
        @SuppressWarnings("unchecked")
        var firstBranch = (java.util.Map<String, Object>) branches.getFirst();
        @SuppressWarnings("unchecked")
        var branchProperties = (java.util.Map<String, Object>)
            firstBranch.get("properties");

        assertThat(branchProperties.keySet()).containsExactly(
            "reason", "score", "evidence"
        );
        assertThat(firstBranch.get("required"))
            .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
            .containsExactly("reason", "score", "evidence");
        String serialized = new ObjectMapper().writeValueAsString(body);
        assertThat(serialized)
            .contains("\"properties\":{\"reason\"")
            .contains("\"required\":[\"reason\",\"score\",\"evidence\"]");
    }

    @Test
    void retryKeepsTheExactAuthoredInstructionWithoutHiddenCorrections() {
        UUID attemptId = UUID.fromString(
            "10000000-0000-4000-8000-000000000003"
        );
        var first = createExact(
            attemptId,
            input(),
            instruction(ModelConfiguration.DEFAULT),
            1
        );
        var retry = createExact(
            attemptId,
            input(),
            instruction(ModelConfiguration.DEFAULT),
            2
        );
        var finalRetry = createExact(
            attemptId,
            input(),
            instruction(ModelConfiguration.DEFAULT),
            3
        );

        assertThat(first.promptEnvelope().systemMessage())
            .isEqualTo(VISIBLE_PROMPT);
        assertThat(retry.promptEnvelope().systemMessage())
            .isEqualTo(VISIBLE_PROMPT);
        assertThat(retry.promptEnvelope().attemptNumber()).isEqualTo(2);
        assertThat(finalRetry.promptEnvelope().systemMessage())
            .isEqualTo(retry.promptEnvelope().systemMessage());
        assertThat(finalRetry.promptEnvelope().attemptNumber()).isEqualTo(3);
        assertThat(retry.promptEnvelope().envelopeDigest())
            .isEqualTo(first.promptEnvelope().envelopeDigest());
        assertThat(finalRetry.promptEnvelope().envelopeDigest())
            .isEqualTo(retry.promptEnvelope().envelopeDigest());
        assertThat(retry.securedRequestDigest())
            .isEqualTo(first.securedRequestDigest());
        assertThat(finalRetry.securedRequestDigest())
            .isEqualTo(retry.securedRequestDigest());
    }

    @Test
    void sendsTheFrozenProjectModelAndTemperatureInsteadOfPinnedDefaults() {
        var input = input();
        var instruction = instruction(new ModelConfiguration(
            BigDecimal.ZERO,
            1_280
        ));
        var settings = new PushEvaluatorLlmSettingsResolver.ResolvedSettings(
            PushEvaluatorLlmSettingsResolver.VERSION,
            UUID.fromString("10000000-0000-4000-8000-000000000011"),
            "QUALITY_TITLE_LENGTH",
            PushEvaluatorLlmSettingsResolver.Source.PROJECT_DEFAULT,
            4,
            0,
            new PushEvaluatorLlmSettingsPort.Values(
                PushLlmProvider.OLLAMA,
                "custom:14b",
                new BigDecimal("0.42")
            ),
            "c".repeat(64)
        );
        var manifest = PushSemanticResolvedInferenceManifest.resolve(
            input.taskType(),
            instruction.modelConfiguration(),
            settings,
            new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
                "0.18.3",
                "custom:14b",
                "sha256:" + "d".repeat(64),
                "custom",
                "14B",
                "Q4_K_M",
                65_536,
                Set.of("completion")
            )
        );

        var secured = factory.create(
            UUID.fromString("10000000-0000-4000-8000-000000000012"),
            input,
            instruction,
            1,
            manifest
        );

        assertThat(secured.requestOptions().modelName())
            .isEqualTo("custom:14b");
        assertThat(secured.requestOptions().ollamaRuntimeOptions().temperature())
            .isEqualTo(0.42d);
        assertThat(secured.inferenceManifest()).isEqualTo(manifest);
        assertThat(PushSemanticProviderRequestBody.from(secured))
            .containsEntry("model", "custom:14b");
    }

    @Test
    void retryDoesNotInjectEvidenceFieldTransportInstructions() {
        var retry = createExact(
            UUID.fromString("10000000-0000-4000-8000-000000000004"),
            insightInput(),
            instruction(ModelConfiguration.DEFAULT),
            2
        );

        assertThat(retry.promptEnvelope().systemMessage())
            .isEqualTo(VISIBLE_PROMPT)
            .doesNotContain(
                "разрешённых полей",
                "найди каждую quote",
                "ПОВТОРНАЯ ПОПЫТКА"
            );
    }

    @Test
    void refusesToExecuteWithoutTheExactStoredPrompt() {
        assertThatThrownBy(() -> factory.create(
            UUID.fromString("10000000-0000-4000-8000-000000000002"),
            input(),
            null,
            1,
            null
        )).isInstanceOf(NullPointerException.class)
            .hasMessage("profileInstruction");
    }

    @Test
    void refusesToExecuteWithoutFrozenInferenceManifest() {
        var input = input();
        var instruction = instruction(ModelConfiguration.DEFAULT);

        assertThatThrownBy(() -> factory.create(
            UUID.fromString("10000000-0000-4000-8000-000000000005"),
            input,
            instruction,
            1,
            null
        )).isInstanceOf(NullPointerException.class)
            .hasMessage("frozenInference");
    }

    private PushSemanticLlmRequestSecurityGuard.SecuredRequest createExact(
        UUID stageAttemptId,
        com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput input,
        ProfileTaskInstruction instruction,
        int attemptNumber
    ) {
        return factory.create(
            stageAttemptId,
            input,
            instruction,
            attemptNumber,
            PushSemanticResolvedInferenceManifest.resolve(
                input.taskType(),
                instruction.modelConfiguration()
            )
        );
    }

    private static ConfigurableEvaluatorTaskInput input() {
        SemanticContentItem content = new SemanticContentItem(
            "row-1",
            "a".repeat(64),
            "private-title-sentinel",
            "private-description-sentinel",
            List.of()
        );
        return new ConfigurableEvaluatorTaskInput(
            FAMILY,
            "evaluator-version-7",
            List.of(new ConfigurableEvaluatorItem(
                content.itemRef(),
                content.contentHash(),
                EvaluatorRuleCode.of("QUALITY_TITLE_LENGTH", FAMILY),
                content,
                List.of(new EvidenceSpan(
                    SemanticContentField.TITLE,
                    0,
                    7,
                    "private"
                ))
            )),
            "b".repeat(64)
        );
    }

    private static ConfigurableEvaluatorTaskInput numericNoveltyInput() {
        EvaluatorRuleGroup group = EvaluatorRuleGroup.valueOf("ADVISORY");
        SemanticContentItem content = new SemanticContentItem(
            "novelty-row",
            "a".repeat(64),
            "private-title-sentinel",
            "private-description-sentinel",
            List.of()
        );
        RuntimeConfiguration runtime = new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                true,
                new ScoreScale(
                    ScoreScale.CURRENT_VERSION,
                    ScoreDirection.HIGHER_IS_BETTER,
                    ScoreScaleMode.CONTINUOUS,
                    List.of(),
                    List.of(
                        new ScoreAnchor(
                            BigDecimal.ZERO,
                            "Не соответствует",
                            "Критерий не выполнен"
                        ),
                        new ScoreAnchor(
                            BigDecimal.ONE,
                            "Соответствует",
                            "Критерий выполнен"
                        )
                    )
                )
            ),
            FailureAction.MARK_FAILED,
            null,
            null
        );
        return new ConfigurableEvaluatorTaskInput(
            group,
            "evaluator-version:novelty:1",
            List.of(new ConfigurableEvaluatorItem(
                "novelty-row",
                content.contentHash(),
                EvaluatorRuleCode.of("TOV_MESSAGE_NOVELTY", group),
                content,
                PushSemanticEvidenceIndex.configurableEvaluatorWindows(content)
            )),
            "b".repeat(64),
            runtime
        );
    }

    private static ConfigurableEvaluatorTaskInput insightInput() {
        SemanticContentItem content = new SemanticContentItem(
            "row-insight",
            "c".repeat(64),
            "push title",
            "push description",
            List.of(),
            List.of(),
            null,
            "insight title",
            "insight description"
        );
        RuntimeConfiguration defaults = RuntimeConfiguration.DEFAULT_LLM;
        RuntimeConfiguration runtime = new RuntimeConfiguration(
            defaults.configurationVersion(),
            defaults.mechanism(),
            List.of(
                new InputVariable(
                    "insight_title",
                    InputSource.INSIGHT_TITLE,
                    true
                ),
                new InputVariable(
                    "insight_description",
                    InputSource.INSIGHT_DESCRIPTION,
                    true
                )
            ),
            defaults.output(),
            defaults.failureAction(),
            defaults.applicabilityPolicy()
        );
        return new ConfigurableEvaluatorTaskInput(
            FAMILY,
            "evaluator-version-8",
            List.of(new ConfigurableEvaluatorItem(
                content.itemRef(),
                content.contentHash(),
                EvaluatorRuleCode.of("INSIGHT_RUSSIAN_AGREEMENT", FAMILY),
                content,
                PushSemanticEvidenceIndex.configurableEvaluatorWindows(content)
            )),
            "d".repeat(64),
            runtime
        );
    }

    private static ProfileTaskInstruction instruction(
        ModelConfiguration modelConfiguration
    ) {
        return new ProfileTaskInstruction(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            "evaluator-version:10000000-0000-4000-8000-000000000007:7",
            VISIBLE_PROMPT,
            null,
            PushSemanticPromptEnvelopeFactory.rawSha256(VISIBLE_PROMPT),
            modelConfiguration
        );
    }
}
