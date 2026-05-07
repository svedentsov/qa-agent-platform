package com.svedentsov.qa.tms.agent.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.tms.agent.support.prompt.EnrichmentContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Стратегия последовательного выполнения skills.
 * <p>
 * Skills выполняются один за другим, результат каждого передаётся следующему.
 * Полезно для пайплайнов, где выход одного skill является входом для другого.
 */
@Slf4j
@Component
public class SequentialExecutionStrategy extends AbstractExecutionStrategy {

    @Override
    public ExecutionMode getMode() {
        return ExecutionMode.SEQUENTIAL;
    }

    @Override
    public Mono<AgentResult> execute(
            AgentContext context,
            ExecutionConfig config,
            EnrichmentContext enrichmentContext) {

        List<String> skillNames = resolveSkillNames(context, config.availableSkills());

        if (skillNames.isEmpty()) {
            return Mono.just(errorResult(config.agentName(),
                    "skillNames is required for SEQUENTIAL mode"));
        }

        SkillExecutor skillExecutor = config.skillExecutor();

        log.debug("SequentialExecutionStrategy: executing {} skills sequentially for agent {}",
                skillNames.size(), config.agentName());

        // Фильтруем доступные skills
        List<String> availableSkills = skillNames.stream()
                .filter(name -> skillExecutor.hasSkill(name) && skillExecutor.canExecute(name))
                .collect(Collectors.toList());

        if (availableSkills.isEmpty()) {
            return Mono.just(errorResult(config.agentName(),
                    "No available skills found. Requested: " + skillNames));
        }

        // Выполняем skills последовательно через SkillExecutor
        return skillExecutor.executeSequential(availableSkills, context, config.agent())
                .map(result -> {
                    if (result.status() == AgentResult.Status.FAILURE) {
                        return result;
                    }

                    // Результат последнего skill
                    Map<String, Object> results = new LinkedHashMap<>();
                    if (result.details() != null) {
                        results.put("finalResult", result.details());
                    }
                    results.put("executedSkills", availableSkills);
                    return buildResult(
                            config.agentName(),
                            config.testCaseId(),
                            config.projectId(),
                            results,
                            getMode()
                    );
                });
    }
}
