package com.example.ragollama.agent.analytics.api;

import com.example.ragollama.agent.AgentResult;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

@Component
public class AgentResultMapper {
    public List<AgentExecutionResponse> toDto(List<AgentResult> results) {
        return results.stream()
                .map(this::toDto)
                .collect(Collectors.toList());
    }
    public AgentExecutionResponse toDto(AgentResult result) {
        return AgentExecutionResponse.builder()
                .agentName(result.agentName())
                .status(result.status())
                .summary(result.summary())
                .details(result.details())
                .build();
    }
}
