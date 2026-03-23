package com.example.ragollama.tms.agent.skills;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Результат выполнения Skill.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentSkillResult {

    private boolean success;
    private String skillName;
    private Map<String, Object> data;
    private String errorMessage;

    /**
     * Создаёт успешный результат.
     */
    public static AgentSkillResult success(String skillName, Map<String, Object> data) {
        return AgentSkillResult.builder()
                .success(true)
                .skillName(skillName)
                .data(data != null ? data : new HashMap<>())
                .build();
    }

    /**
     * Создаёт результат с ошибкой.
     */
    public static AgentSkillResult failure(String errorMessage) {
        return AgentSkillResult.builder()
                .success(false)
                .errorMessage(errorMessage)
                .data(new HashMap<>())
                .build();
    }

    /**
     * Создаёт результат с ошибкой и именем skill.
     */
    public static AgentSkillResult failure(String skillName, String errorMessage) {
        return AgentSkillResult.builder()
                .success(false)
                .skillName(skillName)
                .errorMessage(errorMessage)
                .data(new HashMap<>())
                .build();
    }

    /**
     * Получает значение из data по ключу.
     */
    @SuppressWarnings("unchecked")
    public <T> T get(String key) {
        if (data == null) {
            return null;
        }
        return (T) data.get(key);
    }

    /**
     * Получает значение из data по ключу с приведением типа.
     */
    public <T> T getAs(String key, Class<T> type) {
        if (data == null) {
            return null;
        }
        Object value = data.get(key);
        return type.isInstance(value) ? type.cast(value) : null;
    }

    /**
     * Получает список из data по ключу с приведением типа элементов.
     */
    @SuppressWarnings("unchecked")
    public <T> List<T> getListAs(String key, Class<T> elementType) {
        if (data == null) {
            return List.of();
        }
        Object value = data.get(key);
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(elementType::isInstance)
                    .map(elementType::cast)
                    .toList();
        }
        return List.of();
    }

    /**
     * Получает Map из data по ключу.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> getMap(String key) {
        if (data == null) {
            return Map.of();
        }
        Object value = data.get(key);
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }

}
