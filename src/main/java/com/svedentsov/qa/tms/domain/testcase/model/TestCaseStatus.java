package com.svedentsov.qa.tms.domain.testcase.model;

/**
 * Статус тест-кейса.
 */
public enum TestCaseStatus {
    DRAFT,
    DETAILING,
    EDITING,
    PENDING_APPROVAL,
    APPROVED,
    ACTIVE,
    ARCHIVED
}