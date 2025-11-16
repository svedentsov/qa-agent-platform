package com.example.ragollama.shared.config.properties;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Типобезопасная и неизменяемая конфигурация для пулов потоков.
 * <p>
 * Преобразован в record для обеспечения immutability и уменьшения boilerplate-кода.
 * Добавлена новая секция для управления пулом потоков, выделенным под задачи
 * индексации и краулинга.
 *
 * @param application Пул потоков для общих асинхронных задач приложения.
 * @param llm         Выделенный пул потоков для блокирующих I/O-операций с LLM.
 * @param database    Выделенный пул потоков для блокирующих I/O-операций с JDBC.
 * @param indexing    Выделенный пул потоков для ресурсоемких фоновых задач индексации.
 */
@Validated
@ConfigurationProperties(prefix = "app.executors")
public record ExecutorProperties(
        @NotNull TaskExecutor application,
        @NotNull TaskExecutor llm,
        @NotNull TaskExecutor database,
        @NotNull TaskExecutor indexing
) {
    /**
     * Настройки для одного пула асинхронных задач.
     *
     * @param corePoolSize     Базовое количество потоков в пуле.
     * @param maxPoolSize      Максимальное количество потоков в пуле.
     * @param queueCapacity    Размер очереди для задач, ожидающих выполнения.
     * @param threadNamePrefix Префикс для имен потоков в этом пуле для удобства отладки.
     */
    @Validated
    public record TaskExecutor(
            @NotNull Integer corePoolSize,
            @NotNull Integer maxPoolSize,
            @NotNull Integer queueCapacity,
            @NotBlank String threadNamePrefix
    ) {
    }
}
