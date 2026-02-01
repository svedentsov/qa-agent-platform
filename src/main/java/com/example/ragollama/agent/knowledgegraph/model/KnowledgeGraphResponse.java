package com.example.ragollama.agent.knowledgegraph.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Ответ от Агрегатора Знаний")
@JsonIgnoreProperties(ignoreUnknown = true)
public record KnowledgeGraphResponse(
        @Schema(description = "Ответ на естественном языке")
        String naturalLanguageResponse,
        @Schema(description = "Сгенерированный Cypher-запрос")
        String cypherQuery,
        @Schema(description = "Сырой результат из графовой БД")
        Object rawGraphResult
) {
}
