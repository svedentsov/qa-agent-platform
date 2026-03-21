package com.example.ragollama.tms.domain.testcase.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Результат анализа зависимостей тест-кейса.
 */
@Schema(description = "Результат анализа зависимостей тест-кейса")
@JsonIgnoreProperties(ignoreUnknown = true)
public record TestCaseDependency(
        @Schema(description = "ID тест-кейса")
        String testCaseId,

        @Schema(description = "Зависимости от других тест-кейсов (must run after)")
        List<DependencyInfo> dependsOn,

        @Schema(description = "Тест-кейсы, зависящие от этого (blocked by this)")
        List<DependencyInfo> blocks,

        @Schema(description = "Связанные тест-кейсы (same functionality)")
        List<DependencyInfo> related,

        @Schema(description = "Общие предусловия с другими тестами")
        List<String> sharedPreconditions,

        @Schema(description = "Рекомендуемый порядок выполнения")
        List<String> executionOrder
) {
    public record DependencyInfo(
            @Schema(description = "ID связанного тест-кейса")
            String testCaseId,

            @Schema(description = "Название тест-кейса")
            String title,

            @Schema(description = "Тип зависимости")
            DependencyType type,

            @Schema(description = "Сила зависимости (0-100)")
            int strength,

            @Schema(description = "Обоснование зависимости")
            String reasoning
    ) {
        public enum DependencyType {
            HARD_DEPENDENCY,    // Нельзя запустить без выполнения другого
            SOFT_DEPENDENCY,    // Рекомендуется запустить после
            DATA_DEPENDENCY,    // Зависимость от данных, созданных другим тестом
            STATE_DEPENDENCY,   // Зависимость от состояния системы
            SEQUENTIAL,         // Часть последовательности
            PARALLEL_SAFE       // Можно запускать параллельно
        }
    }
}
