package com.example.ragollama.agent.datageneration.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Запрос на генерацию тестовых данных для RAG-систем.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Запрос на генерацию тестовых данных для RAG-систем")
public class RagTestDataRequest {

    @Schema(description = "Тип генерации", 
            allowableValues = {"ambiguous_intent", "multi_turn", "noisy", "out_of_domain", "contradictory"},
            example = "ambiguous_intent")
    private String generationType;

    @Schema(description = "Домен для генерации", example = "e-commerce")
    private String domain;

    @Schema(description = "Количество сценариев для генерации", example = "10")
    private Integer count;

    @Schema(description = "Язык генерации", example = "ru", defaultValue = "ru")
    private String language;

    @Schema(description = "Темы в knowledge base (для out_of_domain генерации)")
    private List<String> knowledgeBaseTopics;

    @Schema(description = "Контекст диалога (для multi_turn генерации)")
    private Map<String, Object> conversationContext;

    @Schema(description = "Уровень шума (для noisy генерации)", 
            allowableValues = {"LOW", "MEDIUM", "HIGH"},
            defaultValue = "MEDIUM")
    private String noiseLevel;

    @Schema(description = "Количество шагов в диалоге (для multi_turn генерации)", 
            defaultValue = "3")
    private Integer turnsCount;

    @Schema(description = "Минимальный уровень сложности (1-5)", defaultValue = "1")
    private Integer minDifficulty;

    @Schema(description = "Максимальный уровень сложности (1-5)", defaultValue = "5")
    private Integer maxDifficulty;

    @Schema(description = "Теги для фильтрации")
    private List<String> tags;

    @Schema(description = "Seed для воспроизводимости")
    private Long seed;
}