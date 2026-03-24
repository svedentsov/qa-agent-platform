package com.svedentsov.rag.agent.testanalysis.api.dto;

import com.svedentsov.rag.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.Length;

import java.util.Map;

@Schema(description = "DTO для запроса на синтез E2E-теста")
public record E2eFlowSynthesizerRequest(
        @Schema(description = "Описание пользовательского сценария", requiredMode = Schema.RequiredMode.REQUIRED, example = "Пользователь регистрируется, входит в систему, добавляет товар в корзину и оформляет заказ.")
        @NotBlank @Length(min = 20)
        String userStory
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("userStory", this.userStory));
    }
}
