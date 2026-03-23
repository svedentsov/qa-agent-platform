package com.example.ragollama.tms.agent;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.agent.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.agent.skills.AgentSkill;
import com.example.ragollama.tms.agent.skills.AgentSkillRegistry;
import com.example.ragollama.tms.agent.skills.AgentSkillResult;
import com.example.ragollama.tms.agent.tools.AgentTool;
import com.example.ragollama.tms.agent.tools.AgentToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Objects;

/**
 * Базовый абстрактный класс для AI-агентов, использующих Skills.
 * <p>
 * Расширяет AbstractLlmAgent, добавляя:
 * - Управление Skills через AgentSkillRegistry
 * - Управление Tools через AgentToolRegistry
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

    protected final AgentSkillRegistry skillRegistry;
    protected final AgentToolRegistry toolRegistry;

    /**
     * Конструктор с Skill и Tool registries.
     */
    public SkillBasedAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil);

        // Require non-null registries - fail fast on configuration errors
        this.skillRegistry = Objects.requireNonNull(skillRegistry,
                "skillRegistry cannot be null. Ensure AgentToolsConfig is loaded and Skills are registered.");
        this.toolRegistry = Objects.requireNonNull(toolRegistry,
                "toolRegistry cannot be null. Ensure AgentToolsConfig is loaded and Tools are registered.");
    }

    // ==================== Skill Operations ====================

    /**
     * Проверяет наличие навыка по имени.
     *
     * @param skillName имя навыка
     * @return true если навык зарегистрирован
     */
    protected boolean hasSkill(String skillName) {
        return skillRegistry.hasSkill(skillName);
    }

    /**
     * Выполняет Skill по имени с автоматической передачей доступных Tools.
     *
     * @param skillName  имя Skill
     * @param context    контекст выполнения
     * @param <TContext> тип контекста
     * @return Mono с результатом выполнения Skill
     */
    @SuppressWarnings("unchecked")
    protected <TContext> Mono<AgentSkillResult> executeSkill(
            String skillName,
            TContext context) {

        AgentSkill<?> rawSkill = skillRegistry.getSkill(skillName);

        if (rawSkill == null) {
            log.warn("Skill not found: {}", skillName);
            return Mono.error(new SkillNotFoundException("Skill not found: " + skillName));
        }

        // Получаем требуемые Tools для этого Skill
        Map<String, AgentTool<?, ?>> availableTools = skillRegistry.getToolsForSkill(skillName);

        // Выполняем Skill
        try {
            AgentSkill<TContext> skill = (AgentSkill<TContext>) rawSkill;
            return skill.execute(context, availableTools);
        } catch (ClassCastException e) {
            log.error("Skill context type mismatch for skill '{}': {}", skillName, e.getMessage());
            return Mono.error(new IllegalArgumentException(
                    "Skill context type mismatch: " + skillName));
        }
    }

    /**
     * Проверяет возможность выполнения навыка (наличие всех требуемых Tools).
     */
    protected boolean canExecuteSkill(String skillName) {
        return skillRegistry.canExecute(skillName);
    }

    /**
     * Возвращает список недостающих Tools для указанного Skill.
     */
    protected java.util.Set<String> getMissingTools(String skillName) {
        return skillRegistry.getMissingTools(skillName);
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

        AgentTool<TInput, TOutput> tool = (AgentTool<TInput, TOutput>) toolRegistry.getTool(toolName);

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