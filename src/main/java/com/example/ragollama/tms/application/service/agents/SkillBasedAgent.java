package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Базовый абстрактный класс для AI-агентов, использующих Skills.
 * <p>
 * Расширяет AbstractLlmAgent, добавляя:
 * - Управление Skills через SkillRegistry
 * - Управление Tools через ToolRegistry
 * - Унифицированный вызов Skills с автоматической передачей Tools
 * <p>
 * Паттерн: Tools → Skills → Agents
 * - Tools (L2): Атомарные, детерминированные операции без LLM
 * - Skills (L3): Составные операции, комбинируют Tools + LLM
 * - Agents (L3-L4): Оркестрация Skills, решение бизнес-задач
 * <p>
 * Примечание: Не реализует ToolAgent напрямую, так как наследует функциональность
 * через TestCaseAgent → QaAgent. ToolAgent предназначен для L2 инструментов.
 */
@Slf4j
public abstract class SkillBasedAgent extends AbstractLlmAgent {

    protected final Map<String, AgentSkill<?, ?>> skillRegistry;
    protected final Map<String, AgentTool<?, ?>> toolRegistry;

    /**
     * Конструктор с Skill и Tool registries.
     */
    public SkillBasedAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil);

        // Require non-null registries - fail fast on configuration errors
        this.skillRegistry = Objects.requireNonNull(skillRegistry,
                "skillRegistry cannot be null. Ensure AgentToolsConfig is loaded and Skills are registered.");
        this.toolRegistry = Objects.requireNonNull(toolRegistry,
                "toolRegistry cannot be null. Ensure AgentToolsConfig is loaded and Tools are registered.");
    }

    // ==================== Skill Registration ====================

    /**
     * Проверяет наличие навыка по имени.
     *
     * @param skillName имя навыка
     * @return true если навык зарегистрирован
     */
    protected boolean hasSkill(String skillName) {
        return skillRegistry != null && skillRegistry.containsKey(skillName);
    }

    /**
     * Регистрирует навык в агенте.
     *
     * @param skill навык для регистрации
     */
    protected void registerSkill(AgentSkill<?, ?> skill) {
        if (skill != null) {
            String skillName = skill.getName();
            if (skillRegistry.containsKey(skillName)) {
                log.warn("Skill '{}' already registered in agent {}, overwriting",
                        skillName, getAgentName());
            }
            skillRegistry.put(skillName, skill);
            log.info("Registered skill '{}' in agent {}", skillName, getAgentName());
        }
    }

    // ==================== Skill Execution ====================

    /**
     * Выполняет Skill по имени с автоматической передачей доступных Tools.
     *
     * @param skillName  имя Skill
     * @param context    контекст выполнения
     * @param <TContext> тип контекста
     * @param <TResult>  тип результата
     * @return Mono с результатом выполнения Skill
     */
    @SuppressWarnings("unchecked")
    protected <TContext, TResult> Mono<TResult> executeSkill(
            String skillName,
            TContext context) {

        AgentSkill<?, ?> rawSkill = skillRegistry.get(skillName);

        if (rawSkill == null) {
            log.warn("Skill not found: {}", skillName);
            return Mono.error(new SkillNotFoundException("Skill not found: " + skillName));
        }

        // Проверяем совместимость типов
        Class<?> contextType = rawSkill.getClass();

        // Получаем требуемые Tools для этого Skill
        Set<String> requiredTools = rawSkill.getRequiredTools();
        Map<String, AgentTool<?, ?>> availableTools = filterAvailableTools(requiredTools);

        // Выполняем Skill
        try {
            AgentSkill<TContext, TResult> skill = (AgentSkill<TContext, TResult>) rawSkill;
            return skill.execute(context, availableTools);
        } catch (ClassCastException e) {
            log.error("Skill context type mismatch for skill '{}': {}", skillName, e.getMessage());
            return Mono.error(new IllegalArgumentException(
                    "Skill context type mismatch: " + skillName));
        }
    }

    /**
     * Фильтрует доступные Tools на основе требуемых для Skill.
     */
    private Map<String, AgentTool<?, ?>> filterAvailableTools(Set<String> requiredToolNames) {
        Map<String, AgentTool<?, ?>> filtered = new HashMap<>();

        if (requiredToolNames == null || requiredToolNames.isEmpty()) {
            return filtered;
        }

        for (String toolName : requiredToolNames) {
            AgentTool<?, ?> tool = toolRegistry.get(toolName);
            if (tool != null) {
                filtered.put(toolName, tool);
            } else {
                log.debug("Tool '{}' not available in registry", toolName);
            }
        }

        return filtered;
    }

    /**
     * Проверяет наличие всех требуемых Tools для Skill.
     */
    protected boolean hasRequiredTools(Set<String> requiredToolNames) {
        if (requiredToolNames == null || requiredToolNames.isEmpty()) {
            return true;
        }

        for (String toolName : requiredToolNames) {
            if (!toolRegistry.containsKey(toolName)) {
                return false;
            }
        }

        return true;
    }

    /**
     * Проверяет наличие требуемых Tools для Skill по имени одного навыка.
     */
    protected boolean hasRequiredTools(String skillName) {
        AgentSkill<?, ?> skill = skillRegistry.get(skillName);
        if (skill == null) {
            return false;
        }
        return hasRequiredTools(skill.getRequiredTools());
    }

    /**
     * Получает недостающие Tools для указанного Skill.
     */
    protected Set<String> getMissingTools(Set<String> requiredToolNames) {
        if (requiredToolNames == null || requiredToolNames.isEmpty()) {
            return Set.of();
        }

        return requiredToolNames.stream()
                .filter(name -> !toolRegistry.containsKey(name))
                .collect(java.util.stream.Collectors.toSet());
    }

    /**
     * Получает недостающие Tools для указанного Skill по имени.
     */
    protected Set<String> getMissingTools(String skillName) {
        AgentSkill<?, ?> skill = skillRegistry.get(skillName);
        if (skill == null) {
            return Set.of();
        }
        return getMissingTools(skill.getRequiredTools());
    }

    // ==================== Tool Execution ====================

    /**
     * Выполняет Tool по имени.
     *
     * @param toolName  имя Tool
     * @param input     входные данные
     * @param <TInput>  тип входных данных
     * @param <TOutput> тип выходных данных
     * @return Mono с результатом выполнения Tool
     */
    @SuppressWarnings("unchecked")
    protected <TInput, TOutput> Mono<TOutput> executeTool(
            String toolName,
            TInput input) {

        AgentTool<TInput, TOutput> tool = (AgentTool<TInput, TOutput>) toolRegistry.get(toolName);

        if (tool == null) {
            log.warn("Tool not found: {}", toolName);
            return Mono.error(new ToolNotFoundException("Tool not found: " + toolName));
        }

        try {
            return tool.execute(input);
        } catch (Exception e) {
            log.error("Tool execution failed for '{}': {}", toolName, e.getMessage(), e);
            return Mono.error(e);
        }
    }

    // ==================== Exceptions ====================

    /**
     * Исключение, когда Skill не найден.
     */
    public static class SkillNotFoundException extends RuntimeException {
        public SkillNotFoundException(String message) {
            super(message);
        }
    }

    /**
     * Исключение, когда Tool не найден.
     */
    public static class ToolNotFoundException extends RuntimeException {
        public ToolNotFoundException(String message) {
            super(message);
        }
    }
}
