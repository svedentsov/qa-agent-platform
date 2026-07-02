package com.svedentsov.qa.agenttesting.agent.execution;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingExecutionReport;
import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkillResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Optional;

import static java.util.Locale.ROOT;

@Component
@Slf4j
public class AutoAiAgentTestingExecutionStrategy extends AbstractAiAgentTestingExecutionStrategy {

    private final AiAgentTestingSkillExecutor skillExecutor;

    public AutoAiAgentTestingExecutionStrategy(AiAgentTestingSkillExecutor skillExecutor) {
        this.skillExecutor = skillExecutor;
    }

    @Override
    public AiAgentTestingExecutionMode getMode() {
        return AiAgentTestingExecutionMode.AUTO;
    }

    @Override
    public Mono<AiAgentTestingExecutionReport> execute(AiAgentTestingContext context, AiAgentTestingExecutionPlan plan) {
        List<String> candidates = candidateSkills(
                context,
                plan.skillNames(),
                defaultSkillNames(!context.baseline().isEmpty())
        );

        Optional<String> selected = selectByHint(context, candidates)
                .or(() -> skillExecutor.firstExecutable(candidates));

        if (selected.isEmpty()) {
            selected = skillExecutor.firstExecutable(skillExecutor.sortedAvailableSkillNames());
        }
        if (selected.isEmpty()) {
            AiAgentTestingSkillResult failed = AiAgentTestingSkillResult.failure(
                    "auto-execution",
                    "Нет доступных исполняемых навыков."
            );
            return Mono.just(report(getMode(), List.of(failed)));
        }
        return skillExecutor.execute(context, selected.get())
                .map(result -> report(getMode(), List.of(result)));
    }

    private Optional<String> selectByHint(AiAgentTestingContext context, List<String> candidates) {
        String query = queryHint(context.metadata());
        Object analysisValue = context.input("analysisType");
        String analysis = analysisValue == null ? "" : analysisValue.toString();
        String hint = String.join(" ", query, analysis).toLowerCase(ROOT);

        if (hint.isBlank()) {
            return Optional.empty();
        }

        if (hint.contains("policy")) {
            return firstMatching(candidates, "policy");
        }
        if (hint.contains("quality") || hint.contains("risk")) {
            return firstMatching(candidates, "quality", "risk");
        }
        if (hint.contains("oracle") || hint.contains("scenario") || hint.contains("expected")) {
            return firstMatching(candidates, "oracle", "scenario");
        }
        if (hint.contains("baseline") || hint.contains("regression")) {
            return firstMatching(candidates, "baseline", "regression");
        }
        if (hint.contains("combined") || hint.contains("batch")) {
            return firstMatching(candidates, "policy", "quality", "risk", "oracle", "baseline", "regression");
        }
        return Optional.empty();
    }

    private Optional<String> firstMatching(List<String> candidates, String... keywords) {
        return candidates.stream()
                .filter(name -> {
                    String lower = name.toLowerCase(ROOT);
                    for (String keyword : keywords) {
                        if (lower.contains(keyword)) {
                            return true;
                        }
                    }
                    return false;
                })
                .filter(skillExecutor::findPresent)
                .filter(skillExecutor::canExecute)
                .findFirst();
    }
}
