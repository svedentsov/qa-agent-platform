package com.example.ragollama.orchestration;

import com.example.ragollama.chat.domain.ChatHistoryService;
import com.example.ragollama.chat.domain.ChatMessageRepository;
import com.example.ragollama.chat.domain.ChatSessionService;
import com.example.ragollama.chat.domain.model.ChatMessage;
import com.example.ragollama.chat.domain.model.ChatSession;
import com.example.ragollama.chat.domain.model.MessageRole;
import com.example.ragollama.chat.mappers.ChatHistoryMapper;
import com.example.ragollama.orchestration.dto.MessageDto;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.shared.config.properties.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Сервис-оркестратор для управления "ходом" в диалоге, адаптированный для R2DBC.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class DialogManager {

    public record TurnContext(UUID sessionId, UUID userMessageId) {
    }

    private final ChatHistoryService chatHistoryService;
    private final ChatSessionService chatSessionService;
    private final ChatMessageRepository chatMessageRepository;
    private final AppProperties appProperties;
    private final ChatHistoryMapper chatHistoryMapper;

    @Transactional
    public Mono<ChatSession> findOrCreateSession(UUID sessionId) {
        return chatSessionService.findOrCreateSession(sessionId);
    }

    /**
     * Атомарно сохраняет ход диалога.
     * Исправлено: поддерживает ветвление при регенерации (если передан parentMessageId).
     */
    @Transactional
    public Mono<Void> saveTurn(
            ChatSession session,
            String userContent,
            String assistantContent,
            UUID taskId,
            String finalPrompt,
            UUID parentMessageId // NEW ARGUMENT
    ) {
        return chatSessionService.findAndVerifyOwnership(session.getSessionId())
                .flatMap(managedSession -> {
                    // Если передан parentMessageId (регенерация), мы НЕ создаем новое сообщение пользователя.
                    // Мы используем этот ID как родителя для нового ответа ассистента.
                    Mono<UUID> userMessageIdMono;
                    if (parentMessageId != null) {
                        log.debug("Регенерация: используем существующее сообщение пользователя ID={}", parentMessageId);
                        userMessageIdMono = Mono.just(parentMessageId);
                    } else {
                        // Стандартный флоу: создаем новое сообщение пользователя
                        ChatMessage userMessage = chatHistoryMapper.toChatMessageEntity(
                                managedSession.getSessionId(), MessageRole.USER, userContent, null, null, null
                        );
                        userMessageIdMono = chatMessageRepository.save(userMessage).map(ChatMessage::getId);
                    }

                    return userMessageIdMono.flatMap(userId -> {
                        if (assistantContent != null && !assistantContent.isBlank()) {
                            ChatMessage assistantMessage = chatHistoryMapper.toChatMessageEntity(
                                    managedSession.getSessionId(), MessageRole.ASSISTANT, assistantContent,
                                    userId, taskId, finalPrompt
                            );
                            return chatMessageRepository.save(assistantMessage)
                                    // Также обновляем активную ветку в сессии для этого родителя
                                    .flatMap(savedAssistant ->
                                            chatSessionService.setActiveBranch(session.getSessionId(), userId, savedAssistant.getId())
                                    );
                        }
                        return Mono.empty();
                    });
                })
                .then()
                .doOnSuccess(v -> log.debug("Ход диалога для сессии {} сохранен.", session.getSessionId()));
    }

    // Перегруженный метод для совместимости
    public Mono<Void> saveTurn(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt) {
        return saveTurn(session, userContent, assistantContent, taskId, finalPrompt, null);
    }

    // ... getHistoryForRequest ...
    public Mono<List<MessageDto>> getHistoryForRequest(UniversalRequest request) {
        if (request.history() != null && !request.history().isEmpty()) {
            return Mono.just(request.history());
        }
        if (request.sessionId() == null) {
            return Mono.just(List.of());
        }

        int maxHistory = appProperties.chat().history().maxMessages();
        return chatHistoryService.getLastNMessages(request.sessionId(), maxHistory)
                .map(messages -> messages.stream()
                        .map(m -> new MessageDto(m.getMessageType().name(), m.getText()))
                        .collect(Collectors.toList())
                );
    }

    /**
     * Сохраняет ход диалога с метриками.
     * Исправлено: поддерживает ветвление.
     */
    @Transactional
    public Mono<Void> saveTurnWithMetrics(
            ChatSession session,
            String userContent,
            String assistantContent,
            UUID taskId,
            String finalPrompt,
            String modelName,
            Integer totalTokens,
            Long durationMs,
            UUID parentMessageId
    ) {
        return chatSessionService.findAndVerifyOwnership(session.getSessionId())
                .flatMap(managedSession -> {

                    Mono<UUID> userMessageIdMono;
                    if (parentMessageId != null) {
                        log.debug("Регенерация (с метриками): используем существующее сообщение ID={}", parentMessageId);
                        userMessageIdMono = Mono.just(parentMessageId);
                    } else {
                        ChatMessage userMessage = chatHistoryMapper.toChatMessageEntity(
                                managedSession.getSessionId(), MessageRole.USER, userContent, null, null, null
                        );
                        userMessageIdMono = chatMessageRepository.save(userMessage).map(ChatMessage::getId);
                    }

                    return userMessageIdMono.flatMap(userId -> {
                        if (assistantContent != null && !assistantContent.isBlank()) {
                            ChatMessage assistantMessage = chatHistoryMapper.toChatMessageEntity(
                                    managedSession.getSessionId(), MessageRole.ASSISTANT, assistantContent,
                                    userId, taskId, finalPrompt
                            );

                            assistantMessage.setModelName(modelName);
                            assistantMessage.setTotalTokens(totalTokens);
                            assistantMessage.setDurationMs(durationMs);

                            return chatMessageRepository.save(assistantMessage)
                                    .flatMap(savedAssistant ->
                                            chatSessionService.setActiveBranch(session.getSessionId(), userId, savedAssistant.getId())
                                    );
                        }
                        return Mono.empty();
                    });
                })
                .then()
                .doOnSuccess(v -> log.debug("Ход диалога с метриками для сессии {} сохранен.", session.getSessionId()));
    }
}
