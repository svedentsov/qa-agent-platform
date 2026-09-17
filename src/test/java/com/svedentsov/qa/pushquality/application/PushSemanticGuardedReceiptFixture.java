package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Synthetic source through the real opaque guard; no provider invocation.
 */
public final class PushSemanticGuardedReceiptFixture {
    private PushSemanticGuardedReceiptFixture() {
    }

    public static PushSemanticProviderResponseGuard.GuardedStructuredOutput guarded(boolean discarded) {
        try {
            var contracts = new PushSemanticTaskContractRegistry(new PushSemanticRubricRegistry(), new PushSemanticOutputSchemaRegistry());
            var envelopes = new PushSemanticPromptEnvelopeFactory(contracts);
            var content = new SemanticContentItem("item-1", "d".repeat(64), "Заголовок", "Описание", List.of());
            var group = EvaluatorRuleGroup.valueOf("CONTENT_SHAPE");
            var input = new ConfigurableEvaluatorTaskInput(group, "version-7", List.of(new ConfigurableEvaluatorItem(
                content.itemRef(), content.contentHash(), EvaluatorRuleCode.of("QUALITY_TITLE_LENGTH", group), content,
                List.of(new EvidenceSpan(SemanticContentField.TITLE, 0, 9, "Заголовок")))), "b".repeat(64));
            String prompt = "Check the configured title length.";
            var instruction = new PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction(SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                "evaluator-version:30000000-0000-4000-8000-000000000007:7", prompt, null, PushSemanticPromptEnvelopeFactory.rawSha256(prompt));
            var envelope = envelopes.create(UUID.fromString("20000000-0000-0000-0000-000000000001"), input, instruction);
            var request = new PushSemanticLlmRequestSecurityGuard(contracts, envelopes).validate(envelope,
                new PushSemanticLlmRequestOptions(PushLlmProvider.OLLAMA, PushSemanticTaskRuntimePolicy.PINNED_MODEL, true, false,
                    instruction.modelConfiguration().maxOutputTokens(), envelope.responseFormat(), List.of(), null, List.of(), null,
                    false, PushSemanticTaskRuntimePolicy.runtimeOptions(SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE, instruction.modelConfiguration())),
                PushSemanticResolvedInferenceManifest.resolve(
                    SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                    instruction.modelConfiguration()
                ));
            var message = new java.util.LinkedHashMap<String, Object>();
            message.put("role", "assistant");
            message.put("content", "{\"synthetic\":\"Привет\"}");
            if (discarded) message.put("thinking", "PRIVATE_REASONING_SENTINEL");
            String raw = new ObjectMapper().writeValueAsString(Map.of("model", "gpt-oss:20b", "message", message,
                "done", true, "done_reason", "stop", "prompt_eval_count", 12, "eval_count", 7, "total_duration", 100L));
            return new PushSemanticProviderResponseGuard().inspectPinnedOllama(request, raw);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException(error);
        }
    }
}
