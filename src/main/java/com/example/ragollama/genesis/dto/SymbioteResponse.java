package com.example.ragollama.genesis.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Базовый запечатанный (sealed) интерфейс для всех ответов от IDE-Симбиота.
 * Использует стандартные аннотации Jackson для полиморфной десериализации,
 * что позволяет передавать разнотипные события через один WebSocket-канал.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = SymbioteResponse.ViolationResponse.class, name = "VIOLATION"),
        @JsonSubTypes.Type(value = SymbioteResponse.TestSuggestionResponse.class, name = "TEST_SUGGESTION")
})
@Schema(description = "Полиморфный ответ от IDE-Симбиота")
public sealed interface SymbioteResponse {

    /**
     * Возвращает тип ответа для десериализации на клиенте.
     *
     * @return строковый тип ответа.
     */
    String type();

    /**
     * DTO для ответа, содержащего информацию об архитектурном нарушении.
     *
     * @param violation   Описание конкретного нарушения.
     * @param principle   Нарушенный архитектурный принцип.
     * @param explanation Объяснение важности принципа, сгенерированное AI.
     * @param suggestion  Предлагаемый исправленный фрагмент кода.
     * @param codeDiff    Машиночитаемый diff-патч для автоматического применения.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Ответ с информацией об архитектурном нарушении")
    record ViolationResponse(
            String violation,
            String principle,
            String explanation,
            String suggestion,
            String codeDiff
    ) implements SymbioteResponse {
        @Override
        public String type() {
            return "VIOLATION";
        }
    }

    /**
     * DTO для ответа, содержащего предложение по генерации нового тестового сценария.
     *
     * @param basedOnConcept      Концепт из кода, на основе которого сгенерировано предложение.
     * @param scenarioTitle       Предлагаемый заголовок для тест-кейса.
     * @param scenarioDescription Предлагаемое описание (например, в формате Gherkin).
     */
    @Schema(description = "Ответ с предложением нового тестового сценария")
    record TestSuggestionResponse(
            String basedOnConcept,
            String scenarioTitle,
            String scenarioDescription
    ) implements SymbioteResponse {
        @Override
        public String type() {
            return "TEST_SUGGESTION";
        }
    }
}
