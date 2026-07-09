package com.svedentsov.qa.tms.agent.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.tms.agent.UnifiedTmsAgent;
import com.svedentsov.qa.tms.agent.skills.AgentSkill;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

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

    private final AgentSkillRegistry skillRegistry;
    private final AgentToolRegistry toolRegistry;

    public SkillExecutor(
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry) {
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

        log.info("Выполнение skill: {}", skillName);

        AgentSkill<?> skill = skillRegistry.getSkill(skillName);
        if (skill == null) {
            log.error("Skill не найден в реестре: {}", skillName);
            return Mono.just(AgentResult.failure(agent.getAgentName(),
                    "Навык не найден: " + skillName));
        }

        log.info("Skill найден: {}, описание: {}", skillName, skill.getDescription());

        // Получаем требуемые tools через реестр
        Map<String, AgentTool<?, ?>> requiredTools = skillRegistry.getToolsForSkill(skillName);
        log.info("Инструменты для skill '{}': {} шт.", skillName, requiredTools != null ? requiredTools.size() : 0);

        // Создаём контекст для skill
        log.info("Создание контекста для skill '{}'...", skillName);
        Object skillContext = agent.createSkillContext(skillName, context, extractTestCaseId(context), extractProjectId(context));

        if (skillContext == null) {
            log.error("Не удалось создать контекст для skill: {}", skillName);
            return Mono.just(AgentResult.failure(agent.getAgentName(),
                    "Failed to create skill context for: " + skillName));
        }

        if (skillContext instanceof Mono<?> contextMono) {
            log.info("Асинхронный контекст создан, запуск выполнения skill '{}' после загрузки контекста...", skillName);
            return contextMono
                    .switchIfEmpty(Mono.error(new IllegalStateException("Empty skill context for: " + skillName)))
                    .flatMap(resolvedContext -> executeSkillInternal(skill, resolvedContext, requiredTools, agent.getAgentName()))
                    .onErrorResume(e -> {
                        log.error("Ошибка создания асинхронного контекста для skill '{}': {}", skillName, e.getMessage(), e);
                        return Mono.just(AgentResult.failure(agent.getAgentName(),
                                "Failed to create skill context for: " + skillName + ": " + e.getMessage()));
                    });
        }

        log.info("Контекст создан, запуск выполнения skill '{}'...", skillName);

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
        return skillRegistry.hasSkill(skillName);
    }

    /**
     * Проверяет возможность выполнения skill (наличие всех требуемых tools).
     *
     * @param skillName имя skill
     * @return true если все tools доступны
     */
    public boolean canExecute(String skillName) {
        return skillRegistry.canExecute(skillName);
    }

    // ==================== Private Methods ====================

    @SuppressWarnings("unchecked")
    private <TContext> Mono<AgentResult> executeSkillInternal(
            AgentSkill<?> skill,
            Object context,
            Map<String, AgentTool<?, ?>> tools,
            String agentName) {

        log.info("Внутреннее выполнение skill: {}", skill.getName());

        try {
            AgentSkill<TContext> typedSkill = (AgentSkill<TContext>) skill;
            TContext typedContext = (TContext) context;

            return typedSkill.execute(typedContext, tools)
                    .doOnNext(result -> {
                        if (result.isSuccess()) {
                            log.info("Skill '{}' выполнен успешно. Данные: {}", skill.getName(), result.getData());
                        } else {
                            log.warn("Skill '{}' завершён с ошибкой: {}", skill.getName(), result.getErrorMessage());
                        }
                    })
                    .map(result -> {
                        if (result.isSuccess()) {
                            return AgentResult.success(agentName, Map.of("skillResult", result));
                        }
                        String message = result.getErrorMessage() != null
                                ? result.getErrorMessage()
                                : "Skill execution failed";
                        return new AgentResult(
                                agentName,
                                AgentResult.Status.FAILURE,
                                message,
                                Map.of("skillResult", result, "error", message)
                        );
                    })
                    .onErrorResume(e -> {
                        log.error("Ошибка выполнения skill '{}': {}",
                                skill.getName(), e.getMessage(), e);
                        return Mono.just(AgentResult.failure(agentName,
                                "Skill execution failed: " + e.getMessage()));
                    });
        } catch (ClassCastException e) {
            log.error("Ошибка приведения типа контекста для skill '{}': {}",
                    skill.getName(), e.getMessage());
            return Mono.just(AgentResult.failure(agentName,
                    "Skill context type mismatch: " + e.getMessage()));
        }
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
