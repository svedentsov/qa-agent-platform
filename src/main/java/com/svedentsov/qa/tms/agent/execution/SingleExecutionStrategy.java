package com.svedentsov.qa.tms.agent.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.tms.agent.support.prompt.EnrichmentContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Стратегия выполнения одного skill.
 * <p>
 * Используется когда нужно выполнить конкретный skill по имени.
 * Имя skill указывается в контексте через параметр "skillName" или "analysisType".
 */
@Slf4j
@Component
public class SingleExecutionStrategy extends AbstractExecutionStrategy {

    @Override
    public ExecutionMode getMode() {
        return ExecutionMode.SINGLE;
    }

    @Override
    public Mono<AgentResult> execute(
            AgentContext context,
            ExecutionConfig config,
            EnrichmentContext enrichmentContext) {

        String skillName = resolveSkillName(context, config.availableSkills());

        if (skillName == null) {
            log.warn("Не указано имя skill для выполнения");
            return Mono.just(errorResult(config.agentName(),
                    "skillName or analysisType is required for SINGLE mode"));
        }

        log.info("Запуск выполнения skill: '{}' для агента: {}", skillName, config.agentName());

        SkillExecutor skillExecutor = config.skillExecutor();

        // Проверяем наличие skill
        if (!skillExecutor.hasSkill(skillName)) {
            log.error("Skill не найден: {}", skillName);
            return Mono.just(errorResult(config.agentName(),
                    "Навык не найден: " + skillName));
        }

        // Проверяем возможность выполнения
        if (!skillExecutor.canExecute(skillName)) {
            log.error("Отсутствуют необходимые инструменты для skill: {}", skillName);
            return Mono.just(errorResult(config.agentName(), "Отсутствуют необходимые инструменты для навыка: " + skillName));
        }

        log.info("Skill '{}' найден и готов к выполнению", skillName);

        // Выполняем skill через SkillExecutor
        return skillExecutor.executeSingle(skillName, context, config.agent())
                .map(result -> {
                    if (result.status() == AgentResult.Status.FAILURE) {
                        log.warn("Skill '{}' failed: {}", skillName, result.summary());
                        return result;
                    }

                    Map<String, Object> results = new LinkedHashMap<>();
                    results.put(skillName, result.details());

                    log.info("Skill '{}' выполнен успешно: {}", skillName, result.summary());

                    return buildResult(
                            config.agentName(),
                            config.testCaseId(),
                            config.projectId(),
                            results,
                            getMode()
                    );
                })
                .onErrorResume(e -> {
                    log.error("Ошибка выполнения skill '{}': {}", skillName, e.getMessage());
                    return Mono.just(errorResult(config.agentName(),
                            "Skill " + skillName + " failed: " + e.getMessage()));
                });
    }
}
