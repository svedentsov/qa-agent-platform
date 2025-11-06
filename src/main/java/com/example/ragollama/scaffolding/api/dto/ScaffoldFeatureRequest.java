package com.example.ragollama.scaffolding.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * DTO для запроса на генерацию каркаса фичи.
 *
 * @param userStory Пользовательская история на естественном языке.
 */
@Schema(description = "Запрос на генерацию каркаса фичи")
public record ScaffoldFeatureRequest(
        @Schema(description = "User Story, описывающая фичу", requiredMode = Schema.RequiredMode.REQUIRED,
                example = "As an admin, I want to create a new user with a name and an email address.")
        @NotBlank
        @Size(min = 10, max = 1000)
        String userStory
) {
    public AgentContext toAgentContext() {
        // Мы передаем историю как "основной" payload, а также дублируем
        // в поля, которые ожидают специфические агенты.
        // В более сложной системе это мог бы делать сам оркестратор.
        return new AgentContext(Map.of(
                "user_story", this.userStory,
                "api_contract", Map.of(), // Placeholder для зависимостей
                "service_code", "" // Placeholder для зависимостей
        ));
    }
}
