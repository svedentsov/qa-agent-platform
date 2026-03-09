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

        @SuppressWarnings("unchecked")
        Map<String, AgentSkill<?, ?>> skillRegistry =
                (Map<String, AgentSkill<?, ?>>) config.skillRegistry().get("skills");
        @SuppressWarnings("unchecked")
        Map<String, AgentTool<?, ?>> toolRegistry =
                (Map<String, AgentTool<?, ?>>) config.toolRegistry().get("tools");

        // Ограничиваем количество параллельных skills
        List<String> limitedSkills = skillNames.stream()
                .limit(config.maxParallelSkills())
                .filter(name -> isSkillAvailable(name, skillRegistry, toolRegistry))
                .collect(Collectors.toList());

        if (limitedSkills.isEmpty()) {
            return Mono.just(errorResult(config.agentName(),
                    "No available skills found. Requested: " + skillNames));
        }

        log.debug("CombinedExecutionStrategy: executing {} skills for agent {}",
                limitedSkills.size(), config.agentName());

        // Выполняем все skills параллельно (контекст создаётся внутри executeSkill через агента)
        List<Mono<Map.Entry<String, Object>>> monos = limitedSkills.stream()
                .map(skillName -> executeSkill(skillName, context, config, skillRegistry, toolRegistry)
                        .map(result -> Map.<String, Object>entry(skillName, result))
                        .onErrorResume(e -> {
                            log.warn("Skill {} failed: {}", skillName, e.getMessage());
                            return Mono.just(Map.entry(skillName, (Object) Map.of("error", e.getMessage())));
                        }))
                .collect(Collectors.toList());

        return Mono.zip(monos, results -> {
                    Map<String, Object> combined = new LinkedHashMap<>();
                    for (Object result : results) {
                        @SuppressWarnings("unchecked")
                        Map.Entry<String, Object> entry = (Map.Entry<String, Object>) result;
                        combined.put(entry.getKey(), entry.getValue());
                    }
                    return combined;
                })
                .map(combined -> buildResult(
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