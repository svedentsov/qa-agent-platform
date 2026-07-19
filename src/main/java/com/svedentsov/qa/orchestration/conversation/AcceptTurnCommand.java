package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.assistant.contract.AssistantPromptUsage;
import com.svedentsov.qa.orchestration.compatibility.UniversalAssistantContractMapper;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.PromptUsageDto;

import java.util.List;
import java.util.UUID;

/** Complete immutable input for accepting or idempotently reusing the USER side of one turn. */
public record AcceptTurnCommand(
        UUID sessionId,
        UUID clientTurnId,
        UUID parentMessageId,
        String userContent,
        List<UUID> fileIds,
        List<UUID> knowledgePageIds,
        List<AssistantPromptUsage> promptUsages,
        AssistantInteractionMode interactionMode
) {

    public AcceptTurnCommand {
        sessionId = ConversationContractSupport.requireId(sessionId, "sessionId");
        clientTurnId = ConversationContractSupport.requireId(clientTurnId, "clientTurnId");
        parentMessageId = ConversationContractSupport.optionalId(parentMessageId, "parentMessageId");
        userContent = userContent == null ? "" : userContent;
        fileIds = ConversationContractSupport.immutableList(fileIds, "fileIds");
        knowledgePageIds = ConversationContractSupport.immutableList(
                knowledgePageIds,
                "knowledgePageIds"
        );
        promptUsages = ConversationContractSupport.immutableList(promptUsages, "promptUsages");
    }

    /** Source-compatible bridge for legacy orchestration callers during retirement. */
    public AcceptTurnCommand(
            UUID sessionId,
            UUID clientTurnId,
            UUID parentMessageId,
            String userContent,
            List<UUID> fileIds,
            List<UUID> knowledgePageIds,
            List<PromptUsageDto> promptUsages,
            InteractionMode interactionMode
    ) {
        this(
                sessionId,
                clientTurnId,
                parentMessageId,
                userContent,
                fileIds,
                knowledgePageIds,
                UniversalAssistantContractMapper.toAssistantPromptUsages(promptUsages),
                UniversalAssistantContractMapper.toAssistantInteractionMode(interactionMode)
        );
    }
}
