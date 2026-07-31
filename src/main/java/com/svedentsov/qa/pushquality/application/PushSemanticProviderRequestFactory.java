package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.application
        .PushSemanticPromptEnvelopeFactory.PromptEnvelope;
import com.svedentsov.qa.pushquality.application
        .PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.shared.llm.LlmProvider;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;
import com.svedentsov.qa.shared.llm.OllamaRuntimeOptions;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Builds the one exact proposed provider request and immediately converts it
 * into the request-security capability consumed by the HTTP adapter.
 */
@Component
public final class PushSemanticProviderRequestFactory {

    private static final String PINNED_MODEL = "gpt-oss:20b";

    private final PushSemanticPromptEnvelopeFactory prompts;
    private final PushSemanticLlmRequestSecurityGuard security;

    public PushSemanticProviderRequestFactory(
            PushSemanticPromptEnvelopeFactory prompts,
            PushSemanticLlmRequestSecurityGuard security
    ) {
        this.prompts = Objects.requireNonNull(prompts, "prompts");
        this.security = Objects.requireNonNull(security, "security");
    }

    public SecuredRequest create(
            UUID stageAttemptId,
            SemanticTaskInput taskInput
    ) {
        return create(stageAttemptId, taskInput, null);
    }

    public SecuredRequest create(
            UUID stageAttemptId,
            SemanticTaskInput taskInput,
            ProfileTaskInstruction profileInstruction
    ) {
        PromptEnvelope prompt = prompts.create(
                Objects.requireNonNull(stageAttemptId, "stageAttemptId"),
                Objects.requireNonNull(taskInput, "taskInput"),
                profileInstruction
        );
        SemanticTaskType taskType = taskInput.taskType();
        OllamaRuntimeOptions.ReasoningLevel reasoning =
                OllamaRuntimeOptions.ReasoningLevel.LOW;
        LlmRequestOptions proposed = new LlmRequestOptions(
                LlmProvider.OLLAMA,
                PINNED_MODEL,
                true,
                false,
                outputTokens(taskType),
                prompt.taskContract()
                        .outputSchema()
                        .responseFormat(),
                List.of(),
                null,
                List.of(),
                null,
                false,
                OllamaRuntimeOptions.deterministic(
                        8192,
                        424242,
                        reasoning
                )
        );
        return security.validate(prompt, proposed);
    }

    boolean canReconstructExactRequest(
            PushSemanticBatchVersions versions,
            SemanticTaskType taskType,
            ProfileTaskInstruction profileInstruction
    ) {
        return prompts.matchesHistoricalVersions(
                versions,
                taskType,
                profileInstruction
        );
    }

    private static int outputTokens(SemanticTaskType taskType) {
        return switch (taskType) {
            case CLAIM_EXTRACT -> 768;
            case LANGUAGE_RELATION_EVALUATE -> 2_048;
            case TONE_SAFETY_CLASSIFY, FINDING_VERIFY -> 1_024;
            case REMEDIATION_PLAN -> 512;
        };
    }

}
