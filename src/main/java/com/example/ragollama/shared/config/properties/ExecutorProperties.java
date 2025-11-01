package com.example.ragollama.shared.config.properties;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Типобезопасная конфигурация для пулов потоков.
 */
@Validated
@ConfigurationProperties(prefix = "app.executors")
@Getter
@Setter
public class ExecutorProperties {

    @NotNull
    private TaskExecutor application;

    @NotNull
    private TaskExecutor llm;

    @NotNull
    private TaskExecutor database;

    /**
     * Настройки для одного пула асинхронных задач.
     */
    @Validated
    @Getter
    @Setter
    public static class TaskExecutor {
        @NotNull
        private Integer corePoolSize;
        @NotNull
        private Integer maxPoolSize;
        @NotNull
        private Integer queueCapacity;
        @NotBlank
        private String threadNamePrefix;
    }
}
