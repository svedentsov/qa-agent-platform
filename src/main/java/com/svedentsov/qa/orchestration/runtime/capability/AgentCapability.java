package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import java.util.List;
import java.util.Map;

/**
 * Описание одной возможности, доступной агентскому runtime.
 *
 * <p>Возможность является контрактом между сервисом каталога, планировщиком и
 * исполнителями. Поле {@code metadata} остается JSON-подобной структурой для
 * внешних contract hints, но при создании глубоко копируется в immutable
 * map/list, чтобы runtime не зависел от последующих изменений исходного
 * объекта.</p>
 */
public record AgentCapability(
        String name,
        AgentCapabilityType type,
        String description,
        CapabilityProfile profile,
        boolean coreVisible,
        boolean deferrable,
        boolean requiresApproval,
        CapabilityAvailability availability,
        Map<String, Object> metadata,
        List<String> tags
) {

    public AgentCapability {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Нужно указать имя возможности");
        }
        name = name.trim();
        type = type == null ? AgentCapabilityType.RUNTIME_ACTION : type;
        description = description == null ? "" : description.trim();
        profile = profile == null ? CapabilityProfile.AGENT : profile;
        availability = availability == null ? CapabilityAvailability.available() : availability;
        metadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata);
        tags = List.copyOf(tags == null ? List.of() : tags);
    }
}
