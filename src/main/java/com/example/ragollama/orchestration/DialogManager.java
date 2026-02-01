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

    @Transactional
    public Mono<Void> saveTurn(
            ChatSession session,
            String userContent,
            String assistantContent,
            UUID taskId,
            String finalPrompt,
            UUID parentMessageId
    ) {
        return chatSessionService.findAndVerifyOwnership(session.getSessionId())
                .flatMap(managedSession -> {
                    Mono<UUID> userMessageIdMono;
                    if (parentMessageId != null) {
                        log.debug("Регенерация: используем существующее сообщение пользователя ID={}", parentMessageId);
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
                            return chatMessageRepository.save(assistantMessage)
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

    public Mono<Void> saveTurn(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt) {
        return saveTurn(session, userContent, assistantContent, taskId, finalPrompt, null);
    }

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
