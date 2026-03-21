package com.example.ragollama.tms.agent.support.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Ответ AI-ассистента.
 */
@Data
public class AssistantResponse {
    private String question;
    private String answer;
    private String language;
    private List<String> suggestions;
    private List<String> relatedTopics;
    private OffsetDateTime timestamp;
}