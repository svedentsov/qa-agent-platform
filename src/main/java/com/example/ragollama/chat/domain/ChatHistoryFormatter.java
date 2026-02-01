package com.example.ragollama.chat.domain;

import com.example.ragollama.chat.domain.model.ChatMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class ChatHistoryFormatter {

    private static final DateTimeFormatter TIMESTAMP_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public String format(List<ChatMessage> history) {
        if (history == null || history.isEmpty()) {
            return "Это начало нового диалога.";
        }
        return history.stream()
                .map(this::formatSingleMessage)
                .collect(Collectors.joining("\n\n"));
    }

    private String formatSingleMessage(ChatMessage message) {
        StringBuilder sb = new StringBuilder();
        String timestamp = message.getCreatedAt().format(TIMESTAMP_FORMATTER);

        sb.append(String.format("[%s] %s:", timestamp, message.getRole().name()));
        sb.append("\n").append(message.getContent());

        if (message.getRole() == com.example.ragollama.chat.domain.model.MessageRole.ASSISTANT && message.getFinalPrompt() != null && message.getFinalPrompt().contains("<doc")) {
            sb.append("\n[Context: Based on internal knowledge base]");
        }

        return sb.toString();
    }
}
