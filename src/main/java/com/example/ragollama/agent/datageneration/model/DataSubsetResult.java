package com.example.ragollama.agent.datageneration.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

@Schema(description = "Результат работы агента по созданию подмножества данных")
@JsonIgnoreProperties(ignoreUnknown = true)
public record DataSubsetResult(
        @Schema(description = "SQL-запрос, сгенерированный AI для выборки данных")
        String generatedSql,
        @Schema(description = "Количество выбранных строк")
        int rowsSelected,
        @Schema(description = "Количество возвращенных строк (может быть меньше из-за лимита)")
        int rowsReturned,
        @Schema(description = "Подмножество данных с замаскированными PII")
        List<Map<String, Object>> maskedData
) {
}
