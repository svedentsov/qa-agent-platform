package com.svedentsov.rag.agent.dynamic;

import java.io.Serializable;
import java.util.Map;

public record PlanStep(
        String agentName,
        Map<String, Object> arguments
) implements Serializable {
}
