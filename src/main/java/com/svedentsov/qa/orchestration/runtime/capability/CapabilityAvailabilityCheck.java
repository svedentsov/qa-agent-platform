package com.svedentsov.qa.orchestration.runtime.capability;

/**
 * Расширяемая проверка доступности возможности для интеграций, профилей и областей доступа.
 */
@FunctionalInterface
public interface CapabilityAvailabilityCheck {

    CapabilityAvailability check(CapabilityAvailabilityRequest request);
}
