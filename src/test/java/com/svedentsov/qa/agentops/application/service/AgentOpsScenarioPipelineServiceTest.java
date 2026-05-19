package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderPipelineStepResponse;
import com.svedentsov.qa.agentops.domain.scenariobuilder.entity.AgentOpsEvaluationRunStep;
import com.svedentsov.qa.agentops.domain.scenariobuilder.model.ScenarioBuilderStepStatus;
import com.svedentsov.qa.agentops.domain.scenariobuilder.repository.AgentOpsEvaluationRunStepRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentOpsScenarioPipelineServiceTest {

    @Test
    void shouldSkipBaselineStepWhenBaselineComparisonDisabled() {
        AgentOpsScenarioPipelineService service = new AgentOpsScenarioPipelineService(null, null);

        List<ScenarioBuilderPipelineStepResponse> steps = service.defaultPipeline(
                UUID.randomUUID(),
                false,
                ScenarioBuilderStepStatus.PENDING
        );

        assertThat(steps).hasSize(6);
        assertThat(steps.get(4).stepKey()).isEqualTo("baseline_comparison");
        assertThat(steps.get(4).status()).isEqualTo(ScenarioBuilderStepStatus.SKIPPED.name());
        assertThat(steps.get(5).status()).isEqualTo(ScenarioBuilderStepStatus.PENDING.name());
    }

    @Test
    void shouldPersistCompletedStepsAndMarkFinalVerdictFailed() {
        UUID runId = UUID.randomUUID();
        List<AgentOpsEvaluationRunStep> savedSteps = new ArrayList<>();
        AgentOpsEvaluationRunStepRepository repository = mock(AgentOpsEvaluationRunStepRepository.class);
        AgentOpsScenarioPipelineService service = new AgentOpsScenarioPipelineService(
                repository,
                new AgentOpsJsonService(new ObjectMapper())
        );

        when(repository.deleteByRunId(runId)).thenReturn(Mono.just(0));
        when(repository.save(any(AgentOpsEvaluationRunStep.class))).thenAnswer(invocation -> {
            AgentOpsEvaluationRunStep step = invocation.getArgument(0);
            savedSteps.add(step);
            return Mono.just(step);
        });
        when(repository.findByRunIdOrderByStepOrderAsc(runId)).thenReturn(Flux.defer(() -> Flux.fromIterable(
                savedSteps.stream()
                        .sorted(Comparator.comparingInt(AgentOpsEvaluationRunStep::getStepOrder))
                        .toList()
        )));

        StepVerifier.create(service.saveCompletedSteps(runId, true, false))
                .assertNext(steps -> {
                    assertThat(steps).hasSize(6);
                    assertThat(steps.get(4).status()).isEqualTo(ScenarioBuilderStepStatus.DONE.name());
                    assertThat(steps.get(5).stepKey()).isEqualTo("final_verdict");
                    assertThat(steps.get(5).status()).isEqualTo(ScenarioBuilderStepStatus.FAILED.name());
                    assertThat(steps.get(5).errorMessage()).isEqualTo("Проверочный запуск завершился с ошибочным статусом.");
                })
                .verifyComplete();
    }
}
