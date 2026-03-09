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

        @SuppressWarnings("unchecked")
        Map<String, AgentSkill<?, ?>> skillRegistry = 
                (Map<String, AgentSkill<?, ?>>) config.skillRegistry().get("skills");
        @SuppressWarnings("unchecked")
        Map<String, AgentTool<?, ?>> toolRegistry = 
                (Map<String, AgentTool<?, ?>>) config.toolRegistry().get("tools");

        // Проверяем наличие skill
        if (!hasSkill(skillName, skillRegistry)) {
            return Mono.just(errorResult(config.agentName(),
                    "Skill not found: " + skillName));
        }

        // Проверяем наличие требуемых tools
        if (!hasRequiredTools(skillName, skillRegistry, toolRegistry)) {
            return Mono.just(errorResult(config.agentName(),
                    "Missing required tools for skill: " + skillName));
        }

        // Выполняем skill (контекст создаётся внутри executeSkill через агента)
        return executeSkill(skillName, context, config, skillRegistry, toolRegistry)
                .map(result -> {
                    Map<String, Object> results = new LinkedHashMap<>();
                    results.put(skillName, result);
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