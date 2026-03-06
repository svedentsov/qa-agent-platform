package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.AgentToolRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Реестр навыков (Skills) для AI-агентов.
 * <p>
 * Предоставляет:
 * - Централизованную регистрацию навыков
 * - Поиск навыков по имени
 * - Автоматическое разрешение зависимостей от Tools
 * - Валидацию доступности необходимых Tools
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentSkillRegistry {

    private final Map<String, AgentSkill<?, ?>> skills = new ConcurrentHashMap<>();
    private final AgentToolRegistry toolRegistry;

    /**
     * Регистрирует навык в реестре.
     *
     * @param skill навык для регистрации
     * @return этот реестр для цепочки вызовов
     */
    public AgentSkillRegistry register(AgentSkill<?, ?> skill) {
        String name = skill.getName();
        if (skills.containsKey(name)) {
            log.warn("Skill '{}' already registered, replacing", name);
        }
        skills.put(name, skill);
        log.debug("Registered skill: {}", name);
        return this;
    }

    /**
     * Регистрирует несколько навыков.
     */
    public AgentSkillRegistry registerAll(List<AgentSkill<?, ?>> skillList) {
        skillList.forEach(this::register);
        return this;
    }

    /**
     * Отменяет регистрацию навыка.
     */
    public AgentSkill<?, ?> unregister(String name) {
        AgentSkill<?, ?> removed = skills.remove(name);
        if (removed != null) {
            log.debug("Unregistered skill: {}", name);
        }
        return removed;
    }

    /**
     * Получает навык по имени.
     */
    public AgentSkill<?, ?> getSkill(String name) {
        return skills.get(name);
    }

    /**
     * Получает навык по имени с приведением типа.
     */
    @SuppressWarnings("unchecked")
    public <T extends AgentSkill<?, ?>> T getSkill(String name, Class<T> type) {
        AgentSkill<?, ?> skill = skills.get(name);
        if (skill == null) {
            throw new IllegalArgumentException("Skill not found: " + name);
        }
        if (!type.isInstance(skill)) {
            throw new IllegalArgumentException(
                    "Skill '%s' is not of expected type. Expected: %s, Actual: %s"
                            .formatted(name, type.getName(), skill.getClass().getName()));
        }
        return (T) skill;
    }

    /**
     * Получает навык или выбрасывает исключение.
     */
    public AgentSkill<?, ?> getSkillOrThrow(String name) {
        AgentSkill<?, ?> skill = skills.get(name);
        if (skill == null) {
            throw new IllegalArgumentException("Skill not found: " + name);
        }
        return skill;
    }

    /**
     * Проверяет, зарегистрирован ли навык.
     */
    public boolean hasSkill(String name) {
        return skills.containsKey(name);
    }

    /**
     * Возвращает имена всех зарегистрированных навыков.
     */
    public Set<String> getSkillNames() {
        return Collections.unmodifiableSet(skills.keySet());
    }

    /**
     * Возвращает информацию о всех навыках.
     */
    public List<SkillInfo> getSkillInfoList() {
        return skills.values().stream()
                .map(skill -> new SkillInfo(
                        skill.getName(),
                        skill.getDescription(),
                        skill.getRequiredTools(),
                        validateTools(skill)))
                .sorted(Comparator.comparing(SkillInfo::name))
                .toList();
    }

    /**
     * Проверяет, все ли необходимые инструменты доступны для навыка.
     */
    public boolean canExecute(String skillName) {
        AgentSkill<?, ?> skill = skills.get(skillName);
        if (skill == null) {
            return false;
        }
        return validateTools(skill).isEmpty();
    }

    /**
     * Возвращает список отсутствующих инструментов для навыка.
     */
    public Set<String> getMissingTools(String skillName) {
        AgentSkill<?, ?> skill = skills.get(skillName);
        if (skill == null) {
            return Set.of();
        }
        return validateTools(skill);
    }

    /**
     * Получает инструменты, необходимые для выполнения навыка.
     */
    public Map<String, AgentTool<?, ?>> getToolsForSkill(String skillName) {
        AgentSkill<?, ?> skill = skills.get(skillName);
        if (skill == null) {
            return Map.of();
        }
        return toolRegistry.getTools(skill.getRequiredTools());
    }

    /**
     * Валидирует доступность инструментов для навыка.
     */
    private Set<String> validateTools(AgentSkill<?, ?> skill) {
        Set<String> missing = new HashSet<>();
        for (String toolName : skill.getRequiredTools()) {
            if (!toolRegistry.hasTool(toolName)) {
                missing.add(toolName);
            }
        }
        return missing;
    }

    /**
     * Очищает реестр (полезно для тестов).
     */
    public void clear() {
        skills.clear();
        log.debug("Skill registry cleared");
    }

    /**
     * Информация о навыке.
     */
    public record SkillInfo(
            String name,
            String description,
            Set<String> requiredTools,
            Set<String> missingTools
    ) {
        public boolean isReady() {
            return missingTools.isEmpty();
        }
    }
}