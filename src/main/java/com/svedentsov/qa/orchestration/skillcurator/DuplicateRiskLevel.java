package com.svedentsov.qa.orchestration.skillcurator;

/**
 * Уровень сходства кандидата с уже существующими навыками.
 */
public enum DuplicateRiskLevel {
    NONE,
    THEMATIC,
    NEAR,
    EXACT
}
