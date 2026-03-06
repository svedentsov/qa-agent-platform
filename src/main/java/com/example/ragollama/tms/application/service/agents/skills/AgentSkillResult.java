package com.example.ragollama.tms.application.service.agents.skills;

import lombok.Builder;
import lombok.Data;

import java.util.HashMap;
import java.util.Map;

/**
 * Результат выполнения Skill.
 */
@Data
@Builder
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
     * Создаёт успешный результат с данными.
     */
    public static AgentSkillResult success(Map<String, Object> data) {
        return AgentSkillResult.builder()
                .success(true)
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
     * Получает значение из data по ключу с значением по умолчанию.
     */
    @SuppressWarnings("unchecked")
    public <T> T get(String key, T defaultValue) {
        if (data == null) {
            return defaultValue;
        }
        T value = (T) data.get(key);
        return value != null ? value : defaultValue;
    }
}