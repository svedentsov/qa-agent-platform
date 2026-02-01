package com.example.ragollama.agent.knowledgegaps.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Одна тема (кластер) пробелов в знаниях")
@JsonIgnoreProperties(ignoreUnknown = true)
public record KnowledgeGapTheme(
        String theme,
        int frequency,
        String userNeed,
        String suggestedArticleTitle
) {
}
