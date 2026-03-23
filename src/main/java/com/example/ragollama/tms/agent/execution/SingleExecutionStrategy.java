package com.example.ragollama.tms.agent.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.agent.support.prompt.EnrichmentContext;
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
            return Mono.just(errorResult(config.agentName(),
                    "skillName or analysisType is required for SINGLE mode"));
        }

        log.debug("SingleExecutionStrategy: executing skill '{}' for agent {}",
                skillName, config.agentName());

        SkillExecutor skillExecutor = config.skillExecutor();

        // Проверяем наличие skill
        if (!skillExecutor.hasSkill(skillName)) {
            return Mono.just(errorResult(config.agentName(),
                    "Skill not found: " + skillName));
        }

        // Проверяем возможность выполнения
        if (!skillExecutor.canExecute(skillName)) {
            return Mono.just(errorResult(config.agentName(),
                    "Missing required tools for skill: " + skillName));
        }

        // Выполняем skill через SkillExecutor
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
                })
                .onErrorResume(e -> {
                    log.error("SingleExecutionStrategy failed for skill {}: {}",
                            skillName, e.getMessage());
                    return Mono.just(errorResult(config.agentName(),
                            "Skill " + skillName + " failed: " + e.getMessage()));
                });
    }
}