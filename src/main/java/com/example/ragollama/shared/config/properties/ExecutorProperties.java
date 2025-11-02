package com.example.ragollama.shared.config.properties;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Типобезопасная конфигурация для пулов потоков.
 * <p>Добавлена новая секция для управления пулом потоков,
 * выделенным под задачи индексации и краулинга.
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
     * Пул потоков для ресурсоемких фоновых задач, таких как индексация
     * и краулинг, чтобы не блокировать основной пул.
     */
    @NotNull
    private TaskExecutor indexing;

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
