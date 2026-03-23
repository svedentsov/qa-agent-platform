package com.example.ragollama.tms.agent.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.agent.support.prompt.EnrichmentContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Стратегия параллельного выполнения нескольких skills.
 * <p>
 * Все skills выполняются одновременно, результаты агрегируются.
 * Имена skills указываются в контексте через параметр "skillNames" или "analysisTypes".
 */
@Slf4j
@Component
public class CombinedExecutionStrategy extends AbstractExecutionStrategy {

    @Override
    public ExecutionMode getMode() {
        return ExecutionMode.COMBINED;
    }

    @Override
    public Mono<AgentResult> execute(
            AgentContext context,
            ExecutionConfig config,
            EnrichmentContext enrichmentContext) {

        List<String> skillNames = resolveSkillNames(context, config.availableSkills());

        if (skillNames.isEmpty()) {
            return Mono.just(errorResult(config.agentName(),
                    "skillNames or analysisTypes is required for COMBINED mode"));
        }

        SkillExecutor skillExecutor = config.skillExecutor();

        // Фильтруем доступные skills
        List<String> availableSkills = skillNames.stream()
                .filter(name -> skillExecutor.hasSkill(name) && skillExecutor.canExecute(name))
                .limit(config.maxParallelSkills())
                .collect(Collectors.toList());

        if (availableSkills.isEmpty()) {
            return Mono.just(errorResult(config.agentName(),
                    "No available skills found. Requested: " + skillNames));
        }

        log.debug("CombinedExecutionStrategy: executing {} skills for agent {}",
                availableSkills.size(), config.agentName());

        // Выполняем все skills параллельно через SkillExecutor
        return skillExecutor.executeParallel(availableSkills, context, config.agent(), config.maxParallelSkills())
                .map(results -> {
                    // Преобразуем List<AgentResult> в Map<String, Object>
                    Map<String, Object> combined = new LinkedHashMap<>();
                    for (int i = 0; i < availableSkills.size(); i++) {
                        String skillName = availableSkills.get(i);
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