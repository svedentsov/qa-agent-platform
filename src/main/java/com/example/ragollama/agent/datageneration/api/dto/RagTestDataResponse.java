package com.example.ragollama.agent.datageneration.api.dto;

import com.example.ragollama.agent.datageneration.domain.RagTestDataGeneratorAgent.RagTestScenario;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Ответ на запрос генерации тестовых данных для RAG-систем.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Ответ сгенерированными тестовыми данными для RAG-систем")
public class RagTestDataResponse {

    @Schema(description = "Успешность генерации")
    private boolean success;

    @Schema(description = "Сгенерированные сценарии")
    private List<RagTestScenario> scenarios;

    @Schema(description = "Тип генерации")
    private String generationType;

    @Schema(description = "Домен")
    private String domain;

    @Schema(description = "Общее количество сгенерированных сценариев")
    private int totalCount;

    @Schema(description = "Сообщение о результате")
    private String message;

    @Schema(description = "Ошибка (если есть)")
    private String error;

    @Schema(description = "Время генерации в мс")
    private Long generationTimeMs;

    @Schema(description = "ID запроса для отслеживания")
    private String requestId;
}