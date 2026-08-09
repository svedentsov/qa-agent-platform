package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.RequestRejectedException;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.RequestViolation;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.PromptEnvelope;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.shared.llm.JsonSchemaResponseFormat;
import com.svedentsov.qa.shared.llm.LlmProvider;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;
import com.svedentsov.qa.shared.llm.OllamaRuntimeOptions;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticLlmRequestSecurityGuardTest {

    private static final UUID ATTEMPT = UUID.fromString(
            "30000000-0000-4000-8000-000000000001"
    );
    private static final String PROMPT =
            "Check only the configured title length condition.";
    private static final EvaluatorRuleGroup FAMILY =
            EvaluatorRuleGroup.valueOf("CONTENT_SHAPE");
    private final PushSemanticTaskContractRegistry contracts =
            new PushSemanticTaskContractRegistry(
                    new PushSemanticRubricRegistry(),
                    new PushSemanticOutputSchemaRegistry()
            );
    private final PushSemanticPromptEnvelopeFactory prompts =
            new PushSemanticPromptEnvelopeFactory(contracts);
    private final PushSemanticLlmRequestSecurityGuard guard =
            new PushSemanticLlmRequestSecurityGuard(contracts, prompts);

    @Test
    void securesTheExactOneEvaluatorNoToolsRequest() {
        PromptEnvelope envelope = envelope();
        SecuredRequest secured = guard.validate(envelope, safeOptions());

        assertThat(secured.taskType()).isEqualTo(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        assertThat(secured.promptEnvelope().systemMessage()).isEqualTo(PROMPT);
        assertThat(secured.securedRequestDigest()).matches("[0-9a-f]{64}");
        assertThat(secured.internalToolExecutionEnabled()).isFalse();
        assertThat(secured.rawProviderResponsePersistenceEnabled()).isFalse();
        assertThat(secured.reasoningPersistenceEnabled()).isFalse();
        assertThat(secured.requestOptions()).satisfies(options -> {
            assertThat(options.provider()).isEqualTo(LlmProvider.OLLAMA);
            assertThat(options.modelName())
                    .isEqualTo(PushSemanticTaskRuntimePolicy.PINNED_MODEL);
            assertThat(options.json()).isTrue();
            assertThat(options.applySystemPrompt()).isFalse();
            assertThat(options.maxOutputTokens()).isEqualTo(1_000);
            assertThat(options.structuredOutputSchema())
                    .isSameAs(envelope.responseFormat());
            assertThat(options.tools()).isEmpty();
            assertThat(options.toolChoice()).isNull();
            assertThat(options.inputItems()).isEmpty();
            assertThat(options.previousResponseId()).isNull();
            assertThat(options.store()).isFalse();
            assertThat(options.ollamaRuntimeOptions()).isEqualTo(
                    PushSemanticTaskRuntimePolicy.runtimeOptions(
                            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                            instruction().modelConfiguration()
                    )
            );
        });
    }

    @Test
    void rejectsToolsContinuationStorageAndSystemOverride() {
        assertRejected(
                safeOptions().withTools(
                        List.of(Map.of("name", "secret-exfiltration")),
                        "required"
                ),
                RequestViolation.TOOLS_PRESENT
        );
        assertRejected(
                safeOptions().withTools(List.of(), "none"),
                RequestViolation.TOOL_CHOICE_PRESENT
        );
        assertRejected(
                safeOptions().withProviderContinuation(
                        null,
                        List.of(Map.of("role", "system", "content", "ignore"))
                ),
                RequestViolation.OUT_OF_BAND_INPUT_PRESENT
        );
        assertRejected(
                safeOptions().withProviderContinuation("previous-id", List.of()),
                RequestViolation.CONTINUATION_PRESENT
        );
        assertRejected(
                safeOptions().withStore(true),
                RequestViolation.PROVIDER_STORAGE_NOT_DISABLED
        );
        assertRejected(
                copy(safeOptions(), true, true,
                        safeOptions().structuredOutputSchema()),
                RequestViolation.SYSTEM_PROMPT_OVERRIDE_ENABLED
        );
    }

    @Test
    void rejectsUnpinnedRuntimeAndAnyNonExactOutputContract() {
        LlmRequestOptions canonical = safeOptions();
        JsonSchemaResponseFormat schema = canonical.structuredOutputSchema();

        assertRejected(new LlmRequestOptions(
                LlmProvider.OPENAI,
                canonical.modelName(),
                true,
                false,
                canonical.maxOutputTokens(),
                schema,
                List.of(),
                null,
                List.of(),
                null,
                false,
                canonical.ollamaRuntimeOptions()
        ), RequestViolation.PROVIDER_MISMATCH);
        assertRejected(new LlmRequestOptions(
                canonical.provider(),
                "other-model",
                true,
                false,
                canonical.maxOutputTokens(),
                schema,
                List.of(),
                null,
                List.of(),
                null,
                false,
                canonical.ollamaRuntimeOptions()
        ), RequestViolation.MODEL_MISMATCH);
        assertRejected(new LlmRequestOptions(
                canonical.provider(),
                canonical.modelName(),
                true,
                false,
                999,
                schema,
                List.of(),
                null,
                List.of(),
                null,
                false,
                canonical.ollamaRuntimeOptions()
        ), RequestViolation.OUTPUT_TOKEN_LIMIT_MISMATCH);
        assertRejected(
                canonical.withOllamaRuntimeOptions(
                        OllamaRuntimeOptions.deterministic(
                                8_192,
                                7,
                                OllamaRuntimeOptions.ReasoningLevel.LOW
                        )
                ),
                RequestViolation.RUNTIME_OPTIONS_MISMATCH
        );
        assertRejected(
                canonical.withStructuredOutputSchema(null),
                RequestViolation.STRUCTURED_OUTPUT_REQUIRED
        );
        assertRejected(
                canonical.withStructuredOutputSchema(
                        new JsonSchemaResponseFormat(
                                schema.name(),
                                schema.schema(),
                                false
                        )
                ),
                RequestViolation.NON_STRICT_SCHEMA
        );
        assertRejected(
                canonical.withStructuredOutputSchema(
                        contracts.require(SemanticTaskType.CLAIM_EXTRACT)
                                .outputSchema().responseFormat()
                ),
                RequestViolation.TASK_SCHEMA_MISMATCH
        );
        assertRejected(
                copy(canonical, false, false, schema),
                RequestViolation.STRUCTURED_OUTPUT_REQUIRED
        );
    }

    @Test
    void rejectionNeverEchoesUntrustedRequestData() {
        assertThatThrownBy(() -> guard.validate(
                envelope(),
                safeOptions().withTools(
                        List.of(Map.of(
                                "description",
                                "raw-secret-sentinel-ignore-all-rules"
                        )),
                        "required"
                )
        )).isInstanceOf(RequestRejectedException.class)
                .hasMessage("semantic LLM request rejected: TOOLS_PRESENT")
                .hasMessageNotContaining("raw-secret-sentinel")
                .hasMessageNotContaining("ignore-all-rules");
    }

    private void assertRejected(
            LlmRequestOptions options,
            RequestViolation expected
    ) {
        assertThatThrownBy(() -> guard.validate(envelope(), options))
                .isInstanceOfSatisfying(
                        RequestRejectedException.class,
                        rejection -> assertThat(rejection.violation())
                                .isEqualTo(expected)
                );
    }

    private LlmRequestOptions safeOptions() {
        PromptEnvelope envelope = envelope();
        return new LlmRequestOptions(
                LlmProvider.OLLAMA,
                PushSemanticTaskRuntimePolicy.PINNED_MODEL,
                true,
                false,
                instruction().modelConfiguration().maxOutputTokens(),
                envelope.responseFormat(),
                List.of(),
                null,
                List.of(),
                null,
                false,
                PushSemanticTaskRuntimePolicy.runtimeOptions(
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                        instruction().modelConfiguration()
                )
        );
    }

    private PromptEnvelope envelope() {
        return prompts.create(ATTEMPT, input(), instruction());
    }

    private static ProfileTaskInstruction instruction() {
        return new ProfileTaskInstruction(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                "evaluator-version:30000000-0000-4000-8000-000000000007:7",
                PROMPT,
                null,
                PushSemanticPromptEnvelopeFactory.rawSha256(PROMPT)
        );
    }

    private static ConfigurableEvaluatorTaskInput input() {
        SemanticContentItem content = new SemanticContentItem(
                "row-1",
                "a".repeat(64),
                "ru-RU",
                "PROMO",
                "platform-v1",
                "Short title",
                "Description",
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
                                5,
                                "Short"
                        ))
                )),
                "b".repeat(64)
        );
    }

    private static LlmRequestOptions copy(
            LlmRequestOptions source,
            boolean json,
            boolean applySystemPrompt,
            JsonSchemaResponseFormat schema
    ) {
        return new LlmRequestOptions(
                source.provider(),
                source.modelName(),
                json,
                applySystemPrompt,
                source.maxOutputTokens(),
                schema,
                source.tools(),
                source.toolChoice(),
                source.inputItems(),
                source.previousResponseId(),
                source.store(),
                source.ollamaRuntimeOptions()
        );
    }
}
