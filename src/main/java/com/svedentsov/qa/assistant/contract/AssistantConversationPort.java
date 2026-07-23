package com.svedentsov.qa.assistant.contract;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Flow;

/** Branch and evidence queries required by conversation presentation. */
public interface AssistantConversationPort {

    Flow.Publisher<UUID> resolveActiveBranch(UUID sessionId, String actorId);

    /**
     * Switches the active branch under the already verified conversation actor. The explicit
     * actor is necessary because the neutral Flow boundary cannot carry Reactor request context.
     */
    Flow.Publisher<UUID> switchToAssistant(UUID sessionId, UUID assistantMessageId, String actorId);

    default Flow.Publisher<UUID> switchToAssistant(UUID sessionId, UUID assistantMessageId) {
        return switchToAssistant(sessionId, assistantMessageId, null);
    }

    Flow.Publisher<UUID> findActiveBranchId(UUID sessionId);

    Flow.Publisher<AssistantBranchOption> listBranches(UUID sessionId, String actorId);

    Flow.Publisher<AssistantEvidenceCitation> citationsForMessages(List<UUID> assistantMessageIds);
}
