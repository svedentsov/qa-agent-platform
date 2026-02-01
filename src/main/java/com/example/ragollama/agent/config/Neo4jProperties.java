package com.example.ragollama.agent.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.integrations.neo4j")
public record Neo4jProperties(
        @NotBlank String uri,
        @NotBlank String username,
        @NotBlank String password
) {
}
