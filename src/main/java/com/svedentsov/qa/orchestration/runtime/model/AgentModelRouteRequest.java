package com.svedentsov.qa.orchestration.runtime.model;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.shared.llm.ModelCapability;

/**
 * Запрос на выбор модели для одной runtime-операции.
 *
 * <p>DTO отделяет цель маршрутизации и тип возможности от пользовательского промпта: маршрутизатор получает
 * только метаданные, запрошенную модель или возможность и грубую оценку размера входа.</p>
 */
public record AgentModelRouteRequest(
        AgentModelRoutePurpose purpose,
        AgentCapabilityType capabilityType,
        String target,
        ModelCapability requestedCapability,
        String requestedModelName,
        Integer estimatedInputTokens,
        boolean latencySensitive
) {
}
