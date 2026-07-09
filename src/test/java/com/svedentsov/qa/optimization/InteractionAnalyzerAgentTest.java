package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.dynamic.ExecutionStateRepository;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.optimization.model.InteractionAnalysisReport;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InteractionAnalyzerAgentTest {

    private final ExecutionStateRepository repository = mock(ExecutionStateRepository.class);
    private final InteractionAnalyzerAgent agent = new InteractionAnalyzerAgent(repository);

    @Test
    void handlesFailedExecutionsWithInvalidCurrentStepIndex() {
        ExecutionState failed = ExecutionState.builder()
                .status(ExecutionState.Status.FAILED)
                .currentStepIndex(2)
                .planSteps(List.of(new ComputableGraph.Node("step-1", "metrics-fetcher", Map.of(), List.of())))
                .build();

        when(repository.findAll()).thenReturn(Flux.just(failed));

        StepVerifier.create(agent.execute(new AgentContext(Map.of("query", "analyze"))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    InteractionAnalysisReport report = (InteractionAnalysisReport) result.data().get("interactionAnalysis");
                    assertThat(report.frequentFailures()).containsEntry("unknown", 1L);
                })
                .verifyComplete();
    }

    @Test
    void countsFailureAgainstCurrentStepWhenIndexIsValid() {
        ExecutionState failed = ExecutionState.builder()
                .status(ExecutionState.Status.FAILED)
                .currentStepIndex(1)
                .planSteps(List.of(
                        new ComputableGraph.Node("step-1", "metrics-fetcher", Map.of(), List.of()),
                        new ComputableGraph.Node("step-2", "chart-generator", Map.of(), List.of("step-1"))
                ))
                .build();

        when(repository.findAll()).thenReturn(Flux.just(failed));

        StepVerifier.create(agent.execute(new AgentContext(Map.of("query", "analyze"))))
                .assertNext(result -> {
                    InteractionAnalysisReport report = (InteractionAnalysisReport) result.data().get("interactionAnalysis");
                    assertThat(report.frequentFailures()).containsEntry("chart-generator", 1L);
                    assertThat(report.frequentPairs()).containsEntry("metrics-fetcher -> chart-generator", 1L);
                })
                .verifyComplete();
    }
}
