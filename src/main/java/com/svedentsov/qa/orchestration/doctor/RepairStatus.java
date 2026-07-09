package com.svedentsov.qa.orchestration.doctor;

/**
 * Перечисляет допустимые значения Repair Status для контура диагностики Agent Doctor.
 */
public enum RepairStatus {
    PROPOSED,
    APPROVED,
    REJECTED,
    APPLIED,
    BLOCKED
}
