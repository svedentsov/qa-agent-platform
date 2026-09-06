package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.PromptEnvelope;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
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
        ProfileTaskInstruction profileInstruction,
        int attemptNumber,
        PushSemanticResolvedInferenceManifest.Manifest frozenInference
    ) {
        PromptEnvelope prompt = prompts.create(
            Objects.requireNonNull(stageAttemptId, "stageAttemptId"),
            Objects.requireNonNull(taskInput, "taskInput"),
            profileInstruction,
            attemptNumber
        );
        SemanticTaskType taskType = taskInput.taskType();
        var inference = requireFrozenInference(taskType, frozenInference);
        PushSemanticLlmRequestOptions proposed = new PushSemanticLlmRequestOptions(
            inference.provider(),
            inference.modelName(),
            true,
            false,
            inference.maxOutputTokens(),
            prompt.responseFormat(),
            List.of(),
            null,
            List.of(),
            null,
            false,
            inference.options()
        );
        return security.validate(prompt, proposed, inference);
    }

    private static PushSemanticResolvedInferenceManifest.Manifest
    requireFrozenInference(
        SemanticTaskType taskType,
        PushSemanticResolvedInferenceManifest.Manifest inference
    ) {
        var exact = Objects.requireNonNull(inference, "frozenInference");
        if (exact.taskType() != taskType) {
            throw new IllegalArgumentException(
                "Frozen inference belongs to another semantic task"
            );
        }
        return exact;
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
