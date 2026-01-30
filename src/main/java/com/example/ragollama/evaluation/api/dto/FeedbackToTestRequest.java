package com.example.ragollama.evaluation.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.Map;
import java.util.UUID;

@Schema(description = "DTO для запроса на создание теста из фидбэка")
public record FeedbackToTestRequest(
        @Schema(description = "ID записи об обратной связи", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        UUID feedbackId
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("feedbackId", this.feedbackId));
    }
}
