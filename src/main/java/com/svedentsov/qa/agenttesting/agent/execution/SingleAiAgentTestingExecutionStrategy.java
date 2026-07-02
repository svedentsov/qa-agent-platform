package com.svedentsov.qa.agenttesting.agent.execution;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingExecutionReport;
import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkillResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Optional;

@Component
@Slf4j
public class SingleAiAgentTestingExecutionStrategy extends AbstractAiAgentTestingExecutionStrategy {

    private final AiAgentTestingSkillExecutor skillExecutor;

    public SingleAiAgentTestingExecutionStrategy(AiAgentTestingSkillExecutor skillExecutor) {
        this.skillExecutor = skillExecutor;
    }

    @Override
    public AiAgentTestingExecutionMode getMode() {
        return AiAgentTestingExecutionMode.SINGLE;
    }

    @Override
    public Mono<AiAgentTestingExecutionReport> execute(AiAgentTestingContext context, AiAgentTestingExecutionPlan plan) {
        List<String> defaultSkills = defaultSkillNames(!context.baseline().isEmpty());
        List<String> requestedSkills = candidateSkills(context, plan.skillNames(), defaultSkills);

        if (requestedSkills.isEmpty()) {
            return Mono.just(report(getMode(), List.of(
                    AiAgentTestingSkillResult.failure("single-execution", "Нет доступных исполняемых навыков.")
            )));
        }

        String selected = requestedSkills.get(0);
        Optional<String> executable = skillExecutor.firstExecutable(List.of(selected));
        if (executable.isEmpty()) {
            executable = skillExecutor.firstExecutable(skillExecutor.sortedAvailableSkillNames());
        }
        if (executable.isEmpty()) {
            log.warn("Одиночная стратегия: исполняемые навыки не найдены. Запрошено: {}", requestedSkills);
            return Mono.just(report(getMode(), List.of(
                    AiAgentTestingSkillResult.failure("single-execution", "Нет доступных исполняемых навыков.")
            )));
        }

        selected = executable.get();
        log.info("Одиночная стратегия выбрала навык '{}' для выполнения", selected);
        return skillExecutor.execute(context, selected)
                .map(result -> report(getMode(), List.of(result)));
    }
}
