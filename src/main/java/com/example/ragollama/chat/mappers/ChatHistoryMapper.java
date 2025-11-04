package com.example.ragollama.chat.mappers;

import com.example.ragollama.chat.domain.model.ChatMessage;
import com.example.ragollama.chat.domain.model.MessageRole;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Компонент-маппер для преобразования между доменными моделями чата и моделями Spring AI.
 * <p>
 * Отвечает за создание и преобразование объектов, связанных с историей чата,
 * обеспечивая четкое разделение между слоем персистентности и бизнес-логикой.
 */
@Component
public class ChatHistoryMapper {

    /**
     * Преобразует список доменных сущностей сообщений в список сообщений формата Spring AI.
     *
     * @param recentMessages Список доменных сущностей {@link ChatMessage}.
     * @return Список сообщений {@link Message}, готовый для передачи в LLM.
     */
    public List<Message> toSpringAiMessages(List<ChatMessage> recentMessages) {
        if (recentMessages == null || recentMessages.isEmpty()) {
            return Collections.emptyList();
        }
        return recentMessages.stream()
                .map(this::toSpringAiMessage)
                .collect(Collectors.toList());
    }

    /**
     * Создает новую, не сохраненную сущность {@link ChatMessage} для персистентности.
     *
     * @param sessionId  ID сессии, к которой относится сообщение.
     * @param role       Роль отправителя (USER или ASSISTANT).
     * @param content    Текст сообщения.
     * @param parentId   ID родительского сообщения для поддержки ветвления.
     * @param taskId     ID асинхронной задачи, сгенерировавшей это сообщение.
     * @param finalPrompt Финальный промпт, использованный для генерации (для ASSISTANT).
     * @return Новая сущность {@link ChatMessage}.
     */
    public ChatMessage toChatMessageEntity(UUID sessionId, MessageRole role, String content, UUID parentId, UUID taskId, String finalPrompt) {
        return ChatMessage.builder()
                .sessionId(sessionId)
                .parentId(parentId)
                .taskId(taskId)
                .role(role)
                .content(content)
                .finalPrompt(finalPrompt)
                .createdAt(OffsetDateTime.now())
                .build();
    }

    /**
     * Конвертирует одну доменную сущность {@link ChatMessage} в соответствующий
     * тип {@link Message} из Spring AI.
     *
     * @param chatMessage Сущность из базы данных.
     * @return Объект {@link UserMessage} или {@link AssistantMessage}.
     */
    private Message toSpringAiMessage(ChatMessage chatMessage) {
        return switch (chatMessage.getRole()) {
            case USER -> new UserMessage(chatMessage.getContent());
            case ASSISTANT -> new AssistantMessage(chatMessage.getContent());
        };
    }
}
