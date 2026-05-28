package com.svedentsov.qa.aiagenttesting.agent.execution;

import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingExecutionReport;
import com.svedentsov.qa.aiagenttesting.agent.skills.AiAgentTestingSkill;
import com.svedentsov.qa.aiagenttesting.agent.skills.AiAgentTestingSkillRegistry;
import com.svedentsov.qa.aiagenttesting.agent.skills.AiAgentTestingSkillResult;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
public class SequentialAiAgentTestingExecutionStrategy extends AbstractAiAgentTestingExecutionStrategy {

    private final AiAgentTestingSkillRegistry skillRegistry;

    public SequentialAiAgentTestingExecutionStrategy(AiAgentTestingSkillRegistry skillRegistry) {
        this.skillRegistry = skillRegistry;
    }

    @Override
    public AiAgentTestingExecutionMode getMode() {
        return AiAgentTestingExecutionMode.SEQUENTIAL;
    }

    @Override
    public Mono<AiAgentTestingExecutionReport> execute(AiAgentTestingContext context, AiAgentTestingExecutionPlan plan) {
        List<String> skillNames = plan.skillNames();
        return Flux.fromIterable(skillNames)
                .concatMap(skillName -> executeSkill(skillName, context))
                .takeUntil(result -> plan.failFast() && !result.success())
                .collectList()
                .map(results -> report(getMode(), results));
    }

    private Mono<AiAgentTestingSkillResult> executeSkill(String skillName, AiAgentTestingContext context) {
        return skillRegistry.find(skillName)
                .map(skill -> run(skill, context))
                .orElseGet(() -> Mono.just(AiAgentTestingSkillResult.failure(skillName, "Skill not found")));
    }

    private Mono<AiAgentTestingSkillResult> run(AiAgentTestingSkill skill, AiAgentTestingContext context) {
        if (!skillRegistry.canExecute(skill.getName())) {
            return Mono.just(AiAgentTestingSkillResult.failure(
                    skill.getName(),
                    "Missing tools: " + skillRegistry.missingTools(skill.getName())
            ));
        }
        return skill.execute(context, skillRegistry.toolsFor(skill.getName()));
    }
}
