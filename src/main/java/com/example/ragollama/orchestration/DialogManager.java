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
 * <p>
 * Отвечает за координацию между созданием/поиском сессий, сохранением сообщений
 * и сборкой истории для передачи в нижележащие сервисы (RAG, Chat).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class DialogManager {

    /**
     * Контекстный объект, передающий состояние одного "хода" в диалоге.
     *
     * @param sessionId     ID сессии.
     * @param userMessageId ID сообщения пользователя, инициировавшего ход.
     */
    public record TurnContext(UUID sessionId, UUID userMessageId) {
    }

    private final ChatHistoryService chatHistoryService;
    private final ChatSessionService chatSessionService;
    private final ChatMessageRepository chatMessageRepository;
    private final AppProperties appProperties;
    private final ChatHistoryMapper chatHistoryMapper;

    /**
     * Находит или создает сессию для начала "хода" диалога.
     * <p>
     * Этот метод больше не сохраняет сообщение. Его единственная задача —
     * подготовить сессию для дальнейших операций в рамках одной транзакции.
     *
     * @param sessionId Опциональный ID сессии.
     * @return {@link Mono} с сущностью {@link ChatSession}.
     */
    @Transactional
    public Mono<ChatSession> findOrCreateSession(UUID sessionId) {
        return chatSessionService.findOrCreateSession(sessionId);
    }

    /**
     * Атомарно сохраняет пару "вопрос-ответ" (ход диалога) в базу данных
     * с помощью одной пакетной операции.
     *
     * @param session          Сущность сессии.
     * @param userContent      Текст сообщения пользователя.
     * @param assistantContent Текст ответа ассистента.
     * @param taskId           ID асинхронной задачи.
     * @param finalPrompt      Финальный промпт для ассистента.
     * @return {@link Mono<Void>}
     */
    @Transactional
    public Mono<Void> saveTurn(ChatSession session, String userContent, String assistantContent, UUID taskId, String finalPrompt) {
        return chatSessionService.findAndVerifyOwnership(session.getSessionId())
                .flatMap(managedSession -> {
                    ChatMessage userMessage = chatHistoryMapper.toChatMessageEntity(managedSession.getSessionId(), MessageRole.USER, userContent, null, null, null);
                    // Сначала сохраняем сообщение пользователя, чтобы получить его ID
                    return chatMessageRepository.save(userMessage)
                            .flatMap(savedUserMessage -> {
                                if (assistantContent != null && !assistantContent.isBlank()) {
                                    ChatMessage assistantMessage = chatHistoryMapper.toChatMessageEntity(managedSession.getSessionId(), MessageRole.ASSISTANT, assistantContent, savedUserMessage.getId(), taskId, finalPrompt);
                                    return chatMessageRepository.save(assistantMessage);
                                }
                                return Mono.empty();
                            });
                })
                .then()
                .doOnSuccess(v -> log.debug("Ход диалога для сессии {} успешно сохранен.", session.getSessionId()));
    }

    /**
     * Инициирует "ход" на основе полной истории, переданной с клиента (например, при регенерации).
     *
     * @param sessionId   ID сессии.
     * @param userMessage Текст последнего сообщения пользователя.
     * @param historyDto  Полная история с клиента.
     * @return {@link Mono} с {@link TurnContext}.
     */
    public Mono<TurnContext> startTurnWithHistory(UUID sessionId, String userMessage, List<MessageDto> historyDto) {
        Mono<ChatSession> sessionMono = chatSessionService.findOrCreateSession(sessionId);
        // В этом сценарии нам не нужно сохранять сообщение пользователя, так как оно уже есть в истории.
        // Мы просто возвращаем контекст для дальнейшей обработки.
        return sessionMono.flatMap(session ->
                Mono.just(new TurnContext(session.getSessionId(), null)) // userMessageId не нужен, так как мы не создаем новое сообщение
        );
    }

    /**
     * Получает историю сообщений для указанного запроса.
     * Если в запросе уже есть история (например, при регенерации), использует ее.
     * В противном случае, загружает историю из базы данных.
     *
     * @param request Универсальный запрос пользователя.
     * @return {@link Mono} со списком сообщений.
     */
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
     * Сохраняет ход диалога, включая метрики генерации.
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
            Long durationMs
    ) {
        return chatSessionService.findAndVerifyOwnership(session.getSessionId())
                .flatMap(managedSession -> {
                    // 1. Сохраняем сообщение пользователя
                    ChatMessage userMessage = chatHistoryMapper.toChatMessageEntity(
                            managedSession.getSessionId(), MessageRole.USER, userContent, null, null, null
                    );
                    return chatMessageRepository.save(userMessage)
                            .flatMap(savedUserMessage -> {
                                if (assistantContent != null && !assistantContent.isBlank()) {
                                    // 2. Сохраняем сообщение ассистента с метриками
                                    ChatMessage assistantMessage = chatHistoryMapper.toChatMessageEntity(
                                            managedSession.getSessionId(), MessageRole.ASSISTANT, assistantContent,
                                            savedUserMessage.getId(), taskId, finalPrompt
                                    );

                                    // Заполняем новые поля
                                    assistantMessage.setModelName(modelName);
                                    assistantMessage.setTotalTokens(totalTokens);
                                    assistantMessage.setDurationMs(durationMs);

                                    return chatMessageRepository.save(assistantMessage);
                                }
                                return Mono.empty();
                            });
                })
                .then()
                .doOnSuccess(v -> log.debug("Ход диалога с метриками для сессии {} сохранен.", session.getSessionId()));
    }
}
