package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.autonomy.HealthMonitorScheduler;
import com.svedentsov.qa.shared.exception.PipelineContractException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PipelineSchedulerResultSemanticsTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("schedulerScenarios")
    void completesWhenEveryPipelineResultIsSuccessful(SchedulerScenario scenario) {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        when(orchestratorService.runPipeline(eq(scenario.pipelineName()), any(AgentContext.class)))
                .thenReturn(Mono.just(List.of(new AgentResult(
                        "successful-agent",
                        AgentResult.Status.SUCCESS,
                        "done",
                        Map.of()
                ))));

        StepVerifier.create(scenario.invoke(orchestratorService))
                .verifyComplete();

        verify(orchestratorService).runPipeline(eq(scenario.pipelineName()), any(AgentContext.class));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("schedulerScenarios")
    void emitsAnErrorWhenPipelineResultsContainFailure(SchedulerScenario scenario) {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        when(orchestratorService.runPipeline(eq(scenario.pipelineName()), any(AgentContext.class)))
                .thenReturn(Mono.just(List.of(
                        new AgentResult("successful-agent", AgentResult.Status.SUCCESS, "done", Map.of()),
                        new AgentResult("failing-agent", AgentResult.Status.FAILURE, "boom", Map.of())
                )));

        StepVerifier.create(scenario.invoke(orchestratorService))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(PipelineContractException.class)
                        .hasMessageContaining(scenario.pipelineName())
                        .hasMessageContaining("failing-agent")
                        .hasMessageContaining("boom"))
                .verify();

        verify(orchestratorService).runPipeline(eq(scenario.pipelineName()), any(AgentContext.class));
    }

    private static Stream<SchedulerScenario> schedulerScenarios() {
        return Stream.of(
                new SchedulerScenario(
                        "knowledge-curation-pipeline",
                        service -> new KnowledgeCurationScheduler(service).runScheduledCuration()
                ),
                new SchedulerScenario(
                        "knowledge-guardian-pipeline",
                        service -> new KnowledgeGuardianScheduler(service).runScheduledConsistencyCheck()
                ),
                new SchedulerScenario(
                        "health-monitor-pipeline",
                        service -> new HealthMonitorScheduler(service).runAutonomousHealthCheck()
                )
        );
    }

    private record SchedulerScenario(
            String pipelineName,
            Function<AgentPipelineExecutionService, Mono<Void>> invocation
    ) {
        private Mono<Void> invoke(AgentPipelineExecutionService service) {
            return invocation.apply(service);
        }

        @Override
        public String toString() {
            return pipelineName;
        }
    }
}
