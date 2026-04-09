package com.svedentsov.rag.issues.domain.model;

/**
 * Тип исполнителя задачи.
 * Определяет, кому назначена задача - человеку или AI-агенту.
 */
public enum AssigneeType {
    /**
     * Задача назначена человеку.
     */
    HUMAN,

    /**
     * Задача назначена AI-агенту.
     */
    AGENT,

    /**
     * Задача не назначена (в очереди).
     */
    UNASSIGNED
}
