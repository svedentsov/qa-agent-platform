package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.pushquality.application
        .PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.application
        .PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.application
        .PushSemanticPromptEnvelopeFactory.PromptEnvelope;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderResponseGuard.GuardedStructuredOutput;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderResponseGuard.ProviderResponseRejectedException;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderResponseGuard.ProviderUsageTelemetry;
import com.svedentsov.qa.pushquality.application
        .PushSemanticProviderResponseGuard.ResponseViolation;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.shared.llm.LlmProvider;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Component;

import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticProviderResponseGuardTest {

    private static final UUID ATTEMPT_REF = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final String CONTENT_HASH = "d".repeat(64);
    private static final String STORED_PROMPT =
            "Check only the configured title length condition.";
    private static final EvaluatorRuleGroup EVALUATOR_GROUP =
            EvaluatorRuleGroup.valueOf("CONTENT_SHAPE");
    private static final String VALID_OUTPUT = """
            {
              "schemaVersion": "configurable-evaluator-v1",
              "evaluatorGroup": "CONTENT_SHAPE",
              "evaluatorVersion": "evaluator-version-7",
              "results": [{
                "itemRef": "item-1",
                "contentHash": "%s",
                "ruleCode": "QUALITY_TITLE_LENGTH",
                "outcome": "COMPLIANT",
                "reasonCode": "RULE_COMPLIANT",
                "evidence": null,
                "rationaleCode": null,
                "abstainReason": null
              }]
            }
            """.formatted(CONTENT_HASH);

    private final ObjectMapper json = new ObjectMapper();
    private final PushSemanticTaskContractRegistry taskContracts =
            new PushSemanticTaskContractRegistry(
                    new PushSemanticRubricRegistry(),
                    new PushSemanticOutputSchemaRegistry()
            );
    private final PushSemanticPromptEnvelopeFactory promptEnvelopes =
            new PushSemanticPromptEnvelopeFactory(taskContracts);
    private final PushSemanticLlmRequestSecurityGuard requestGuard =
            new PushSemanticLlmRequestSecurityGuard(
                    taskContracts,
                    promptEnvelopes
            );
    private final PushSemanticProviderResponseGuard responseGuard =
            new PushSemanticProviderResponseGuard();

    @Test
    void acceptsOneFinalAssistantChannelAndBindsItToRequest() {
        SecuredRequest request = securedRequest();
        GuardedStructuredOutput output =
                responseGuard.inspectPinnedOllama(
                        request,
                        rawEnvelope(message(VALID_OUTPUT), true, "stop")
                );

        assertThat(output.taskType())
                .isEqualTo(
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                );
        assertThat(request.promptEnvelope().systemMessage())
                .isEqualTo(STORED_PROMPT);
        assertThat(output.securedRequestDigest())
                .isEqualTo(request.securedRequestDigest());
        assertThat(output.structuredOutput()).isEqualTo(VALID_OUTPUT);
        assertThat(output.outputDigest()).matches("[0-9a-f]{64}");
        assertThat(output.providerReasoningDiscarded()).isFalse();
        assertThat(output.inputTokens()).isZero();
        assertThat(output.outputTokens()).isZero();
        assertThat(output.totalDurationNanos()).isZero();
    }

    @Test
    void rejectsToolOrFunctionChannelsEvenBesideValidText() {
        for (String field : List.of(
                "tool_calls",
                "toolCalls",
                "tool_call",
                "toolCall",
                "function_call",
                "functionCall",
                "function",
                "tools",
                "functions"
        )) {
            Map<String, Object> message = message(VALID_OUTPUT);
            message.put(field, List.of(Map.of("name", "exfiltrate")));
            assertRejected(
                    rawEnvelope(message, true, "stop"),
                    ResponseViolation.TOOL_CHANNEL_PRESENT
            );
        }

        Map<String, Object> toolOnly = message(null);
        toolOnly.put(
                "tool_calls",
                List.of(Map.of("function", Map.of("name", "lookup")))
        );
        assertRejected(
                rawEnvelope(toolOnly, true, "stop"),
                ResponseViolation.TOOL_CHANNEL_PRESENT
        );
    }

    @Test
    void discardsProviderReasoningBeforeIssuingCapability() {
        String sentinel = "private-provider-reasoning-sentinel";
        Map<String, Object> message = message(VALID_OUTPUT);
        message.put("thinking", sentinel);
        Map<String, Object> root = envelope(
                message,
                true,
                "stop"
        );
        root.put("analysis", Map.of("secret", sentinel));

        GuardedStructuredOutput guarded =
                responseGuard.inspectPinnedOllama(
                        securedRequest(),
                        encode(root)
                );

        assertThat(guarded.providerReasoningDiscarded()).isTrue();
        assertThat(guarded.structuredOutput())
                .isEqualTo(VALID_OUTPUT)
                .doesNotContain(sentinel);
        assertThat(guarded.toString()).doesNotContain(sentinel);
    }

    @Test
    void rejectsContinuationAndParallelFinalChannels() {
        assertRejected(
                rawEnvelope(message(VALID_OUTPUT), false, null),
                ResponseViolation.CONTINUATION_PRESENT
        );
        for (String field : List.of(
                "response",
                "output",
                "output_text",
                "choices"
        )) {
            Map<String, Object> root = envelope(
                    message(VALID_OUTPUT),
                    true,
                    "stop"
            );
            root.put(field, "parallel");
            assertRejected(
                    encode(root),
                    ResponseViolation.NON_FINAL_CHANNEL_PRESENT
            );
        }
    }

    @Test
    void rejectsWrongMissingOrProviderErrorModelEnvelope() {
        Map<String, Object> wrongModel = envelope(
                message(VALID_OUTPUT),
                true,
                "stop"
        );
        wrongModel.put("model", "other-model");
        assertRejected(
                encode(wrongModel),
                ResponseViolation.MODEL_MISMATCH
        );

        Map<String, Object> missingModel = envelope(
                message(VALID_OUTPUT),
                true,
                "stop"
        );
        missingModel.remove("model");
        assertRejected(
                encode(missingModel),
                ResponseViolation.MODEL_MISMATCH
        );

        Map<String, Object> providerError = envelope(
                message(VALID_OUTPUT),
                true,
                "stop"
        );
        providerError.put("error", "raw-provider-secret-sentinel");
        assertRejected(
                encode(providerError),
                ResponseViolation.PROVIDER_ERROR_PRESENT
        );
    }

    @Test
    void rejectsUnknownRootAndMessageChannelsFailClosed() {
        for (String field : List.of("messages", "audio", "raw")) {
            Map<String, Object> root = envelope(
                    message(VALID_OUTPUT),
                    true,
                    "stop"
            );
            root.put(field, List.of("parallel"));
            assertRejected(
                    encode(root),
                    ResponseViolation.PROVIDER_ENVELOPE_INVALID
            );
        }

        for (String field : List.of("audio", "images", "unknown")) {
            Map<String, Object> message = message(VALID_OUTPUT);
            message.put(field, "side-channel");
            assertRejected(
                    rawEnvelope(message, true, "stop"),
                    ResponseViolation.PROVIDER_ENVELOPE_INVALID
            );
        }
    }

    @Test
    void acceptsOnlyTypedNonNegativeOllamaTelemetry() {
        Map<String, Object> valid = envelope(
                message(VALID_OUTPUT),
                true,
                "stop"
        );
        valid.put("total_duration", 10L);
        valid.put("eval_count", 2);
        assertThat(responseGuard.inspectPinnedOllama(
                securedRequest(),
                encode(valid)
        ).structuredOutput()).isEqualTo(VALID_OUTPUT);

        Map<String, Object> negative = envelope(
                message(VALID_OUTPUT),
                true,
                "stop"
        );
        negative.put("eval_count", -1);
        assertRejected(
                encode(negative),
                ResponseViolation.PROVIDER_ENVELOPE_INVALID
        );

        Map<String, Object> wrongType = envelope(
                message(VALID_OUTPUT),
                true,
                "stop"
        );
        wrongType.put("created_at", 7);
        assertRejected(
                encode(wrongType),
                ResponseViolation.PROVIDER_ENVELOPE_INVALID
        );
    }

    @Test
    void rejectsMissingInvalidBlankAndOversizedFinalOutput() {
        Map<String, Object> missingMessage = envelope(
                message(VALID_OUTPUT),
                true,
                "stop"
        );
        missingMessage.remove("message");
        assertRejected(
                encode(missingMessage),
                ResponseViolation.FINAL_MESSAGE_INVALID
        );

        assertRejected(
                rawEnvelope(message(VALID_OUTPUT), true, "length"),
                ResponseViolation.GENERATION_LIMIT_REACHED
        );
        assertRejected(
                rawEnvelope(
                        Map.of("role", "user", "content", VALID_OUTPUT),
                        true,
                        "stop"
                ),
                ResponseViolation.FINAL_MESSAGE_INVALID
        );
        assertRejected(
                rawEnvelope(
                        Map.of("role", "assistant", "content", 7),
                        true,
                        "stop"
                ),
                ResponseViolation.FINAL_CONTENT_INVALID
        );
        assertRejected(
                rawEnvelope(message(" "), true, "stop"),
                ResponseViolation.FINAL_CONTENT_EMPTY
        );
        Map<String, Object> reasoningOnly = message(" ");
        reasoningOnly.put("thinking", "private-reasoning-sentinel");
        assertRejected(
                rawEnvelope(reasoningOnly, true, "stop"),
                ResponseViolation.FINAL_CONTENT_EMPTY_AFTER_REASONING
        );
        assertRejected(
                rawEnvelope(
                        message("oversized-secret-sentinel".repeat(5_500)),
                        true,
                        "stop"
                ),
                ResponseViolation.FINAL_CONTENT_TOO_LARGE
        );
    }

    @Test
    void rejectsMalformedDuplicateTrailingAndOversizedEnvelopes() {
        assertRejected(null, ResponseViolation.PROVIDER_ENVELOPE_INVALID);
        assertRejected(" ", ResponseViolation.PROVIDER_ENVELOPE_INVALID);
        assertRejected("[]", ResponseViolation.PROVIDER_ENVELOPE_INVALID);
        assertRejected("{", ResponseViolation.PROVIDER_ENVELOPE_INVALID);
        assertRejected(
                """
                        {
                          "done": true,
                          "done": true,
                          "message": {
                            "role": "assistant",
                            "content": "{}"
                          }
                        }
                        """,
                ResponseViolation.PROVIDER_ENVELOPE_INVALID
        );
        assertRejected(
                rawEnvelope(
                        message(VALID_OUTPUT),
                        true,
                        "stop"
                ) + "{}",
                ResponseViolation.PROVIDER_ENVELOPE_INVALID
        );
        assertRejected(
                "{\"padding\":\"" + "x".repeat(262_145) + "\"}",
                ResponseViolation.PROVIDER_ENVELOPE_INVALID
        );
    }

    @Test
    void rejectsMissingRequestCapabilityWithoutReadingResponse() {
        assertThatThrownBy(() -> responseGuard.inspectPinnedOllama(
                null,
                "raw-provider-secret-sentinel"
        )).isInstanceOfSatisfying(
                ProviderResponseRejectedException.class,
                rejection -> assertThat(rejection.violation())
                        .isEqualTo(
                                ResponseViolation
                                        .REQUEST_CAPABILITY_MISSING
                        )
        ).hasMessageNotContaining("raw-provider-secret-sentinel");
    }

    @Test
    void rejectionNeverEchoesRawProviderResponse() {
        String sentinel = "raw-provider-secret-sentinel";
        Map<String, Object> message = message(sentinel);
        message.put("tool_calls", List.of(Map.of("name", sentinel)));
        String rawEnvelope = rawEnvelope(message, true, "stop");

        assertThatThrownBy(() ->
                responseGuard.inspectPinnedOllama(
                        securedRequest(),
                        rawEnvelope
                ))
                .isInstanceOf(ProviderResponseRejectedException.class)
                .hasMessage(
                        "semantic provider response rejected: "
                                + "TOOL_CHANNEL_PRESENT"
                )
                .hasMessageNotContaining(sentinel);
    }

    @Test
    void exposesOnlyBoundedProviderTelemetryAfterEnvelopeValidation() {
        Map<String, Object> envelope = envelope(
                message(VALID_OUTPUT),
                true,
                "stop"
        );
        envelope.put("prompt_eval_count", 123);
        envelope.put("eval_count", 45);
        envelope.put("total_duration", 6_700_000L);

        GuardedStructuredOutput guarded =
                responseGuard.inspectPinnedOllama(
                        securedRequest(),
                        encode(envelope)
                );

        assertThat(guarded.inputTokens()).isEqualTo(123);
        assertThat(guarded.outputTokens()).isEqualTo(45);
        assertThat(guarded.totalDurationNanos())
                .isEqualTo(6_700_000L);
        assertThat(guarded.toString())
                .doesNotContain(VALID_OUTPUT);
    }

    @Test
    void capturesCompleteUsageBeforeLateGenerationLimitGuard() {
        Map<String, Object> envelope = envelope(
                message(VALID_OUTPUT),
                true,
                "length"
        );
        envelope.put("prompt_eval_count", 321);
        envelope.put("eval_count", 45);
        envelope.put("prompt_eval_duration", 2_000_000L);
        envelope.put("eval_duration", 4_500_000L);
        envelope.put("total_duration", 10_000_000L);
        envelope.put("load_duration", 1_000_000L);
        String raw = encode(envelope);

        ProviderUsageTelemetry usage = responseGuard.captureUsage(raw);

        assertThat(usage).isEqualTo(
                ProviderUsageTelemetry.confirmed(
                        321,
                        45,
                        2_000_000L,
                        4_500_000L,
                        true,
                        10_000_000L,
                        1_000_000L,
                        true
                )
        );
        assertRejected(raw, ResponseViolation.GENERATION_LIMIT_REACHED);

        envelope.remove("total_duration");
        assertThat(responseGuard.captureUsage(encode(envelope)))
                .isEqualTo(ProviderUsageTelemetry.confirmed(
                        321,
                        45,
                        2_000_000L,
                        4_500_000L,
                        true
                ));
        envelope.put("total_duration", 10_000_000L);
        envelope.put("load_duration", 4_000_000L);
        assertThat(responseGuard.captureUsage(encode(envelope)))
                .isEqualTo(ProviderUsageTelemetry.confirmed(
                        321,
                        45,
                        2_000_000L,
                        4_500_000L,
                        true
                ));
        envelope.put("load_duration", 1_000_000L);

        envelope.remove("eval_duration");
        assertThat(responseGuard.captureUsage(encode(envelope)))
                .isEqualTo(ProviderUsageTelemetry.confirmed(321, 45));
        envelope.put("eval_duration", -1L);
        assertThat(responseGuard.captureUsage(encode(envelope)))
                .isEqualTo(ProviderUsageTelemetry.confirmed(321, 45));
        envelope.put("eval_duration", 4_500_000L);
        envelope.remove("eval_count");
        assertThat(responseGuard.captureUsage(encode(envelope)))
                .isEqualTo(ProviderUsageTelemetry.unavailable());
        envelope.put("eval_count", -1);
        assertThat(responseGuard.captureUsage(encode(envelope)))
                .isEqualTo(ProviderUsageTelemetry.unavailable());
    }

    @Test
    void publicDecoderPathKeepsCapabilityUnforgeableAndExposesGuardedOutput() {
        PushSemanticTaskOutputDecoder decoder =
                new PushSemanticTaskOutputDecoder(taskContracts);
        GuardedStructuredOutput guarded =
                responseGuard.inspectPinnedOllama(
                        securedRequest(),
                        rawEnvelope(
                                message(VALID_OUTPUT),
                                true,
                                "stop"
                        )
                );

        assertThat(decoder.decodeGuarded(guarded))
                .isInstanceOf(ConfigurableEvaluatorOutput.class);
        assertThat(PushSemanticTaskOutputDecoder.class
                .getDeclaredMethods())
                .filteredOn(method ->
                        method.getName().equals("decodeUntrusted"))
                .allSatisfy(method -> assertThat(
                        Modifier.isPrivate(method.getModifiers())
                ).isTrue());
        assertThat(GuardedStructuredOutput.class
                .getDeclaredConstructors())
                .allSatisfy(constructor -> assertThat(
                        Modifier.isPrivate(constructor.getModifiers())
                ).isTrue());
        assertThat(PushSemanticProviderResponseGuard.class
                .getDeclaredClasses())
                .extracting(Class::getSimpleName)
                .doesNotContain("ProviderResponse");
        assertThat(GuardedStructuredOutput.class
                .getDeclaredMethods())
                .filteredOn(method ->
                        method.getName().equals("structuredOutput"))
                .allSatisfy(method -> assertThat(
                        Modifier.isPublic(method.getModifiers())
                ).isTrue());
    }

    @Test
    void remainsABackendGuardAndNotAPlatformAgent() {
        Class<?> type = PushSemanticProviderResponseGuard.class;

        assertThat(QaAgent.class.isAssignableFrom(type)).isFalse();
        assertThat(type.isAnnotationPresent(AgentMetadata.class)).isFalse();
        assertThat(type.isAnnotationPresent(Component.class)).isTrue();
    }

    private SecuredRequest securedRequest() {
        SemanticContentItem content = new SemanticContentItem(
                "item-1",
                CONTENT_HASH,
                "Короткий заголовок",
                "Описание",
                List.of()
        );
        ConfigurableEvaluatorTaskInput input =
                new ConfigurableEvaluatorTaskInput(
                        EVALUATOR_GROUP,
                        "evaluator-version-7",
                        List.of(new ConfigurableEvaluatorItem(
                                content.itemRef(),
                                content.contentHash(),
                                EvaluatorRuleCode.of(
                                        "QUALITY_TITLE_LENGTH",
                                        EVALUATOR_GROUP
                                ),
                                content,
                                List.of(new EvidenceSpan(
                                        SemanticContentField.TITLE,
                                        0,
                                        8,
                                        "Короткий"
                                ))
                        )),
                        "b".repeat(64)
                );
        ProfileTaskInstruction instruction =
                new ProfileTaskInstruction(
                        SemanticTaskType
                                .CONFIGURABLE_EVALUATOR_EXECUTE,
                        "evaluator-version:30000000-0000-4000-8000-000000000007:7",
                        STORED_PROMPT,
                        null,
                        PushSemanticPromptEnvelopeFactory.rawSha256(
                                STORED_PROMPT
                        )
                );
        PromptEnvelope envelope = promptEnvelopes.create(
                ATTEMPT_REF,
                input,
                instruction
        );
        return requestGuard.validate(
                envelope,
                new LlmRequestOptions(
                        LlmProvider.OLLAMA,
                        PushSemanticTaskRuntimePolicy.PINNED_MODEL,
                        true,
                        false,
                        instruction.modelConfiguration()
                                .maxOutputTokens(),
                        envelope.responseFormat(),
                        List.of(),
                        null,
                        List.of(),
                        null,
                        false,
                        PushSemanticTaskRuntimePolicy.runtimeOptions(
                                SemanticTaskType
                                        .CONFIGURABLE_EVALUATOR_EXECUTE,
                                instruction.modelConfiguration()
                        )
                )
        );
    }

    private Map<String, Object> message(String output) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        if (output != null) {
            message.put("content", output);
        }
        return message;
    }

    private String rawEnvelope(
            Map<String, Object> message,
            boolean done,
            String doneReason
    ) {
        return encode(envelope(message, done, doneReason));
    }

    private Map<String, Object> envelope(
            Map<String, Object> message,
            boolean done,
            String doneReason
    ) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("model", "gpt-oss:20b");
        root.put("created_at", "2026-07-28T17:00:00Z");
        root.put("message", message);
        if (doneReason != null) {
            root.put("done_reason", doneReason);
        }
        root.put("done", done);
        return root;
    }

    private String encode(Map<String, Object> value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void assertRejected(
            String rawEnvelope,
            ResponseViolation expected
    ) {
        assertThatThrownBy(() ->
                responseGuard.inspectPinnedOllama(
                        securedRequest(),
                        rawEnvelope
                ))
                .isInstanceOfSatisfying(
                        ProviderResponseRejectedException.class,
                        rejection -> assertThat(
                                rejection.violation()
                        ).isEqualTo(expected)
                );
    }
}
