package com.svedentsov.qa.orchestration.memory;

/**
 * Перечисляет допустимые значения Experience Status для контура памяти опыта агентов.
 */
public enum ExperienceStatus {
    DRAFT,
    REVIEW_REQUIRED,
    ACTIVE,
    STALE,
    CONTRADICTED,
    ARCHIVED,
    REJECTED
}
