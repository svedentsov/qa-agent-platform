package com.svedentsov.qa.orchestration.runtime.capability;

/**
 * Управляемые состояния доступности возможности для каталога и диагностики интерфейса.
 */
public enum CapabilityAvailabilityStatus {
    AVAILABLE,
    UNAVAILABLE,
    REQUIRES_CONFIGURATION,
    FORBIDDEN
}
