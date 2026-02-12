package com.example.ragollama.agent;

import java.util.Map;

public record AgentResult(
        String agentName,
        Status status,
        String summary,
        Map<String, Object> details
) {
    public enum Status {
        SUCCESS,
        FAILURE
    }

    public Map<String, Object> data() {
        return details;
    }
}
