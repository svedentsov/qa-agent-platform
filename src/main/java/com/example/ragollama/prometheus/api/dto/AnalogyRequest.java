package com.example.ragollama.prometheus.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * DTO для запроса к "Движку Аналогий".
 *
 * @param problemDescription Текстовое описание проблемы.
 */
@Schema(description = "Запрос на поиск решения по аналогии")
public record AnalogyRequest(
        @Schema(description = "Описание проблемы или вопроса на естественном языке", requiredMode = Schema.RequiredMode.REQUIRED,
                example = "Как мне улучшить отказоустойчивость моего веб-сервиса?")
        @NotBlank
        @Size(min = 10, max = 1000)
        String problemDescription
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("problem_description", this.problemDescription));
    }
}
