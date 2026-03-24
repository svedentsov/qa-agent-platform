package com.svedentsov.rag.agent.analytics.api.dto;

import com.svedentsov.rag.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

import java.util.Map;

@Schema(description = "DTO для запроса на экономическую оценку техдолга")
public record EconomicImpactRequest(
        @Schema(description = "Полный путь к файлу для анализа", requiredMode = Schema.RequiredMode.REQUIRED, example = "src/main/java/com/svedentsov/rag/qaagent/impl/UserService.java")
        @NotBlank
        String filePath,

        @Schema(description = "Git-ссылка, в которой находится файл", requiredMode = Schema.RequiredMode.REQUIRED, defaultValue = "main")
        @NotBlank
        String ref
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("filePath", filePath, "ref", ref));
    }
}
