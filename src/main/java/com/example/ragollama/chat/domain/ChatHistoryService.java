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

/**
 * Сервис для управления историей сообщений в чате, адаптированный для R2DBC.
 * <p>
 * Инкапсулирует логику сохранения и извлечения сообщений из репозитория,
 * делегируя задачи маппинга специализированному компоненту {@link ChatHistoryMapper}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ChatHistoryService {

    private final ChatMessageRepository chatMessageRepository;
    private final ChatHistoryMapper chatHistoryMapper;
    private final ChatSessionRepository chatSessionRepository;

    /**
     * Асинхронно сохраняет новое сообщение в базу данных в рамках транзакции.
     *
     * @param session     Сущность текущей сессии чата.
     * @param role        Роль автора сообщения.
     * @param content     Текст сообщения.
     * @param parentId    ID родительского сообщения (для ответов ассистента).
     * @param taskId      ID асинхронной задачи, сгенерировавшей сообщение.
     * @param finalPrompt Финальный промпт, использованный для генерации ответа.
     * @return {@link Mono} с сохраненной сущностью {@link ChatMessage}.
     */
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

    /**
     * Асинхронно получает последние N сообщений из указанной сессии чата.
     *
     * @param sessionId ID сессии.
     * @param lastN     Количество сообщений, которые нужно извлечь.
     * @return {@link Mono} со списком сообщений в формате {@link Message} Spring AI.
     */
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

    /**
     * Асинхронно получает полные сущности последних N сообщений из указанной сессии чата.
     *
     * @param sessionId ID сессии.
     * @param lastN     Количество сообщений для извлечения.
     * @return {@link Mono} со списком полных сущностей {@link ChatMessage}.
     */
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
