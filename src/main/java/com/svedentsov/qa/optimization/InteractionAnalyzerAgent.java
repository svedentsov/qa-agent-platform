package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.dynamic.ExecutionStateRepository;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.optimization.model.InteractionAnalysisReport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class InteractionAnalyzerAgent implements ToolAgent {

    private final ExecutionStateRepository executionStateRepository;

    @Override
    public String getName() {
        return "interaction-analyzer";
    }

    @Override
    public String getDescription() {
        return "Анализирует логи выполнения и находит паттерны неэффективности.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return true;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return executionStateRepository.findAll().collectList()
                .map(recentExecutions -> {
                    Map<String, Long> frequentPairs = recentExecutions.stream()
                            .flatMap(exec -> findPairs(exec.getPlanSteps()).stream())
                            .collect(Collectors.toMap(pair -> pair, pair -> 1L, Long::sum));

                    Map<String, Long> frequentFailures = recentExecutions.stream()
                            .filter(exec -> exec.getStatus() == ExecutionState.Status.FAILED)
                            .map(this::failedAgentName)
                            .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

                    InteractionAnalysisReport report = new InteractionAnalysisReport(frequentPairs, frequentFailures);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Анализ взаимодействий завершен.",
                            Map.of("interactionAnalysis", report)
                    );
                });
    }

    private List<String> findPairs(List<ComputableGraph.Node> steps) {
        if (steps == null || steps.size() < 2) {
            return List.of();
        }
        return java.util.stream.IntStream.range(0, steps.size() - 1)
                .mapToObj(i -> steps.get(i).agentName() + " -> " + steps.get(i + 1).agentName())
                .toList();
    }

    private String failedAgentName(ExecutionState execution) {
        List<ComputableGraph.Node> steps = execution.getPlanSteps();
        int index = execution.getCurrentStepIndex();
        if (steps == null || steps.isEmpty() || index < 0 || index >= steps.size()) {
            return "unknown";
        }
        String agentName = steps.get(index).agentName();
        return agentName == null || agentName.isBlank() ? "unknown" : agentName;
    }
}
