package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimePipelineExecutorTest {

    @Mock
    private AgentPipelineExecutionService orchestratorService;

    @Test
    void executeRequestsApprovalBeforeInvokingPipelineThatRequiresApproval() {
        AgentRuntimePipelineExecutor executor = executor();
        AgentRuntimeState state = state(pipeline("release-pipeline", true));
        UUID taskId = UUID.randomUUID();

        StepVerifier.create(executor.execute(
                        AgentRuntimeDecision.callPipeline("release-pipeline", Map.of("query", "deploy"), "needs approval"),
                        state,
                        taskId
                ))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("CALL_PIPELINE");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.PENDING_APPROVAL);
                    assertThat(observation.details())
                            .containsEntry("target", "release-pipeline")
                            .containsEntry("taskId", taskId.toString());
                })
                .verifyComplete();

        verify(orchestratorService, never()).runPipeline(eq("release-pipeline"), any(AgentContext.class), eq(taskId));
    }

    @Test
    void executeInvokesAvailablePipelineWithRuntimeContextFactory() {
        AgentRuntimePipelineExecutor executor = executor();
        AgentRuntimeState state = state(pipeline("release-pipeline", false));
        UUID taskId = UUID.randomUUID();
        when(orchestratorService.runPipeline(eq("release-pipeline"), any(AgentContext.class), eq(taskId)))
                .thenReturn(Mono.just(List.of(new AgentResult(
                        "release-step",
                        AgentResult.Status.SUCCESS,
                        "Stage summary",
                        Map.of("answer", "Pipeline finished")
                ))));

        StepVerifier.create(executor.execute(
                        AgentRuntimeDecision.callPipeline("release-pipeline", Map.of("query", "run"), "execute"),
                        state,
                        taskId
                ))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("release-pipeline");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("Pipeline finished");
                    assertThat(observation.details())
                            .containsEntry("pipelineName", "release-pipeline")
                            .containsEntry("stepCount", 1);
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runPipeline(eq("release-pipeline"), contextCaptor.capture(), eq(taskId));
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("runtimeContextCreated", true)
                .containsEntry("taskId", taskId);
    }

    private AgentRuntimePipelineExecutor executor() {
        return new AgentRuntimePipelineExecutor(
                orchestratorService,
                (capability, decision, state, taskId) -> Mono.just(new AgentRuntimeObservation(
                        "CALL_PIPELINE",
                        AgentRuntimeObservation.Status.PENDING_APPROVAL,
                        "Нужно подтверждение запуска конвейера.",
                        Map.of("target", capability.name(), "taskId", taskId.toString())
                )),
                (context, decision, taskId) -> new AgentContext(Map.of(
                        "runtimeContextCreated", true,
                        "target", decision.target(),
                        "taskId", taskId
                )),
                (observation, approvalSatisfied, approvalId, state) -> observation
        );
    }

    private AgentRuntimeState state(AgentCapability pipeline) {
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1,
                CapabilityProfile.AGENT,
                Instant.parse("2026-06-30T00:00:00Z"),
                List.of(pipeline),
                List.of()
        );
        return new AgentRuntimeState(null, null, catalog, List.of(), 0);
    }

    private AgentCapability pipeline(String name, boolean requiresApproval) {
        return new AgentCapability(
                name,
                AgentCapabilityType.PIPELINE,
                "Pipeline " + name,
                CapabilityProfile.AGENT,
                !requiresApproval,
                requiresApproval,
                requiresApproval,
                CapabilityAvailability.available(),
                Map.of("source", "test"),
                List.of("pipeline")
        );
    }
}
