package com.example.ragollama.tms.agent.support.dto;

import com.example.ragollama.tms.agent.support.ChatIntent;
import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Ответ чат-агента.
 */
@Data
public class ChatResponse {
    private String userMessage;
    private ChatIntent intent;
    private String answer;
    private List<ChatAction> actions;
    private List<String> suggestions;
    private String language;
    private OffsetDateTime timestamp;
}