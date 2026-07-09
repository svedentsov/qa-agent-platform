package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Описывает вложенный компонент Agent Task Workspace Route Snapshot Mapper, используемый в контуре рабочих областей agent runtime.
 */
@Component
public class AgentTaskWorkspaceRouteSnapshotMapper {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public AgentTaskWorkspaceRouteSnapshotMapper() {
        this(new ObjectMapper().findAndRegisterModules());
    }

    @Autowired
    public AgentTaskWorkspaceRouteSnapshotMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules()
                : objectMapper.copy().findAndRegisterModules();
    }

    public AgentTaskWorkspaceRoute fromJson(String value) {
        if (!hasText(value)) {
            return null;
        }
        try {
            return objectMapper.readValue(value, AgentTaskWorkspaceRoute.class);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Failed to restore workspace route snapshot", error);
        }
    }

    public String toJson(AgentTaskWorkspaceRoute route) {
        try {
            return objectMapper.writeValueAsString(route);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Failed to serialize workspace route snapshot", error);
        }
    }

    public Map<String, Object> toMap(AgentTaskWorkspaceRoute route) {
        if (route == null) {
            return Map.of();
        }
        return AgentRuntimeImmutableMaps.copyNestedStringKeys(objectMapper.convertValue(route, MAP_TYPE));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
