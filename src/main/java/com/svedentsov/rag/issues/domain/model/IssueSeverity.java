package com.svedentsov.rag.issues.domain.model;

/**
 * Серьёзность (severity) задач, особенно для багов.
 */
public enum IssueSeverity {
    /**
     * Блокирующая - система неработоспособна.
     */
    BLOCKER(1),

    /**
     * Критическая - основная функциональность недоступна.
     */
    CRITICAL(2),

    /**
     * Значительная - важная функция работает некорректно.
     */
    MAJOR(3),

    /**
     * Незначительная - мелкая проблема.
     */
    MINOR(4),

    /**
     * Тривиальная - косметическая проблема.
     */
    TRIVIAL(5);

    private final int level;

    IssueSeverity(int level) {
        this.level = level;
    }

    /**
     * Возвращает числовой уровень серьёзности (1 - самый высокий).
     */
    public int getLevel() {
        return level;
    }
}
