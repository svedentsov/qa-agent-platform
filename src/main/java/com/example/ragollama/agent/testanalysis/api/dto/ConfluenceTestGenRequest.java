package com.example.ragollama.agent.testanalysis.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

import java.util.Map;

@Schema(description = "DTO для генерации тестов на основе страницы Confluence")
public record ConfluenceTestGenRequest(
        @Schema(description = "ID страницы в Confluence", requiredMode = Schema.RequiredMode.REQUIRED, example = "123456789")
        @NotBlank
        String pageId
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("pageId", pageId));
    }
}
