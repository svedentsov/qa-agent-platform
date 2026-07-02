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
public class BatchAiAgentTestingExecutionStrategy extends AbstractAiAgentTestingExecutionStrategy {

    private final AiAgentTestingSkillExecutor skillExecutor;

    public BatchAiAgentTestingExecutionStrategy(AiAgentTestingSkillExecutor skillExecutor) {
        this.skillExecutor = skillExecutor;
    }

    @Override
    public AiAgentTestingExecutionMode getMode() {
        return AiAgentTestingExecutionMode.BATCH;
    }

    @Override
    public Mono<AiAgentTestingExecutionReport> execute(AiAgentTestingContext context, AiAgentTestingExecutionPlan plan) {
        List<String> defaultSkills = defaultSkillNames(!context.baseline().isEmpty());
        List<String> candidates = candidateSkills(context, plan.skillNames(), defaultSkills);

        Optional<String> selected = skillExecutor.firstExecutable(candidates);
        if (selected.isEmpty()) {
            List<String> fallback = candidateSkills(context, plan.skillNames(), defaultSkills);
            selected = skillExecutor.firstExecutable(fallback);
        }
        if (selected.isEmpty()) {
            selected = skillExecutor.firstExecutable(skillExecutor.sortedAvailableSkillNames());
        }
        if (selected.isEmpty()) {
            log.warn("Пакетная стратегия: нет исполняемых навыков для агента {}", context.agentName());
            AiAgentTestingSkillResult failed = AiAgentTestingSkillResult.failure(
                    "batch-execution",
                    "Нет доступного исполняемого навыка для пакетного режима."
            );
            return Mono.just(report(getMode(), List.of(failed)));
        }
        log.info("Пакетная стратегия выбрала навык '{}' для выполнения", selected.get());
        return skillExecutor.execute(context, selected.get())
                .map(result -> report(getMode(), List.of(result)));
    }
}
