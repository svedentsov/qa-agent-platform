package com.svedentsov.rag.tms.agent.execution;

import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.tms.agent.support.prompt.EnrichmentContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Стратегия автоматического выбора skills на основе контекста.
 * <p>
 * Анализирует контекст запроса и определяет, какие skills нужно выполнить.
 * Использует ключевые слова и тип операции для принятия решения.
 */
@Slf4j
@Component
public class AutoExecutionStrategy extends AbstractExecutionStrategy {

    @Override
    public ExecutionMode getMode() {
        return ExecutionMode.AUTO;
    }

    @Override
    public Mono<AgentResult> execute(
            AgentContext context,
            ExecutionConfig config,
            EnrichmentContext enrichmentContext) {

        SkillExecutor skillExecutor = config.skillExecutor();

        // Автоматически определяем skills на основе контекста
        List<String> autoSkills = determineAutoSkills(context, config.availableSkills(), skillExecutor);

        if (autoSkills.isEmpty()) {
            return Mono.just(errorResult(config.agentName(),
                    "No skills could be automatically determined"));
        }

        log.debug("AutoExecutionStrategy: auto-determined skills: {}", autoSkills);

        // Если один skill - выполняем как SINGLE
        if (autoSkills.size() == 1) {
            return executeSingle(autoSkills.get(0), context, config, skillExecutor);
        }

        // Иначе выполняем параллельно
        return executeParallel(autoSkills, context, config, skillExecutor);
    }

    /**
     * Определяет skills автоматически на основе контекста.
     */
    private List<String> determineAutoSkills(
            AgentContext context,
            List<String> configuredSkills,
            SkillExecutor skillExecutor) {

        List<String> skills = new ArrayList<>();
        String query = getQueryFromContext(context);

        for (String skillName : configuredSkills) {
            if (!skillExecutor.hasSkill(skillName) || !skillExecutor.canExecute(skillName)) {
                continue;
            }

            String lower = skillName.toLowerCase();

            // Приоритет - всегда выполняем если есть testCaseId
            if (lower.contains("priority") && context.getInput("testCaseId") != null) {
                skills.add(skillName);
                continue;
            }

            // Ревью - по флагу или ключевым словам
            if (lower.contains("review") || lower.contains("quality")) {
                Boolean review = (Boolean) context.getInput("review");
                if (Boolean.TRUE.equals(review) || query.contains("ревью") || query.contains("качеств")) {
                    skills.add(skillName);
                }
                continue;
            }

            // Тегирование - по флагу или если нет тегов
            if (lower.contains("tag")) {
                Boolean tagging = (Boolean) context.getInput("tagging");
                @SuppressWarnings("unchecked")
                List<String> existingTags = (List<String>) context.getInput("existingTags");
                if (Boolean.TRUE.equals(tagging) || (existingTags == null || existingTags.isEmpty())) {
                    skills.add(skillName);
                }
                continue;
            }

            // Схожесть/дедупликация - по ключевым словам
            if (lower.contains("similarity") || lower.contains("dedup")) {
                if (query.contains("похож") || query.contains("дубликат") || query.contains("similar")) {
                    skills.add(skillName);
                }
                continue;
            }

            // Кластеризация - по ключевым словам
            if (lower.contains("cluster")) {
                if (query.contains("кластер") || query.contains("групп") || query.contains("cluster")) {
                    skills.add(skillName);
                }
                continue;
            }

            // Генерация - по ключевым словам
            if (lower.contains("generation") || lower.contains("generator")) {
                if (query.contains("генерир") || query.contains("создай") || query.contains("generate")) {
                    skills.add(skillName);
                }
                continue;
            }

        }

        // Если ничего не определили, берём первый доступный
        if (skills.isEmpty() && !configuredSkills.isEmpty()) {
            for (String skillName : configuredSkills) {
                if (skillExecutor.hasSkill(skillName) && skillExecutor.canExecute(skillName)) {
                    skills.add(skillName);
                    break;
                }
            }
        }

        return skills;
    }

    /**
     * Извлекает запрос из контекста.
     */
    private String getQueryFromContext(AgentContext context) {
        Object query = context.getInput("query");
        if (query == null) {
            query = context.getInput("userQuery");
        }
        if (query == null) {
            query = context.getInput("question");
        }
        return query != null ? query.toString().toLowerCase() : "";
    }

    /**
     * Выполняет один skill.
     */
    private Mono<AgentResult> executeSingle(
            String skillName,
            AgentContext context,
            ExecutionConfig config,
            SkillExecutor skillExecutor) {

        return skillExecutor.executeSingle(skillName, context, config.agent())
                .map(result -> {
                    Map<String, Object> results = new LinkedHashMap<>();
                    results.put(skillName, result.details());
                    return buildResult(
                            config.agentName(),
                            config.testCaseId(),
                            config.projectId(),
                            results,
                            getMode()
                    );
                });
    }

    /**
     * Выполняет skills параллельно.
     */
    private Mono<AgentResult> executeParallel(
            List<String> skillNames,
            AgentContext context,
            ExecutionConfig config,
            SkillExecutor skillExecutor) {

        return skillExecutor.executeParallel(skillNames, context, config.agent(), config.maxParallelSkills())
                .map(results -> {
                    Map<String, Object> combined = new LinkedHashMap<>();
                    for (int i = 0; i < skillNames.size(); i++) {
                        String skillName = skillNames.get(i);
                        AgentResult result = results.get(i);
                        combined.put(skillName, result.details() != null ? result.details() : Map.of("error", "Execution failed"));
                    }
                    return buildResult(
                            config.agentName(),
                            config.testCaseId(),
                            config.projectId(),
                            combined,
                            getMode()
                    );
                });
    }
}