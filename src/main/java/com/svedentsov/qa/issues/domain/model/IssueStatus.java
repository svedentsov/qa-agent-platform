package com.svedentsov.qa.issues.domain.model;

/**
 * Статусы задач в системе.
 */
public enum IssueStatus {
    /**
     * Новая задача, ещё не взята в работу.
     */
    OPEN,

    /**
     * Задача в работе.
     */
    IN_PROGRESS,

    /**
     * Задача на ревью/проверке.
     */
    IN_REVIEW,

    /**
     * Задача выполнена, ожидает подтверждения.
     */
    RESOLVED,

    /**
     * Задача закрыта.
     */
    CLOSED,
    BLOCKED,
    REJECTED,

    /**
     * Задача отложена.
     */
    DEFERRED,

    /**
     * Задача отменена.
     */
    CANCELLED,

    /**
     * Задача архивирована.
     */
    ARCHIVED
}
