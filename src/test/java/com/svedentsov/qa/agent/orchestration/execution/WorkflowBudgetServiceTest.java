package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowBudgetServiceTest {

    private final WorkflowBudgetService service = new WorkflowBudgetService();

    @Test
    void agentModeRejectsPlansAboveDefaultStepLimit() {
        Optional<AgentResult> result = service.validatePlan(
                new ComputableGraph(nodes(6)),
                new AgentContext(Map.of("mode", "AGENT"))
        );

        assertThat(result).isPresent();
        assertThat(result.get().agentName()).isEqualTo("workflow-budget");
        assertThat(result.get().summary()).contains("max allowed is 5");
        assertThat(result.get().details()).containsEntry("reason", "maxStepsExceeded");
    }

    @Test
    void nonAgentModeIsNotBudgetedByDefault() {
        Optional<AgentResult> result = service.validatePlan(
                new ComputableGraph(nodes(50)),
                new AgentContext(Map.of("mode", "CHAT"))
        );

        assertThat(result).isEmpty();
    }

    @Test
    void explicitBudgetAppliesOutsideAgentMode() {
        Optional<AgentResult> result = service.validatePlan(
                new ComputableGraph(nodes(3)),
                new AgentContext(Map.of(
                        "mode", "CHAT",
                        WorkflowBudgetService.WORKFLOW_BUDGET_KEY, Map.of("maxSteps", 2)
                ))
        );

        assertThat(result).isPresent();
        assertThat(result.get().details()).containsEntry("maxSteps", 2);
    }

    @Test
    void rejectsExecutionWhenDurationLimitIsExceeded() {
        ExecutionState state = ExecutionState.builder()
                .id(UUID.randomUUID())
                .status(ExecutionState.Status.RUNNING)
                .planSteps(nodes(1))
                .accumulatedContext(new HashMap<>(Map.of(
                        "mode", "AGENT",
                        WorkflowBudgetService.WORKFLOW_BUDGET_KEY, Map.of("maxDurationMs", 1_000)
                )))
                .executionHistory(new ArrayList<>())
                .currentStepIndex(0)
                .createdAt(OffsetDateTime.now().minusSeconds(3))
                .build();

        Optional<AgentResult> result = service.validateBeforeStep(state);

        assertThat(result).isPresent();
        assertThat(result.get().summary()).contains("duration");
        assertThat(result.get().details()).containsEntry("reason", "maxDurationExceeded");
    }

    private List<ComputableGraph.Node> nodes(int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> new ComputableGraph.Node("step-" + index, "agent-" + index, Map.of(), List.of()))
                .toList();
    }
}
