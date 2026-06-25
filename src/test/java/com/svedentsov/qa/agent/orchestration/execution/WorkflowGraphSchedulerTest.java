package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.shared.exception.ProcessingException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowGraphSchedulerTest {

    private final WorkflowGraphScheduler scheduler = new WorkflowGraphScheduler();

    @Test
    void ordersStepsTopologicallyWhenDependenciesAreListedLater() {
        ComputableGraph graph = new ComputableGraph(List.of(
                node("step-2", "consumer", List.of("step-1")),
                node("step-1", "producer", List.of()),
                node("step-3", "reporter", List.of("step-2"))
        ));

        ComputableGraph scheduled = scheduler.schedule(graph);

        assertThat(scheduled.nodes())
                .extracting(ComputableGraph.Node::id)
                .containsExactly("step-1", "step-2", "step-3");
    }

    @Test
    void rejectsMissingDependency() {
        ComputableGraph graph = new ComputableGraph(List.of(
                node("step-1", "consumer", List.of("missing-step"))
        ));

        assertThatThrownBy(() -> scheduler.schedule(graph))
                .isInstanceOf(ProcessingException.class)
                .hasMessageContaining("missing dependency 'missing-step'");
    }

    @Test
    void rejectsDependencyCycle() {
        ComputableGraph graph = new ComputableGraph(List.of(
                node("step-1", "first", List.of("step-2")),
                node("step-2", "second", List.of("step-1"))
        ));

        assertThatThrownBy(() -> scheduler.schedule(graph))
                .isInstanceOf(ProcessingException.class)
                .hasMessageContaining("cycle");
    }

    private ComputableGraph.Node node(String id, String agentName, List<String> dependencies) {
        return new ComputableGraph.Node(id, agentName, Map.of(), dependencies);
    }
}
