package com.svedentsov.qa.orchestration.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Хранит компактный набор данных Prompt Usage DTO, передаваемый внутри контура DTO универсального orchestration API.
 */
@Schema(description = "Метаданные пользовательского промпта, примененного к сообщению чата")
public record PromptUsageDto(
        @Schema(description = "Идентификатор пользовательского промпта")
        @NotNull
        UUID promptId,

        @Schema(description = "Название промпта на момент использования")
        @Size(max = 255)
        String promptName,

        @Schema(description = "Значения переменных, использованные для рендера промпта")
        Map<String, Object> variables,

        @Schema(description = "Клиентский хэш отрендеренного содержимого промпта")
        @Size(max = 128)
        String renderedContentHash,

        @Schema(description = "Способ применения промпта в черновике чата: вставить, заменить или сразу отправить")
        @Size(max = 32)
        String insertMode
) {
    public PromptUsageDto {
        variables = immutableVariables(variables);
    }

    private static Map<String, Object> immutableVariables(Map<String, Object> values) {
        if (values == null) {
            return null;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        values.forEach((key, value) -> snapshot.put(key, immutableJsonValue(value)));
        return Collections.unmodifiableMap(snapshot);
    }

    private static Object immutableJsonValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> snapshot = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> snapshot.put(key, immutableJsonValue(nestedValue)));
            return Collections.unmodifiableMap(snapshot);
        }
        if (value instanceof List<?> list) {
            List<Object> snapshot = new ArrayList<>(list.size());
            for (Object item : list) {
                snapshot.add(immutableJsonValue(item));
            }
            return Collections.unmodifiableList(snapshot);
        }
        return value;
    }
}
