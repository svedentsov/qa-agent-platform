package com.svedentsov.qa.orchestration.runtime.planning;

public record AgentRuntimePlannerModelResponse(String text, long promptTokens, long completionTokens) {
    public AgentRuntimePlannerModelResponse {
        text = text == null ? "" : text;
        promptTokens = Math.max(0, promptTokens);
        completionTokens = Math.max(0, completionTokens);
    }
}
