package com.example.ragollama.agent.ux.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

@Schema(description = "Одна команда, сгенерированная AI-агентом")
@JsonIgnoreProperties(ignoreUnknown = true)
public record AgentCommand(
        String command,
        Map<String, Object> arguments,
        String thought
) {
}
