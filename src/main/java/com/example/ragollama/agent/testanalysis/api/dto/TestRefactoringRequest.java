package com.example.ragollama.agent.testanalysis.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.Length;

import java.util.Map;

@Schema(description = "DTO для запроса на рефакторинг автотеста")
public record TestRefactoringRequest(
        @Schema(description = "Исходный код Java-теста для анализа и рефакторинга", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "Код теста не может быть пустым")
        @Length(min = 50, message = "Код теста слишком короткий для анализа")
        String testCode
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("testCode", this.testCode));
    }
}
