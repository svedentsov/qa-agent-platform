package com.svedentsov.qa.chat.domain;

import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class ChatHistoryFormatter {

    private static final DateTimeFormatter TIMESTAMP_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    public String format(List<ChatMessage> history) {
        if (history == null || history.isEmpty()) {
            return "Это начало нового диалога.";
        }
        return history.stream()
                .map(this::formatSingleMessage)
                .collect(Collectors.joining("\n\n"));
    }

    public String formatEntry(String role, String content, OffsetDateTime timestamp) {
        String tsStr = timestamp != null ? timestamp.format(TIMESTAMP_FORMATTER) : "";
        return String.format("%s %s:\n%s", tsStr, roleLabel(role), content);
    }

    private String formatSingleMessage(ChatMessage message) {
        StringBuilder sb = new StringBuilder();
        sb.append(formatEntry(message.getRole().name(), message.getContent(), message.getCreatedAt()));

        if (message.getRole() == MessageRole.ASSISTANT
                && message.getFinalPrompt() != null
                && message.getFinalPrompt().contains("<doc")) {
            sb.append("\n[Контекст: на основе внутренней базы знаний]");
        }

        return sb.toString();
    }

    private String roleLabel(String role) {
        if (role == null || role.isBlank()) {
            return "Сообщение";
        }
        return switch (role.trim().toUpperCase(Locale.ROOT)) {
            case "USER" -> "Пользователь";
            case "ASSISTANT" -> "Ассистент";
            default -> role;
        };
    }
}
