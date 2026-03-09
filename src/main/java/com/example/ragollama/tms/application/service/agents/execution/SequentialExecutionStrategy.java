package com.example.ragollama.tms.application.service.agents.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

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

        @SuppressWarnings("unchecked")
        Map<String, AgentSkill<?, ?>> skillRegistry =
                (Map<String, AgentSkill<?, ?>>) config.skillRegistry().get("skills");
        @SuppressWarnings("unchecked")
        Map<String, AgentTool<?, ?>> toolRegistry =
                (Map<String, AgentTool<?, ?>>) config.toolRegistry().get("tools");

        log.debug("SequentialExecutionStrategy: executing {} skills sequentially for agent {}",
                skillNames.size(), config.agentName());

        // Фильтруем доступные skills
        List<String> availableSkills = skillNames.stream()
                .filter(name -> isSkillAvailable(name, skillRegistry, toolRegistry))
                .collect(java.util.stream.Collectors.toList());

        if (availableSkills.isEmpty()) {
            return Mono.just(errorResult(config.agentName(),
                    "No available skills found. Requested: " + skillNames));
        }

        // Строим цепочку последовательного выполнения
        Mono<Map<String, Object>> pipeline = Mono.just(new LinkedHashMap<String, Object>());
        final AgentContext[] currentAgentContext = new AgentContext[]{context};

        for (String skillName : availableSkills) {
            final String currentSkillName = skillName;

            pipeline = pipeline.flatMap(accumulatedResults -> {
                        log.debug("SequentialExecutionStrategy: executing skill '{}'", currentSkillName);

                        return executeSkill(currentSkillName, currentAgentContext[0], config, skillRegistry, toolRegistry)
                                .map(result -> {
                                    accumulatedResults.put(currentSkillName, result);

                                    // Обновляем контекст для следующего skill
                                    if (result instanceof Map) {
                                        @SuppressWarnings("unchecked")
                                        Map<String, Object> resultMap = (Map<String, Object>) result;
                                        Map<String, Object> newPayload = new HashMap<>(currentAgentContext[0].payload() != null ? currentAgentContext[0].payload() : Map.of());
                                        newPayload.putAll(resultMap);
                                        newPayload.put("previousSkill", currentSkillName);
                                        newPayload.put("previousResult", resultMap);
                                        currentAgentContext[0] = AgentContext.builder().payload(newPayload).build();
                                    }

                                    return accumulatedResults;
                                })
                                .onErrorResume(e -> {
                                    log.warn("Sequential skill {} failed: {}", currentSkillName, e.getMessage());
                                    accumulatedResults.put(currentSkillName, Map.of("error", e.getMessage()));
                                    return Mono.just(accumulatedResults);
                                });
                    });
        }

        return pipeline.map(combined -> buildResult(
                config.agentName(),
                config.testCaseId(),
                config.projectId(),
                combined,
                getMode()
        ));
    }

    /**
     * Проверяет доступность skill.
     */
    private boolean isSkillAvailable(
            String skillName,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        return hasSkill(skillName, skillRegistry) &&
               hasRequiredTools(skillName, skillRegistry, toolRegistry);
    }
}