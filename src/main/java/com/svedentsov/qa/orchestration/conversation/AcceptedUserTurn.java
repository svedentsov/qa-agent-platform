package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.compatibility.UniversalAssistantContractMapper;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Immutable identity and server-authorized context of one durably accepted USER message. */
public record AcceptedUserTurn(
        UUID sessionId,
        UUID userMessageId,
        UUID branchId,
        UUID turnId,
        String userContent,
        AssistantInteractionMode interactionMode,
        UUID commandId,
        AcceptedTurnSourceContext sourceContext
) {

    public AcceptedUserTurn {
        sessionId = ConversationContractSupport.requireId(sessionId, "sessionId");
        userMessageId = ConversationContractSupport.requireId(userMessageId, "userMessageId");
        branchId = ConversationContractSupport.requireId(branchId, "branchId");
        turnId = ConversationContractSupport.requireId(turnId, "turnId");
        if (!userMessageId.equals(turnId)) {
            throw new IllegalArgumentException("turnId must equal the durable accepted USER message id");
        }
        commandId = ConversationContractSupport.requireId(commandId, "commandId");
        userContent = userContent == null ? "" : userContent;
        sourceContext = sourceContext == null
                ? AcceptedTurnSourceContext.empty(false)
                : sourceContext;
    }

    /** Source-compatible bridge for legacy orchestration callers during retirement. */
    public AcceptedUserTurn(
            UUID sessionId,
            UUID userMessageId,
            UUID branchId,
            UUID turnId,
            String userContent,
            InteractionMode interactionMode,
            UUID commandId,
            AcceptedTurnSourceContext sourceContext
    ) {
        this(
                sessionId,
                userMessageId,
                branchId,
                turnId,
                userContent,
                UniversalAssistantContractMapper.toAssistantInteractionMode(interactionMode),
                commandId,
                sourceContext
        );
    }

    public AcceptedUserTurn(
            UUID sessionId,
            UUID userMessageId,
            UUID branchId,
            UUID turnId,
            String userContent,
            AssistantInteractionMode interactionMode
    ) {
        this(
                sessionId,
                userMessageId,
                branchId,
                turnId,
                userContent,
                interactionMode,
                userMessageId,
                AcceptedTurnSourceContext.empty(false)
        );
    }

    public AcceptedUserTurn(
            UUID sessionId,
            UUID userMessageId,
            UUID branchId,
            UUID turnId,
            String userContent,
            AssistantInteractionMode interactionMode,
            AcceptedTurnSourceContext sourceContext
    ) {
        this(
                sessionId,
                userMessageId,
                branchId,
                turnId,
                userContent,
                interactionMode,
                userMessageId,
                sourceContext
        );
    }

    public AcceptedUserTurn(
            UUID sessionId,
            UUID userMessageId,
            String userContent,
            AssistantInteractionMode interactionMode
    ) {
        this(
                sessionId,
                userMessageId,
                AgentRuntimeCorrelationIds.defaultBranchIdForSession(sessionId),
                userMessageId,
                userContent,
                interactionMode,
                userMessageId,
                AcceptedTurnSourceContext.empty(false)
        );
    }

    public AcceptedUserTurn(
            UUID sessionId,
            UUID userMessageId,
            UUID branchId,
            UUID turnId,
            String userContent,
            InteractionMode interactionMode
    ) {
        this(
                sessionId,
                userMessageId,
                branchId,
                turnId,
                userContent,
                UniversalAssistantContractMapper.toAssistantInteractionMode(interactionMode),
                userMessageId,
                AcceptedTurnSourceContext.empty(false)
        );
    }

    public AcceptedUserTurn(
            UUID sessionId,
            UUID userMessageId,
            UUID branchId,
            UUID turnId,
            String userContent,
            InteractionMode interactionMode,
            AcceptedTurnSourceContext sourceContext
    ) {
        this(
                sessionId,
                userMessageId,
                branchId,
                turnId,
                userContent,
                UniversalAssistantContractMapper.toAssistantInteractionMode(interactionMode),
                userMessageId,
                sourceContext
        );
    }

    public AcceptedUserTurn(
            UUID sessionId,
            UUID userMessageId,
            String userContent,
            InteractionMode interactionMode
    ) {
        this(
                sessionId,
                userMessageId,
                AgentRuntimeCorrelationIds.defaultBranchIdForSession(sessionId),
                userMessageId,
                userContent,
                UniversalAssistantContractMapper.toAssistantInteractionMode(interactionMode),
                userMessageId,
                AcceptedTurnSourceContext.empty(false)
        );
    }

    public AcceptedUserTurn withSourceContext(AcceptedTurnSourceContext nextSourceContext) {
        return new AcceptedUserTurn(
                sessionId,
                userMessageId,
                branchId,
                turnId,
                userContent,
                interactionMode,
                commandId,
                Objects.requireNonNull(nextSourceContext, "nextSourceContext")
        );
    }

    /** Exposes only the neutral source contract to evidence orchestration. */
    public boolean sourceRegistryApplied() {
        return sourceContext.registryApplied();
    }

    /** Exposes authorized sources without coupling evidence code to runtime source internals. */
    public List<AuthorizedSource> authorizedSources() {
        return sourceContext.sourceHandles().stream()
                .map(handle -> (AuthorizedSource) handle)
                .toList();
    }

    public UniversalRequest effectiveRequest(UniversalRequest request) {
        UniversalRequest original = Objects.requireNonNull(request, "request");
        UniversalRequest effective = sourceContext.applyTo(original);
        if (Objects.equals(effective.clientTurnId(), original.clientTurnId())) {
            return effective;
        }
        return new UniversalRequest(
                effective.query(),
                effective.sessionId(),
                effective.parentMessageId(),
                effective.context(),
                effective.history(),
                effective.ragOptions(),
                effective.openApiSource(),
                effective.fileIds(),
                effective.knowledgePageIds(),
                effective.promptUsages(),
                effective.agentMentions(),
                effective.modelName(),
                effective.mode(),
                original.clientTurnId()
        );
    }

    /** Applies server-authorized source bindings without returning to a transport DTO. */
    public AssistantTurnRequest effectiveRequest(AssistantTurnRequest request) {
        return sourceContext.applyTo(Objects.requireNonNull(request, "request"));
    }
}
