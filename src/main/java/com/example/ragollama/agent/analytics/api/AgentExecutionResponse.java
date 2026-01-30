package com.example.ragollama.agent.analytics.api;

import com.example.ragollama.agent.AgentResult;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.util.Map;

@Getter
@Builder
@Schema(description = "Стандартизированный ответ от одного выполненного агента")
public class AgentExecutionResponse {
    private final String agentName;
    private final AgentResult.Status status;
    private final String summary;
    private final Map<String, Object> details;
}
