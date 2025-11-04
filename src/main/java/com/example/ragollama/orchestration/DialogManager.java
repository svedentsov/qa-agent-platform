package com.example.ragollama.orchestration;

import com.example.ragollama.chat.domain.ChatHistoryService;
import com.example.ragollama.chat.domain.ChatMessageRepository;
import com.example.ragollama.chat.domain.ChatSessionService;
import com.example.ragollama.chat.domain.model.ChatMessage;
import com.example.ragollama.chat.domain.model.ChatSession;
import com.example.ragollama.chat.domain.model.MessageRole;
import com.example.ragollama.orchestration.dto.MessageDto;
import com.example.ragollama.shared.config.properties.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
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
     * @param history       Собранная история сообщений для передачи в LLM.
     */
    public record TurnContext(UUID sessionId, UUID userMessageId, List<Message> history) {}

    private final ChatHistoryService chatHistoryService;
    private final ChatSessionService chatSessionService;
    private final ChatMessageRepository chatMessageRepository;
    private final AppProperties appProperties;

    /**
     * Инициирует "ход" в диалоге: находит или создает сессию, сохраняет
     * сообщение пользователя и собирает историю для LLM в рамках ОДНОЙ транзакции.
     *
     * @param sessionId     Опциональный ID сессии.
     * @param userMessage   Текст сообщения от пользователя.
     * @param role          Роль (всегда USER).
     * @return {@link Mono} с {@link TurnContext}, готовым для дальнейшей обработки.
     */
    @Transactional
    public Mono<TurnContext> startTurn(UUID sessionId, String userMessage, MessageRole role) {
        UserMessage currentMessage = new UserMessage(userMessage);

        // 1. Найти или создать сессию.
        return chatSessionService.findOrCreateSession(sessionId)
                .flatMap(session -> {
                    final UUID finalSessionId = session.getSessionId();

                    // 2. Сохранить сообщение пользователя, СВЯЗАННОЕ с этой сессией.
                    Mono<ChatMessage> userMessageMono = chatHistoryService.saveMessage(session, role, userMessage, null, null, null);

                    // 3. Собрать историю сообщений для контекста LLM.
                    Mono<List<Message>> historyMono = getHistory(finalSessionId);

                    // 4. Дождаться сохранения сообщения и сборки истории, затем собрать финальный контекст.
                    return Mono.zip(userMessageMono, historyMono)
                            .map(tuple -> {
                                ChatMessage savedUserMessage = tuple.getT1();
                                List<Message> history = new ArrayList<>(tuple.getT2());
                                history.add(currentMessage);
                                return new TurnContext(finalSessionId, savedUserMessage.getId(), history);
                            });
                });
    }

    /**
     * Инициирует "ход" на основе полной истории, переданной с клиента (например, при регенерации).
     *
     * @param sessionId  ID сессии.
     * @param userMessage Текст последнего сообщения пользователя.
     * @param historyDto  Полная история с клиента.
     * @return {@link Mono} с {@link TurnContext}.
     */
    public Mono<TurnContext> startTurnWithHistory(UUID sessionId, String userMessage, List<MessageDto> historyDto) {
        Mono<ChatSession> sessionMono = chatSessionService.findOrCreateSession(sessionId);
        List<Message> history = historyDto.stream()
                .map(dto -> (Message) new UserMessage(dto.content())) // Упрощенное преобразование
                .collect(Collectors.toList());

        return sessionMono.flatMap(session -> {
            // В этом сценарии мы не сохраняем пользовательское сообщение заново,
            // так как оно уже является частью истории, переданной с клиента.
            // Нам просто нужен ID последнего сообщения в истории как parentId.
            // Для простоты, пока оставим parentId null.
            return Mono.just(new TurnContext(session.getSessionId(), null, history));
        });
    }

    /**
     * Завершает "ход" в диалоге, сохраняя ответ ассистента со всеми метаданными.
     *
     * @param sessionId       ID сессии.
     * @param parentMessageId ID родительского сообщения (запроса пользователя).
     * @param content         Сгенерированный текст ответа.
     * @param role            Роль (ASSISTANT).
     * @param taskId          ID асинхронной задачи, которая сгенерировала ответ.
     * @param finalPrompt     Финальный промпт, использованный для генерации.
     * @return {@link Mono<Void>}, завершающийся после сохранения.
     */
    @Transactional
    public Mono<Void> endTurn(UUID sessionId, UUID parentMessageId, String content, MessageRole role, UUID taskId, String finalPrompt) {
        return chatSessionService.findAndVerifyOwnership(sessionId)
                .flatMap(session ->
                        chatHistoryService.saveMessage(session, role, content, parentMessageId, taskId, finalPrompt)
                                .then()
                );
    }

    private Mono<List<Message>> getHistory(UUID sessionId) {
        int maxHistory = appProperties.chat().history().maxMessages();
        return chatHistoryService.getLastNMessages(sessionId, maxHistory - 1);
    }
}
