package com.svedentsov.rag.agent.ux.api.dto;

import com.svedentsov.rag.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.Length;

import java.util.Map;

@Schema(description = "DTO для запроса на оценку UX по эвристикам")
public record UxHeuristicsRequest(
        @Schema(description = "HTML-код страницы для анализа", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Length(min = 50)
        String htmlContent
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("htmlContent", this.htmlContent));
    }
}
