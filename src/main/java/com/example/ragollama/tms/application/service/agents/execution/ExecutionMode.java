package com.example.ragollama.tms.application.service.agents.execution;

/**
 * Режимы выполнения агента.
 */
public enum ExecutionMode {
    /**
     * Выполнение одного указанного skill.
     */
    SINGLE,

    /**
     * Параллельное выполнение нескольких skills.
     */
    COMBINED,

    /**
     * Автоматический выбор skills на основе контекста.
     */
    AUTO,

    /**
     * Последовательное выполнение с передачей контекста.
     */
    SEQUENTIAL,

    /**
     * Адаптивный режим - агент сам определяет стратегию.
     */
    ADAPTIVE
}