package com.example.ragollama.optimization.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

@Schema(description = "Один узел в графе рабочего процесса (DAG)")
public record WorkflowNode(
        String id,
        String agentName,
        Map<String, Object> arguments,
        List<String> dependencies
) implements Serializable {
}
