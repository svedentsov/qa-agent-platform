package com.svedentsov.rag.chat.domain;

import com.svedentsov.rag.chat.domain.model.ChatMessage;
import com.svedentsov.rag.chat.domain.model.MessageRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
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
        return String.format("%s %s:\n%s", tsStr, role, content);
    }

    private String formatSingleMessage(ChatMessage message) {
        StringBuilder sb = new StringBuilder();
        sb.append(formatEntry(message.getRole().name(), message.getContent(), message.getCreatedAt()));

        if (message.getRole() == MessageRole.ASSISTANT
                && message.getFinalPrompt() != null
                && message.getFinalPrompt().contains("<doc")) {
            sb.append("\n[Context: Based on internal knowledge base]");
        }

        return sb.toString();
    }
}
