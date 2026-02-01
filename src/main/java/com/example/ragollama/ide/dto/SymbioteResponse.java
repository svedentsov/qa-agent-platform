package com.example.ragollama.ide.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = SymbioteResponse.ViolationResponse.class, name = "VIOLATION"),
        @JsonSubTypes.Type(value = SymbioteResponse.TestSuggestionResponse.class, name = "TEST_SUGGESTION")})
@Schema(description = "Полиморфный ответ от IDE-Симбиота")
public sealed interface SymbioteResponse {

    String type();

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
