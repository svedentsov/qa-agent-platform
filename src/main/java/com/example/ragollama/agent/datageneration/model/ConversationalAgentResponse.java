package com.example.ragollama.agent.datageneration.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Ответ конверсационного агента для генерации тестовых данных.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConversationalAgentResponse {

    /**
     * Тип действия, определённый агентом.
     */
    private ConversationAction action;

    /**
     * Понимание запроса пользователя.
     */
    private String understanding;

    /**
     * Уточняющие вопросы (если нужны).
     */
    private List<ClarifyingQuestion> clarifyingQuestions;

    /**
     * Предлагаемая схема данных.
     */
    private ConversationalDataSession.DataSchema proposedSchema;

    /**
     * Превью данных (3-5 записей).
     */
    private List<Map<String, Object>> dataPreview;

    /**
     * Параметры генерации.
     */
    private Map<String, Object> generationParameters;

    /**
     * Сообщение пользователю.
     */
    private String message;

    /**
     * Готовность к генерации.
     */
    private Boolean readyForGeneration;

    /**
     * Ошибка (если есть).
     */
    private String error;

    /**
     * Типы действий в диалоге.
     */
    @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING)
    public enum ConversationAction {
        @com.fasterxml.jackson.annotation.JsonProperty("INITIAL_REQUEST")
        INITIAL_REQUEST,

        @com.fasterxml.jackson.annotation.JsonProperty("CLARIFICATION")
        @com.fasterxml.jackson.annotation.JsonAlias({"CLARIFY"})
        CLARIFICATION,

        @com.fasterxml.jackson.annotation.JsonProperty("MODIFICATION")
        @com.fasterxml.jackson.annotation.JsonAlias({"MODIFY"})
        MODIFICATION,

        @com.fasterxml.jackson.annotation.JsonProperty("GENERATION")
        @com.fasterxml.jackson.annotation.JsonAlias({"GENERATE"})
        GENERATION,

        @com.fasterxml.jackson.annotation.JsonProperty("EXPORT")
        EXPORT,

        @com.fasterxml.jackson.annotation.JsonProperty("ERROR")
        ERROR
    }

    /**
     * Уточняющий вопрос.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ClarifyingQuestion {
        private String id;
        private String question;
        private String type;
        private List<String> options;
        private Boolean required;
        private String field;
    }
}
