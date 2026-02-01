package com.example.ragollama.agent.orchestration.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

@Schema(description = "Универсальное представление вычислительного графа (DAG)")
public record ComputableGraph(
        List<Node> nodes
) implements Serializable {
    @Schema(description = "Один узел в графе рабочего процесса (DAG)")
    public record Node(
            String id,
            String agentName,
            Map<String, Object> arguments,
            List<String> dependencies
    ) implements Serializable {
    }
}
