package com.example.ragollama.chat.domain;

import com.example.ragollama.chat.domain.model.ChatMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Специализированный сервис-форматтер, отвечающий за преобразование
 * истории сообщений в текстовое представление, понятное для LLM.
 * <p>
 * Этот компонент инкапсулирует всю логику форматирования, включая добавление
 * метаданных (роли, временные метки, источники), что соответствует
 * Принципу Единственной Ответственности (SRP).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ChatHistoryFormatter {

    private static final DateTimeFormatter TIMESTAMP_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * Преобразует список сущностей {@link ChatMessage} в единую строку,
     * оптимизированную для передачи в контекст LLM.
     *
     * @param history Список сообщений из базы данных.
     * @return Форматированная строка истории диалога.
     */
    public String format(List<ChatMessage> history) {
        if (history == null || history.isEmpty()) {
            return "Это начало нового диалога.";
        }
        return history.stream()
                .map(this::formatSingleMessage)
                .collect(Collectors.joining("\n\n"));
    }

    /**
     * Форматирует одно сообщение, добавляя роль, временную метку и,
     * для ассистента, список использованных источников.
     *
     * @param message Сущность сообщения.
     * @return Отформатированная строка для одного сообщения.
     */
    private String formatSingleMessage(ChatMessage message) {
        StringBuilder sb = new StringBuilder();
        String timestamp = message.getCreatedAt().format(TIMESTAMP_FORMATTER);

        sb.append(String.format("[%s] %s:", timestamp, message.getRole().name()));
        sb.append("\n").append(message.getContent());

        // Для сообщений ассистента добавляем информацию об источниках, если они есть
        if (message.getRole() == com.example.ragollama.chat.domain.model.MessageRole.ASSISTANT && message.getFinalPrompt() != null && message.getFinalPrompt().contains("<doc")) {
            // Эта простая эвристика предполагает, что если в промпте были документы, то это был RAG-ответ.
            // В более сложной системе здесь можно было бы использовать данные из RagAuditLog.
            sb.append("\n[Context: Based on internal knowledge base]");
        }

        return sb.toString();
    }
}
