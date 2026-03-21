package com.example.ragollama.tms.domain.testcase.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Результат умного тегирования тест-кейса.
 */
@Schema(description = "Результат умного тегирования тест-кейса")
@JsonIgnoreProperties(ignoreUnknown = true)
public record SmartTagsResult(
        @Schema(description = "ID тест-кейса")
        String testCaseId,

        @Schema(description = "Рекомендуемые теги")
        List<TagSuggestion> suggestedTags,

        @Schema(description = "Теги, которые следует удалить (устаревшие/неактуальные)")
        List<String> tagsToRemove,

        @Schema(description = "Текущие теги тест-кейса")
        List<String> currentTags,

        @Schema(description = "Категории, к которым относится тест")
        List<String> categories,

        @Schema(description = "Общее количество тегов")
        int totalTags
) {
    public record TagSuggestion(
            @Schema(description = "Название тега")
            String tag,

            @Schema(description = "Уверенность в теге (0-100)")
            int confidence,

            @Schema(description = "Категория тега")
            TagCategory category,

            @Schema(description = "Обоснование")
            String reasoning
    ) {
        public enum TagCategory {
            FUNCTIONAL,     // Функциональная область (auth, payment, etc.)
            COMPONENT,      // Компонент системы (api, ui, database)
            TEST_TYPE,      // Тип теста (positive, negative, e2e)
            PRIORITY,       // Приоритет (critical, high, low)
            REGRESSION,     // Регрессионное тестирование
            SMOKE,          // Смоук-тест
            PLATFORM,       // Платформа (web, mobile, desktop)
            DATA,           // Работа с данными
            SECURITY,       // Безопасность
            PERFORMANCE,    // Производительность
            CUSTOM          // Пользовательский тег
        }
    }
}
