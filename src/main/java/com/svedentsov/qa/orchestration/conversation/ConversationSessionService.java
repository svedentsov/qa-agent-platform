package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Conversation-facing boundary for session creation and ownership checks.
 *
 * <p>Keeping both operations behind one small service prevents turn acceptance and persistence
 * code from bypassing the canonical chat ownership policy.</p>
 */
@Service
public class ConversationSessionService {

    private final ChatSessionService chatSessionService;

    public ConversationSessionService(ChatSessionService chatSessionService) {
        this.chatSessionService = Objects.requireNonNull(chatSessionService, "chatSessionService");
    }

    @Transactional
    public Mono<ChatSession> findOrCreateSession(UUID sessionId) {
        return chatSessionService.findOrCreateSession(sessionId);
    }

    @Transactional(readOnly = true)
    public Mono<ChatSession> findAndVerifyOwnership(UUID sessionId) {
        return chatSessionService.findAndVerifyOwnership(sessionId);
    }
}
