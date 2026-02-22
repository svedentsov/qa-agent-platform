package com.example.ragollama.agent.metrics.model;

/**
 * Уровень зрелости DORA.
 */
public enum DoraMaturityLevel {
    
    /**
     * Низкий уровень.
     * Редкие развёртывания, длительный lead time, высокое MTTR.
     */
    LOW("Низкий", 0, 49),
    
    /**
     * Средний уровень.
     * Ежемесячные развёртывания, lead time от недели до месяца.
     */
    MEDIUM("Средний", 50, 69),
    
    /**
     * Высокий уровень.
     * Еженедельные развёртывания, lead time от дня до недели.
     */
    HIGH("Высокий", 70, 89),
    
    /**
     * Элитный уровень.
     * Ежедневные развёртывания, lead time меньше дня.
     */
    ELITE("Элитный", 90, 100);

    private final String displayName;
    private final int minScore;
    private final int maxScore;

    DoraMaturityLevel(String displayName, int minScore, int maxScore) {
        this.displayName = displayName;
        this.minScore = minScore;
        this.maxScore = maxScore;
    }

    public String getDisplayName() {
        return displayName;
    }

    public int getMinScore() {
        return minScore;
    }

    public int getMaxScore() {
        return maxScore;
    }
}