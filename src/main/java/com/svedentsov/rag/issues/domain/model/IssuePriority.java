package com.svedentsov.rag.issues.domain.model;

/**
 * Приоритеты задач.
 */
public enum IssuePriority {
    /**
     * Критический приоритет - требует немедленного решения.
     */
    CRITICAL(1),

    /**
     * Высокий приоритет - важно, но не критично.
     */
    HIGH(2),

    /**
     * Средний приоритет - стандартная задача.
     */
    MEDIUM(3),

    /**
     * Низкий приоритет - может подождать.
     */
    LOW(4);

    private final int level;

    IssuePriority(int level) {
        this.level = level;
    }

    /**
     * Возвращает числовой уровень приоритета (1 - самый высокий).
     */
    public int getLevel() {
        return level;
    }

    /**
     * Сравнивает приоритеты по уровню.
     *
     * @return отрицательное значение, если этот приоритет выше
     */
    public int compareByPriority(IssuePriority other) {
        return Integer.compare(this.level, other.level);
    }
}
