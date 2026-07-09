package com.svedentsov.qa.orchestration.doctor;

/**
 * Перечисляет допустимые значения Diagnosis Status для контура диагностики Agent Doctor.
 */
public enum DiagnosisStatus {
    OPEN,
    REVIEW_REQUIRED,
    REPAIR_APPROVED,
    REPAIR_APPLIED,
    VERIFYING,
    RESOLVED,
    PARTIALLY_RESOLVED,
    REGRESSED,
    DISMISSED
}
