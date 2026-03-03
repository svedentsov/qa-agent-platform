package com.example.ragollama.agent.datageneration.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Сессия конверсационной генерации тестовых данных.
 * Хранит состояние диалога и промежуточные результаты генерации.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConversationalDataSession {

    /**
     * Уникальный идентификатор сессии.
     */
    private UUID sessionId;

    /**
     * ID пользователя, создавшего сессию.
     */
    private Long userId;

    /**
     * ID проекта (опционально).
     */
    private UUID projectId;

    /**
     * Время создания сессии.
     */
    private Instant createdAt;

    /**
     * Время последней активности.
     */
    private Instant lastActivityAt;

    /**
     * Статус сессии.
     */
    private SessionStatus status;

    /**
     * История сообщений диалога.
     */
    @Builder.Default
    private List<ChatMessage> messages = new ArrayList<>();

    /**
     * Текущая схема данных.
     */
    private DataSchema proposedSchema;

    /**
     * Параметры генерации.
     */
    @Builder.Default
    private Map<String, Object> generationParameters = new HashMap<>();

    /**
     * Превью сгенерированных данных.
     */
    private List<Map<String, Object>> dataPreview;

    /**
     * Полный набор сгенерированных данных (после генерации).
     */
    private List<Map<String, Object>> generatedData;

    /**
     * Количество сгенерированных записей.
     */
    private Integer generatedCount;

    /**
     * Связанные тест-кейсы.
     */
    @Builder.Default
    private List<UUID> linkedTestCaseIds = new ArrayList<>();

    /**
     * Метаданные сессии.
     */
    @Builder.Default
    private Map<String, Object> metadata = new HashMap<>();

    /**
     * Статус сессии генерации.
     */
    public enum SessionStatus {
        ACTIVE,
        GENERATING,
        COMPLETED,
        EXPORTED,
        EXPIRED
    }

    /**
     * Сообщение в чате.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ChatMessage {
        private String role; // "user" или "assistant"
        private String content;
        private Instant timestamp;
        private Map<String, Object> metadata;
    }

    /**
     * Схема данных.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DataSchema {
        private String name;
        private List<FieldDefinition> fields;
        private String description;
        private Map<String, Object> constraints;
    }

    /**
     * Определение поля.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FieldDefinition {
        private String name;
        private String type;
        private String constraints;
        private Object sample;
        private Boolean required;
        private Object defaultValue;
    }

    /**
     * Добавляет сообщение в историю.
     */
    public void addMessage(String role, String content) {
        if (messages == null) {
            messages = new ArrayList<>();
        }
        messages.add(ChatMessage.builder()
                .role(role)
                .content(content)
                .timestamp(Instant.now())
                .build());
        this.lastActivityAt = Instant.now();
    }

    /**
     * Обновляет параметры генерации.
     */
    public void updateParameters(Map<String, Object> newParams) {
        if (generationParameters == null) {
            generationParameters = new HashMap<>();
        }
        generationParameters.putAll(newParams);
        this.lastActivityAt = Instant.now();
    }

    /**
     * Проверяет, готова ли сессия к генерации.
     */
    public boolean isReadyForGeneration() {
        return proposedSchema != null 
                && proposedSchema.getFields() != null 
                && !proposedSchema.getFields().isEmpty()
                && generationParameters.containsKey("recordCount");
    }
}