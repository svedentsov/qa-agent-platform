package com.example.ragollama.chat.domain;

import com.example.ragollama.chat.domain.model.ChatMessage;
import com.example.ragollama.chat.domain.model.ChatSession;
import com.example.ragollama.chat.domain.model.MessageRole;
import com.example.ragollama.chat.mappers.ChatHistoryMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class ChatHistoryService {

    private final ChatMessageRepository chatMessageRepository;
    private final ChatHistoryMapper chatHistoryMapper;
    private final ChatSessionRepository chatSessionRepository;

    @Transactional
    public Mono<ChatMessage> saveMessage(ChatSession session, MessageRole role, String content, UUID parentId, UUID taskId, String finalPrompt) {
        return chatSessionRepository.findById(session.getSessionId())
                .switchIfEmpty(Mono.error(new IllegalStateException("Session not found for saving message")))
                .flatMap(managedSession -> {
                    ChatMessage message = chatHistoryMapper.toChatMessageEntity(managedSession.getSessionId(), role, content, parentId, taskId, finalPrompt);
                    return chatMessageRepository.save(message);
                })
                .doOnSuccess(saved -> log.debug("Сохранено сообщение для сессии {}: Role={}, ParentId={}, TaskId={}", session.getSessionId(), role, parentId, taskId));
    }

    @Transactional(readOnly = true)
    public Mono<List<Message>> getLastNMessages(UUID sessionId, int lastN) {
        if (lastN <= 0) {
            return Mono.just(List.of());
        }
        return chatMessageRepository.findRecentMessages(sessionId, lastN)
                .collectList()
                .map(chatHistoryMapper::toSpringAiMessages)
                .doOnSuccess(list -> log.debug("Загружено {} сообщений для сессии {}", list.size(), sessionId));
    }

    @Transactional(readOnly = true)
    public Mono<List<ChatMessage>> getFullLastNMessages(UUID sessionId, int lastN) {
        if (lastN <= 0) {
            return Mono.just(List.of());
        }
        return chatMessageRepository.findRecentMessages(sessionId, lastN)
                .collectList()
                .doOnSuccess(list -> log.debug("Загружено {} полных сущностей сообщений для сессии {}", list.size(), sessionId));
    }
}
