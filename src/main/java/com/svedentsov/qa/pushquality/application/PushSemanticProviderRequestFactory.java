package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.PromptEnvelope;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.shared.llm.LlmProvider;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;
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
        SemanticTaskInput taskInput,
        ProfileTaskInstruction profileInstruction
    ) {
        return create(
            stageAttemptId,
            taskInput,
            profileInstruction,
            1
        );
    }

    public SecuredRequest create(
        UUID stageAttemptId,
        SemanticTaskInput taskInput,
        ProfileTaskInstruction profileInstruction,
        int attemptNumber
    ) {
        PromptEnvelope prompt = prompts.create(
            Objects.requireNonNull(stageAttemptId, "stageAttemptId"),
            Objects.requireNonNull(taskInput, "taskInput"),
            profileInstruction,
            attemptNumber
        );
        SemanticTaskType taskType = taskInput.taskType();
        var modelConfiguration = Objects.requireNonNull(
            profileInstruction,
            "profileInstruction"
        ).modelConfiguration();
        LlmRequestOptions proposed = new LlmRequestOptions(
            LlmProvider.OLLAMA,
            PushSemanticTaskRuntimePolicy.PINNED_MODEL,
            true,
            false,
            PushSemanticTaskRuntimePolicy.outputTokens(
                taskType, modelConfiguration
            ),
            prompt.responseFormat(),
            List.of(),
            null,
            List.of(),
            null,
            false,
            PushSemanticTaskRuntimePolicy.runtimeOptions(
                taskType, modelConfiguration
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

}
