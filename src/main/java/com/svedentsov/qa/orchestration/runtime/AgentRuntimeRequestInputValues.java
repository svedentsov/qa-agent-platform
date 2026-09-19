package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Общий разбор основанных на {@code Map} входов, из которых доска задач и планировщик собирают {@code UniversalRequest}.
 */
public final class AgentRuntimeRequestInputValues {

    private static final TypeReference<List<AgentInvocationDto>> AGENT_MENTIONS_TYPE = new TypeReference<>() {
    };

    private AgentRuntimeRequestInputValues() {
    }

    public static UniversalRequest.RagOptions ragOptions(Object raw, boolean strict) {
        if (!(raw instanceof java.util.Map<?, ?> map)) {
            return null;
        }
        UUID projectId = uuidValue(map.get("projectId"), strict);
        Integer topK = integerValue(map.get("topK"), strict);
        Double similarityThreshold = doubleValue(map.get("similarityThreshold"), strict);
        if (projectId == null && topK == null && similarityThreshold == null) {
            return null;
        }
        return new UniversalRequest.RagOptions(projectId, topK, similarityThreshold);
    }

    public static List<AgentInvocationDto> agentMentions(Object raw, ObjectMapper objectMapper) {
        return agentMentions(raw, objectMapper, false);
    }

    public static List<AgentInvocationDto> agentMentions(Object raw, ObjectMapper objectMapper, boolean strict) {
        if (raw == null) {
            return null;
        }
        if (objectMapper == null) {
            if (strict) {
                throw new IllegalArgumentException("Для разбора выбранных агентов нужен компонент чтения JSON.");
            }
            return List.of();
        }
        try {
            List<AgentInvocationDto> converted = objectMapper.convertValue(raw, AGENT_MENTIONS_TYPE);
            return converted == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(converted));
        } catch (IllegalArgumentException error) {
            if (strict) {
                throw error;
            }
            return List.of();
        }
    }

    public static List<UUID> uuidList(Object raw, boolean strict) {
        if (!(raw instanceof List<?> values)) {
            return null;
        }
        List<UUID> ids = new ArrayList<>();
        for (Object value : values) {
            UUID id = uuidValue(value, strict);
            if (id != null) {
                ids.add(id);
            }
        }
        return List.copyOf(ids);
    }

    public static UUID uuidValue(Object value, boolean strict) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        String text = stringValue(value);
        if (!hasText(text)) {
            return null;
        }
        try {
            return UUID.fromString(text.trim());
        } catch (IllegalArgumentException ex) {
            if (strict) {
                throw ex;
            }
            return null;
        }
    }

    public static String firstNonBlank(String... values) {
        String value = firstNonBlankOrNull(values);
        return value == null ? "" : value;
    }

    public static String firstNonBlankOrNull(String... values) {
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    public static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    public static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static Integer integerValue(Object value, boolean strict) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        String text = stringValue(value);
        if (!hasText(text)) {
            return null;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ex) {
            if (strict) {
                throw ex;
            }
            return null;
        }
    }

    private static Double doubleValue(Object value, boolean strict) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        String text = stringValue(value);
        if (!hasText(text)) {
            return null;
        }
        try {
            return Double.parseDouble(text.trim());
        } catch (NumberFormatException ex) {
            if (strict) {
                throw ex;
            }
            return null;
        }
    }
}
