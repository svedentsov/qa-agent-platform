package com.example.ragollama.tms.application.service.agents.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.application.service.agents.UnifiedTmsAgent;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Выделенный компонент для выполнения skills.
 * <p>
 * Отделяет логику выполнения от оркестрации в UnifiedTmsAgent,
 * улучшая тестируемость и соблюдая принцип единственной ответственности.
 * <p>
 * Основные возможности:
 * - Выполнение одного skill с автоматической передачей tools
 * - Параллельное выполнение нескольких skills с ограничением
 * - Последовательное выполнение с передачей контекста
 */
@Slf4j
public class SkillExecutor {

    private final Map<String, AgentSkill<?, ?>> skillRegistry;
    private final Map<String, AgentTool<?, ?>> toolRegistry;

    public SkillExecutor(
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        this.skillRegistry = Objects.requireNonNull(skillRegistry, "skillRegistry cannot be null");
        this.toolRegistry = Objects.requireNonNull(toolRegistry, "toolRegistry cannot be null");
    }

    /**
     * Выполняет один skill по имени.
     *
     * @param skillName имя skill
     * @param context   контекст выполнения
     * @param agent     агент для создания контекста skill
     * @return результат выполнения
     */
    public Mono<AgentResult> executeSingle(
            String skillName,
            AgentContext context,
            UnifiedTmsAgent agent) {

        log.debug("Executing skill: {}", skillName);

        AgentSkill<?, ?> skill = skillRegistry.get(skillName);
        if (skill == null) {
            log.warn("Skill not found: {}", skillName);
            return Mono.just(AgentResult.failure(agent.getAgentName(),
                    "Skill not found: " + skillName));
        }

        // Получаем требуемые tools
        Map<String, AgentTool<?, ?>> requiredTools = filterTools(skill.getRequiredTools());

        // Создаём контекст для skill
        Object skillContext = agent.createSkillContext(
                skillName,
                context,
                extractTestCaseId(context),
                extractProjectId(context)
        );

        return executeSkillInternal(skill, skillContext, requiredTools, agent.getAgentName());
    }

    /**
     * Выполняет несколько skills параллельно.
     *
     * @param skillNames  список имён skills
     * @param context     контекст выполнения
     * @param agent       агент
     * @param maxParallel максимальное количество параллельных выполнений
     * @return список результатов
     */
    public Mono<List<AgentResult>> executeParallel(
            List<String> skillNames,
            AgentContext context,
            UnifiedTmsAgent agent,
            int maxParallel) {

        log.debug("Executing {} skills in parallel (max: {})", skillNames.size(), maxParallel);

        return Flux.fromIterable(skillNames)
                .flatMap(skillName ->
                        executeSingle(skillName, context, agent)
                                .onErrorResume(e -> {
                                    log.error("Skill {} failed: {}", skillName, e.getMessage());
                                    return Mono.just(AgentResult.failure(agent.getAgentName(),
                                            "Skill " + skillName + " failed: " + e.getMessage()));
                                }),
                        maxParallel
                )
                .collectList();
    }

    /**
     * Выполняет skills последовательно с передачей контекста.
     *
     * @param skillNames список имён skills
     * @param context    начальный контекст
     * @param agent      агент
     * @return результат последнего выполнения
     */
    public Mono<AgentResult> executeSequential(
            List<String> skillNames,
            AgentContext context,
            UnifiedTmsAgent agent) {

        log.debug("Executing {} skills sequentially", skillNames.size());

        Mono<AgentResult> result = Mono.just(AgentResult.success(agent.getAgentName(), Map.of("status", "starting")));

        for (String skillName : skillNames) {
            result = result.flatMap(prevResult -> {
                if (prevResult.status() == AgentResult.Status.FAILURE) {
                    // Прерываем выполнение при ошибке
                    return Mono.just(prevResult);
                }

                // Обогащаем контекст результатом предыдущего skill
                AgentContext enrichedContext = enrichContextWithResult(context, prevResult);
                return executeSingle(skillName, enrichedContext, agent);
            });
        }

        return result;
    }

    /**
     * Проверяет наличие skill.
     *
     * @param skillName имя skill
     * @return true если skill зарегистрирован
     */
    public boolean hasSkill(String skillName) {
        return skillRegistry.containsKey(skillName);
    }

    /**
     * Проверяет наличие всех требуемых tools для skill.
     *
     * @param skillName имя skill
     * @return true если все tools доступны
     */
    public boolean hasRequiredTools(String skillName) {
        AgentSkill<?, ?> skill = skillRegistry.get(skillName);
        if (skill == null) {
            return false;
        }

        Set<String> requiredTools = skill.getRequiredTools();
        if (requiredTools == null || requiredTools.isEmpty()) {
            return true;
        }

        return requiredTools.stream().allMatch(toolRegistry::containsKey);
    }

    // ==================== Private Methods ====================

    @SuppressWarnings("unchecked")
    private <TContext, TResult> Mono<AgentResult> executeSkillInternal(
            AgentSkill<?, ?> skill,
            Object context,
            Map<String, AgentTool<?, ?>> tools,
            String agentName) {

        try {
            AgentSkill<TContext, TResult> typedSkill = (AgentSkill<TContext, TResult>) skill;
            @SuppressWarnings("unchecked")
            TContext typedContext = (TContext) context;

            return typedSkill.execute(typedContext, tools)
                    .map(result -> AgentResult.success(agentName, Map.of("skillResult", result)))
                    .onErrorResume(e -> {
                        log.error("Skill execution failed: {}", e.getMessage());
                        return Mono.just(AgentResult.failure(agentName,
                                "Skill execution failed: " + e.getMessage()));
                    });
        } catch (ClassCastException e) {
            log.error("Skill context type mismatch: {}", e.getMessage());
            return Mono.just(AgentResult.failure(agentName,
                    "Skill context type mismatch: " + e.getMessage()));
        }
    }

    private Map<String, AgentTool<?, ?>> filterTools(Set<String> requiredToolNames) {
        if (requiredToolNames == null || requiredToolNames.isEmpty()) {
            return Map.of();
        }

        Map<String, AgentTool<?, ?>> filtered = new HashMap<>();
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

    private AgentContext enrichContextWithResult(AgentContext context, AgentResult result) {
        if (result == null || result.details() == null) {
            return context;
        }

        AgentContext.Builder builder = AgentContext.builder();
        context.payload().forEach(builder::input);

        // Добавляем результаты предыдущего skill
        result.details().forEach(builder::input);

        return builder.build();
    }

    private UUID extractTestCaseId(AgentContext context) {
        Object id = context.getInput("testCaseId");
        if (id instanceof UUID uuid) {
            return uuid;
        }
        if (id instanceof String str) {
            try {
                return UUID.fromString(str);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return null;
    }

    private UUID extractProjectId(AgentContext context) {
        Object id = context.getInput("projectId");
        if (id instanceof UUID uuid) {
            return uuid;
        }
        if (id instanceof String str) {
            try {
                return UUID.fromString(str);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return null;
    }
}