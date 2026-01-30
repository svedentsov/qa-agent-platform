package com.example.ragollama.shared.config.properties;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.executors")
public record ExecutorProperties(
        @NotNull TaskExecutor application,
        @NotNull TaskExecutor llm,
        @NotNull TaskExecutor database,
        @NotNull TaskExecutor indexing
) {
    @Validated
    public record TaskExecutor(
            @NotNull Integer corePoolSize,
            @NotNull Integer maxPoolSize,
            @NotNull Integer queueCapacity,
            @NotBlank String threadNamePrefix
    ) {
    }
}
