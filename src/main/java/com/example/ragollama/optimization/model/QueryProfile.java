package com.example.ragollama.optimization.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Семантический профиль пользовательского запроса")
@JsonIgnoreProperties(ignoreUnknown = true)
public record QueryProfile(
        @Schema(description = "Тип запроса, определяющий его основное намерение.")
        QueryType queryType,
        @Schema(description = "Требуемая широта поиска для нахождения релевантной информации.")
        SearchScope searchScope,
        @Schema(description = "Ожидаемый стиль ответа от LLM.")
        AnswerStyle answerStyle
) {
    public enum QueryType { FACTUAL, ANALYTICAL, HOW_TO, CODE_RELATED, CHITCHAT }
    public enum SearchScope { NARROW, BROAD }
    public enum AnswerStyle { CONCISE, DETAILED }
}
