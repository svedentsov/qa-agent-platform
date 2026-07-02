package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import java.util.Map;

/**
 * Контекст проверки доступности одной возможности.
 *
 * <p>Запрос переносит имя возможности, профиль, изоляционный контур и дополнительные
 * метаданные без привязки к конкретному исполнителю.</p>
 */
public record CapabilityAvailabilityRequest(
        String capabilityName,
        CapabilityProfile capabilityProfile,
        AgentRuntimeIsolationEnvelope isolationEnvelope,
        Map<String, Object> context
) {

    public CapabilityAvailabilityRequest {
        if (capabilityName == null || capabilityName.isBlank()) {
            throw new IllegalArgumentException("Нужно указать имя возможности");
        }
        capabilityName = capabilityName.trim();
        capabilityProfile = capabilityProfile == null ? CapabilityProfile.CHAT : capabilityProfile;
        context = AgentRuntimeImmutableMaps.copyNestedNullableValues(context);
    }
}
