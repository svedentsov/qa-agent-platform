package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioBuilderPipelineStepResponse;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunTraceEvent;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunTraceEventRepository;
import com.svedentsov.qa.agentops.domain.scenariobuilder.entity.AgentOpsEvaluationRunStep;
import com.svedentsov.qa.agentops.domain.scenariobuilder.model.ScenarioBuilderStepStatus;
import com.svedentsov.qa.agentops.domain.scenariobuilder.repository.AgentOpsEvaluationRunStepRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.OffsetDateTime;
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
        AgentOpsScenarioPipelineService service = new AgentOpsScenarioPipelineService(
                null,
                null,
                new AgentOpsScenarioPipelineMappingService(),
                null
        );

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
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-05-21T10:00:00Z");
        List<AgentOpsEvaluationRunStep> savedSteps = new ArrayList<>();
        AgentOpsEvaluationRunStepRepository repository = mock(AgentOpsEvaluationRunStepRepository.class);
        AgentOpsRunTraceEventRepository traceEventRepository = mock(AgentOpsRunTraceEventRepository.class);
        AgentOpsScenarioPipelineService service = new AgentOpsScenarioPipelineService(
                repository,
                traceEventRepository,
                new AgentOpsScenarioPipelineMappingService(),
                new AgentOpsJsonService(new ObjectMapper())
        );

        when(traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(runId)).thenReturn(Flux.just(
                trace(runId, "user_input", "refund_case", "success", startedAt, 0, 0, "{}"),
                trace(runId, "agent_start", "registered_agent", "success", startedAt.plus(Duration.ofMillis(10)), 10, 0, "{}"),
                trace(runId, "error", "refund_case", "failed", startedAt.plus(Duration.ofMillis(50)), 50, 5,
                        "{\"scenarioCode\":\"refund_case\",\"errorMessage\":\"Агент вернул ошибку\"}")
        ));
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
                    assertThat(steps.get(0).status()).isEqualTo(ScenarioBuilderStepStatus.DONE.name());
                    assertThat(steps.get(1).status()).isEqualTo(ScenarioBuilderStepStatus.FAILED.name());
                    assertThat(steps.get(4).status()).isEqualTo(ScenarioBuilderStepStatus.FAILED.name());
                    assertThat(steps.get(5).stepKey()).isEqualTo("final_verdict");
                    assertThat(steps.get(5).status()).isEqualTo(ScenarioBuilderStepStatus.FAILED.name());
                    assertThat(steps.get(5).errorMessage()).isEqualTo("Агент вернул ошибку");
                })
                .verifyComplete();
    }

    @Test
    void shouldKeepBaselineStepSkippedWhenRuntimeEventIsSkipped() {
        UUID runId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-05-21T10:00:00Z");
        List<AgentOpsEvaluationRunStep> savedSteps = new ArrayList<>();
        AgentOpsEvaluationRunStepRepository repository = mock(AgentOpsEvaluationRunStepRepository.class);
        AgentOpsRunTraceEventRepository traceEventRepository = mock(AgentOpsRunTraceEventRepository.class);
        AgentOpsScenarioPipelineService service = new AgentOpsScenarioPipelineService(
                repository,
                traceEventRepository,
                new AgentOpsScenarioPipelineMappingService(),
                new AgentOpsJsonService(new ObjectMapper())
        );

        when(traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(runId)).thenReturn(Flux.just(
                trace(runId, "baseline_comparison", "Эталон не выбран", "skipped", startedAt, 0, 0,
                        "{\"missingReason\":\"Эталон не выбран\"}")
        ));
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

        StepVerifier.create(service.saveCompletedSteps(runId, true, true))
                .assertNext(steps -> {
                    assertThat(steps).hasSize(6);
                    assertThat(steps.get(4).stepKey()).isEqualTo("baseline_comparison");
                    assertThat(steps.get(4).status()).isEqualTo(ScenarioBuilderStepStatus.SKIPPED.name());
                })
                .verifyComplete();
    }

    @Test
    void shouldNotReturnTemplateStepsForRunWithoutPersistedRuntimeSteps() {
        UUID runId = UUID.randomUUID();
        AgentOpsEvaluationRunStepRepository repository = mock(AgentOpsEvaluationRunStepRepository.class);
        AgentOpsRunTraceEventRepository traceEventRepository = mock(AgentOpsRunTraceEventRepository.class);
        AgentOpsScenarioPipelineService service = new AgentOpsScenarioPipelineService(
                repository,
                traceEventRepository,
                new AgentOpsScenarioPipelineMappingService(),
                new AgentOpsJsonService(new ObjectMapper())
        );

        when(repository.findByRunIdOrderByStepOrderAsc(runId)).thenReturn(Flux.empty());

        StepVerifier.create(service.getRunSteps(runId))
                .assertNext(steps -> assertThat(steps).isEmpty())
                .verifyComplete();
    }

    private AgentOpsRunTraceEvent trace(
            UUID runId,
            String eventType,
            String name,
            String status,
            OffsetDateTime startedAt,
            long offsetMs,
            long durationMs,
            String payload
    ) {
        return AgentOpsRunTraceEvent.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .eventType(eventType)
                .name(name)
                .status(status)
                .startedAt(startedAt)
                .completedAt(startedAt.plus(Duration.ofMillis(durationMs)))
                .offsetMs(offsetMs)
                .durationMs(durationMs)
                .payload(Json.of(payload))
                .createdAt(startedAt)
                .build();
    }
}
