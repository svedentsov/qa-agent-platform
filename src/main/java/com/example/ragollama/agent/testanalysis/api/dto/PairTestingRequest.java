package com.example.ragollama.agent.testanalysis.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.Length;

import java.util.Map;

@Schema(description = "DTO для запроса на запуск парного тестирования")
public record PairTestingRequest(
        @Schema(description = "Описание требований для генерации тестов", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Length(min = 20)
        String requirementsText
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("requirementsText", this.requirementsText));
    }
}
