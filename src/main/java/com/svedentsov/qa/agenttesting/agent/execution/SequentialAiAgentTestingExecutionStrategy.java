package com.svedentsov.qa.agenttesting.agent.execution;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingExecutionReport;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.stream.Collectors;

@Component
public class SequentialAiAgentTestingExecutionStrategy extends AbstractAiAgentTestingExecutionStrategy {

    private final AiAgentTestingSkillExecutor skillExecutor;

    public SequentialAiAgentTestingExecutionStrategy(AiAgentTestingSkillExecutor skillExecutor) {
        this.skillExecutor = skillExecutor;
    }

    @Override
    public AiAgentTestingExecutionMode getMode() {
        return AiAgentTestingExecutionMode.SEQUENTIAL;
    }

    @Override
    public Mono<AiAgentTestingExecutionReport> execute(AiAgentTestingContext context, AiAgentTestingExecutionPlan plan) {
        List<String> defaultSkills = defaultSkillNames(!context.baseline().isEmpty());
        List<String> skillNames = candidateSkills(context, plan.skillNames(), defaultSkills);

        List<String> executableSkills = skillNames.stream()
                .filter(skillExecutor::findPresent)
                .filter(skillExecutor::canExecute)
                .collect(Collectors.toList());

        if (executableSkills.isEmpty()) {
            return Mono.just(noExecutableReport(
                    getMode(),
                    "sequential-execution",
                    skillNames
            ));
        }

        return skillExecutor.executeSequential(context, executableSkills, plan.failFast())
                .map(results -> report(getMode(), results));
    }
}
