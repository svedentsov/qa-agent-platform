package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.shared.llm.LlmProvider;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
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

        var secured = factory.create(
                UUID.fromString("10000000-0000-4000-8000-000000000001"),
                input,
                instruction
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
                .isEqualTo(LlmProvider.OLLAMA);
        assertThat(secured.requestOptions().modelName())
                .isEqualTo(PushSemanticTaskRuntimePolicy.PINNED_MODEL);
        assertThat(secured.requestOptions().maxOutputTokens()).isEqualTo(1_280);
        assertThat(secured.requestOptions().ollamaRuntimeOptions()
                .temperature()).isEqualTo(0.35d);
        assertThat(secured.requestOptions().ollamaRuntimeOptions()
                .numContextTokens()).isEqualTo(24_576);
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
    void refusesToExecuteWithoutTheExactStoredPrompt() {
        assertThatThrownBy(() -> factory.create(
                UUID.fromString("10000000-0000-4000-8000-000000000002"),
                input(),
                null
        )).isInstanceOf(NullPointerException.class)
                .hasMessage("profileInstruction");
    }

    private static ConfigurableEvaluatorTaskInput input() {
        SemanticContentItem content = new SemanticContentItem(
                "row-1",
                "a".repeat(64),
                "ru-RU",
                "PROMO",
                "platform-v1",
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
