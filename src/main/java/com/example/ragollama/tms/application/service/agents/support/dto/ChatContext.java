package com.example.ragollama.tms.application.service.agents.support.dto;

import com.example.ragollama.tms.application.service.agents.support.ChatIntent;
import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Контекст чат-сообщения.
 * Содержит всю информацию для обработки сообщения пользователя.
 */
@Data
public class ChatContext {
    private ChatIntent intent;
    private UUID projectId;
    private OffsetDateTime timestamp;
    private List<String> searchKeywords;
    private List<Map<String, Object>> testCases;
    private Map<String, Long> statusCounts;
    private Map<String, Object> statistics;
    private Map<String, Object> updateContext;
    private Map<String, Object> deleteContext;
    private List<Map<String, Object>> duplicates;
    private Map<String, Object> coverage;
    private Map<String, Object> summary;
    private Map<String, Long> priorityCounts;
    private Map<String, Long> tagCounts;
}