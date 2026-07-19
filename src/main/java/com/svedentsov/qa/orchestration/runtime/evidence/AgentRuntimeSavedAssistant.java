package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.rag.domain.model.SourceCitation;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Result committed by the atomic assistant-message/citation persistence boundary. */
public record AgentRuntimeSavedAssistant(
        ChatMessage message,
        List<AgentRuntimeCitation> citations,
        List<SourceCitation> sourceCitations
) {

    public AgentRuntimeSavedAssistant {
        message = Objects.requireNonNull(message, "message");
        if (message.getId() == null) {
            throw new IllegalArgumentException("saved assistant message must have an id");
        }
        citations = List.copyOf(citations == null ? List.of() : citations);
        sourceCitations = List.copyOf(sourceCitations == null ? List.of() : sourceCitations);
    }

    public UUID assistantMessageId() {
        return message.getId();
    }
}
