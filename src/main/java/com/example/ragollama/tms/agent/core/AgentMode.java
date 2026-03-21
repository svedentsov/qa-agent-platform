package com.example.ragollama.tms.agent.core;

import com.example.ragollama.tms.agent.execution.ExecutionMode;

/**
 * Режимы работы агента.
 * Дублирует ExecutionMode для использования на уровне конфигурации агента.
 */
public enum AgentMode {
    SINGLE,
    COMBINED,
    AUTO,
    SEQUENTIAL,
    ADAPTIVE,
    BATCH;

    /**
     * Преобразует в ExecutionMode для использования в стратегиях выполнения.
     */
    public ExecutionMode toExecutionMode() {
        return ExecutionMode.valueOf(this.name());
    }

    /**
     * Создаёт из ExecutionMode.
     */
    public static AgentMode fromExecutionMode(ExecutionMode mode) {
        if (mode == null) {
            return ADAPTIVE;
        }
        return valueOf(mode.name());
    }
}
