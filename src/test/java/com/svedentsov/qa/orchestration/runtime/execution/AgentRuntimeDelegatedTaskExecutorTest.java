package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentSubtaskService;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeDelegatedTaskExecutorTest {

    @Mock
    private AgentSubtaskService subtaskService;

    @Test
    void executeDelegatesSystemAgentThroughSubtaskService() {
        AgentRuntimeDelegatedTaskExecutor executor = executor();
        AgentRuntimeState state = state(systemAgent("read-only-checklist"));
        UUID taskId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Проверь чек-лист"),
                "delegate"
        );
        AgentRuntimeObservation delegated = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Проверка завершена",
                Map.of("childExecutionId", UUID.randomUUID().toString())
        );
        when(subtaskService.delegate(decision, state, taskId, false, null)).thenReturn(Mono.just(delegated));

        StepVerifier.create(executor.execute(decision, state, taskId))
                .expectNext(delegated)
                .verifyComplete();

        verify(subtaskService).delegate(decision, state, taskId, false, null);
        verify(subtaskService, never()).delegateInBackground(decision, state, taskId, false, null);
        verify(subtaskService, never()).delegateParallel(decision, state, taskId, false, null);
    }

    @Test
    void explicitDelegationPreservesChildLinksAndTerminatesWithSynthesizedChildResult() {
        AgentRuntimeDelegatedTaskExecutor executor = executor();
        AgentRuntimeState state = state(systemAgent("root-cause-analyzer"));
        UUID taskId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer",
                Map.of(
                        "subtask", "Analyze the synthetic timeout incident",
                        "explicitDelegation", true,
                        "terminalAnswer", true,
                        "terminalAnswerReason", "EXPLICIT_DELEGATION_SUCCESS",
                        "terminalFailureReason", "EXPLICIT_DELEGATION_FAILURE"
                ),
                "explicit read-only delegation"
        );
        AgentRuntimeObservation delegated = new AgentRuntimeObservation(
                "subagent:root-cause-analyzer",
                AgentRuntimeObservation.Status.SUCCESS,
                "The synthetic timeout is caused by the exhausted connection pool.",
                Map.of(
                        "target", "root-cause-analyzer",
                        "parentExecutionId", taskId.toString(),
                        "childExecutionId", childExecutionId.toString(),
                        "trajectoryExecutionId", childExecutionId.toString()
                )
        );
        when(subtaskService.delegate(decision, state, taskId, false, null)).thenReturn(Mono.just(delegated));

        StepVerifier.create(executor.execute(decision, state, taskId))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo(delegated.summary());
                    assertThat(observation.details())
                            .containsEntry("target", "root-cause-analyzer")
                            .containsEntry("parentExecutionId", taskId.toString())
                            .containsEntry("childExecutionId", childExecutionId.toString())
                            .containsEntry("trajectoryExecutionId", childExecutionId.toString())
                            .containsEntry("terminalAnswer", true)
                            .containsEntry("terminalAnswerReason", "EXPLICIT_DELEGATION_SUCCESS")
                            .containsEntry("explicitDelegation", true)
                            .containsEntry("delegatedResultSynthesized", true)
                            .containsEntry("synthesisSource", "CHILD_FINAL_ANSWER");
                })
                .verifyComplete();

        verify(subtaskService).delegate(decision, state, taskId, false, null);
    }

    @Test
    void executeRoutesBackgroundDelegationToBackgroundService() {
        AgentRuntimeDelegatedTaskExecutor executor = executor();
        AgentRuntimeState state = state(systemAgent("read-only-checklist"));
        UUID taskId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Проверь поздний результат", "background", true),
                "background delegate"
        );
        AgentRuntimeObservation handle = new AgentRuntimeObservation(
                "DELEGATE_TASK",
                AgentRuntimeObservation.Status.SUCCESS,
                "Фоновая дочерняя задача запущена.",
                Map.of("background", true, "reentryExpected", true)
        );
        when(subtaskService.delegateInBackground(decision, state, taskId, false, null)).thenReturn(Mono.just(handle));

        StepVerifier.create(executor.execute(decision, state, taskId))
                .expectNext(handle)
                .verifyComplete();

        verify(subtaskService).delegateInBackground(decision, state, taskId, false, null);
        verify(subtaskService, never()).delegate(decision, state, taskId, false, null);
        verify(subtaskService, never()).delegateParallel(decision, state, taskId, false, null);
    }

    @Test
    void executeRoutesParallelDelegationToParallelService() {
        AgentRuntimeDelegatedTaskExecutor executor = executor();
        AgentRuntimeState state = state(
                systemAgent("read-only-checklist"),
                systemAgent("explainer")
        );
        UUID taskId = UUID.randomUUID();
        String checklistSubtask = "Create a read-only verification checklist for the synthetic timeout incident.";
        String explainerSubtask = "Explain the likely cause and evidence limits for the synthetic timeout incident.";
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of(
                        "parallel", true,
                        "targets", List.of("read-only-checklist", "explainer"),
                        "subtasks", Map.of(
                                "read-only-checklist", checklistSubtask,
                                "explainer", explainerSubtask
                        )
                ),
                "parallel fanout"
        );
        AgentRuntimeObservation aggregate = new AgentRuntimeObservation(
                "DELEGATE_TASK",
                AgentRuntimeObservation.Status.SUCCESS,
                "Результаты параллельно делегированных подагентов.",
                Map.of("parallel", true, "targetCount", 2)
        );
        when(subtaskService.delegateParallel(decision, state, taskId, false, null)).thenReturn(Mono.just(aggregate));

        StepVerifier.create(executor.execute(decision, state, taskId))
                .expectNext(aggregate)
                .verifyComplete();

        verify(subtaskService).delegateParallel(decision, state, taskId, false, null);
        verify(subtaskService, never()).delegate(decision, state, taskId, false, null);
        verify(subtaskService, never()).delegateInBackground(decision, state, taskId, false, null);
    }

    @Test
    void executeRejectsUnavailableDelegationTargetBeforeSubtaskService() {
        AgentRuntimeDelegatedTaskExecutor executor = executor();
        AgentRuntimeState state = state(systemAgent("read-only-checklist"));
        UUID taskId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "missing-agent",
                Map.of("subtask", "Проверь цель"),
                "delegate"
        );

        StepVerifier.create(executor.execute(decision, state, taskId))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.capabilityName()).isEqualTo("missing-agent");
                    assertThat(observation.summary()).contains("недоступен");
                    assertThat(observation.details()).containsEntry("target", "missing-agent");
                })
                .verifyComplete();

        verify(subtaskService, never()).delegate(decision, state, taskId, false, null);
        verify(subtaskService, never()).delegateInBackground(decision, state, taskId, false, null);
        verify(subtaskService, never()).delegateParallel(decision, state, taskId, false, null);
    }

    private AgentRuntimeDelegatedTaskExecutor executor() {
        return new AgentRuntimeDelegatedTaskExecutor(
                subtaskService,
                (capability, decision, state, taskId) -> Mono.just(new AgentRuntimeObservation(
                        "DELEGATE_TASK",
                        AgentRuntimeObservation.Status.PENDING_APPROVAL,
                        "Нужно подтверждение делегирования.",
                        Map.of("target", capability.name(), "taskId", taskId.toString())
                )),
                (observation, approvalSatisfied, approvalId, state) -> observation
        );
    }

    private AgentRuntimeState state(AgentCapability... capabilities) {
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1,
                CapabilityProfile.AGENT,
                Instant.parse("2026-06-30T00:00:00Z"),
                List.of(capabilities),
                List.of()
        );
        return new AgentRuntimeState(null, null, catalog, List.of(), 0);
    }

    private AgentCapability systemAgent(String name) {
        return new AgentCapability(
                name,
                AgentCapabilityType.SYSTEM_AGENT,
                "System agent " + name,
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of("source", "test"),
                List.of("agent")
        );
    }
}
