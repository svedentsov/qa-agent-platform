package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentSubtaskServiceTest {

    @Test
    void rejectsDelegationWhenChildRuntimeIsUnavailable() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentSubtaskService service = service(orchestratorService, null, null);
        UUID parentExecutionId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer",
                Map.of("subtask", "Find likely cause", "inputRefs", List.of("logs")),
                "needs specialist"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(sessionId),
                new AgentContext(UUID.randomUUID(), "trace-1", Map.of(
                        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT",
                        "authorizedReadScopes", List.of("project:read"),
                        "query", "Parent query"
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );

        StepVerifier.create(service.delegate(decision, state, parentExecutionId))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("DELEGATE_TASK");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary()).contains("Дочерняя среда выполнения агентского режима недоступна");
                    assertThat(observation.details())
                            .containsEntry("target", "root-cause-analyzer")
                            .containsEntry("parentExecutionId", parentExecutionId.toString())
                            .containsEntry("childRuntimeUnavailable", true)
                            .containsEntry("legacyChildFallbackRemoved", true)
                            .containsKey("childExecutionId");
                })
                .verifyComplete();

        verifyNoInteractions(orchestratorService);
    }

    @Test
    void delegatesThroughChildRuntimeWhenRuntimeServiceIsAvailable() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeTrajectoryService trajectoryService = mock(AgentRuntimeTrajectoryService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = service(orchestratorService, runtimeServiceProvider, trajectoryService);
        UUID parentExecutionId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeCorrelationIds parentCorrelation = correlation(sessionId, parentExecutionId);
        String delegatedSubtask = "use delegate task target root-cause-analyzer background child result reentry async delegation for Find likely cause via subagent";
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer",
                Map.of("subtask", delegatedSubtask, "inputRefs", List.of("logs")),
                "needs specialist"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(sessionId),
                 new AgentContext(UUID.randomUUID(), "trace-1", Map.of(
                         AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT",
                         "authorizedReadScopes", List.of("project:read"),
                         AgentRuntimeCorrelationIds.CONTEXT_KEY, parentCorrelation
                 )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );
        when(runtimeServiceProvider.getIfAvailable()).thenReturn(runtimeService);
        when(runtimeService.run(any(), any(), any()))
                .thenReturn(Mono.just(new AgentRuntimeResult(
                        "Child final answer",
                        false,
                        List.of(new AgentRuntimeObservation(
                                "root-cause-analyzer",
                                AgentRuntimeObservation.Status.SUCCESS,
                                "Likely cause found",
                                Map.of()
                        )),
                        List.of(Map.of("event", "agent_runtime_final_answer")),
                        null,
                        java.util.List.of()
                )));
        when(trajectoryService.recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.delegate(decision, state, parentExecutionId))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("subagent:root-cause-analyzer");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("Child final answer");
                    assertThat(observation.details()).containsEntry("childRuntime", true);
                    assertThat(observation.details()).containsEntry("completed", true);
                    assertThat(observation.details()).containsEntry("traceEventCount", 1);
                    assertThat(observation.details())
                            .containsEntry("hasVerifiableHandle", true)
                            .containsEntry("childResultSelfReportOnly", false);
                    assertThat(observation.details().get("verifiableHandleKeys").toString())
                            .contains("childExecutionId", "trajectoryExecutionId");
                })
                .verifyComplete();

        ArgumentCaptor<com.svedentsov.qa.orchestration.dto.UniversalRequest> requestCaptor =
                ArgumentCaptor.forClass(com.svedentsov.qa.orchestration.dto.UniversalRequest.class);
        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        ArgumentCaptor<UUID> childExecutionCaptor = ArgumentCaptor.forClass(UUID.class);
        verify(runtimeService).run(
                requestCaptor.capture(), contextCaptor.capture(), childExecutionCaptor.capture());
        assertThat(requestCaptor.getValue().mode()).isEqualTo(InteractionMode.AGENT);
        assertThat(requestCaptor.getValue().query())
                .contains("root-cause-analyzer")
                .contains("Find likely cause")
                .doesNotContain("Delegated subtask")
                .doesNotContain("delegate task")
                .doesNotContain("subagent")
                .doesNotContain("target root-cause-analyzer")
                .doesNotContain("background child")
                .doesNotContain("result reentry")
                .doesNotContain("async delegation");
        assertThat(requestCaptor.getValue().agentMentions()).singleElement()
                .satisfies(mention -> {
                    assertThat(mention.id()).isEqualTo("root-cause-analyzer");
                    assertThat(mention.name()).isEqualTo("root-cause-analyzer");
                });
        assertThat(contextCaptor.getValue().payload())
                .containsEntry(AgentSubtaskService.DELEGATED_RUNTIME_KEY, true)
                .containsEntry(AgentSubtaskService.DELEGATION_DEPTH_KEY, 1)
                .containsEntry(AgentSubtaskService.MAX_DELEGATION_DEPTH_KEY, 1)
                .containsEntry("subtask", delegatedSubtask)
                .doesNotContainKey("query");
        AgentRuntimeCorrelationIds childCorrelation =
                AgentRuntimeCorrelationIds.from(contextCaptor.getValue());
        assertThat(childCorrelation.executionId()).isEqualTo(childExecutionCaptor.getValue());
        assertThat(childCorrelation.runId())
                .isNotEqualTo(parentCorrelation.runId())
                .isNotEqualTo(childCorrelation.executionId());
        verify(orchestratorService, never()).runSingleAgent(any(), any());
    }

    @Test
    void rejectsDelegationWithoutTargetWithTypedDetails() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = service(orchestratorService, runtimeServiceProvider, null);
        AgentRuntimeState state = new AgentRuntimeState(
                request(UUID.randomUUID()),
                new AgentContext(UUID.randomUUID(), "trace-missing-target", Map.of()),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );

        StepVerifier.create(service.delegate(AgentRuntimeDecision.delegateTask("", Map.of(), "missing target"), state, UUID.randomUUID()))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("DELEGATE_TASK");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.details())
                            .containsEntry("decisionType", "DELEGATE_TASK")
                            .doesNotContainKey("target");
                })
                .verifyComplete();

        verifyNoInteractions(runtimeServiceProvider, runtimeService, orchestratorService);
    }

    @Test
    void returnsTypedFailureWhenChildRuntimeFails() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = service(orchestratorService, runtimeServiceProvider, null);
        UUID parentExecutionId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer",
                Map.of("subtask", "Find likely cause"),
                "runtime error"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(UUID.randomUUID()),
                new AgentContext(UUID.randomUUID(), "trace-runtime-error", Map.of(
                        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT"
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );
        when(runtimeServiceProvider.getIfAvailable()).thenReturn(runtimeService);
        when(runtimeService.run(any(), any(), any()))
                .thenReturn(Mono.error(new IllegalStateException("child boom")));

        StepVerifier.create(service.delegate(decision, state, parentExecutionId))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("subagent:root-cause-analyzer");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary())
                            .contains("IllegalStateException", "diagnostic=runtime-error-")
                            .doesNotContain("child boom");
                    assertThat(observation.details())
                            .containsEntry("target", "root-cause-analyzer")
                            .containsEntry("parentExecutionId", parentExecutionId.toString())
                            .containsEntry("errorType", "IllegalStateException")
                            .containsKey("childExecutionId");
                })
                .verifyComplete();

        verify(orchestratorService, never()).runSingleAgent(any(), any());
    }

    @Test
    void propagatesApprovedDelegationToChildRuntimeContext() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = service(orchestratorService, runtimeServiceProvider, null);
        UUID parentExecutionId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "data-subset-masker",
                Map.of("subtask", "Mask a safe local sample"),
                "approved delegated side effect"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(UUID.randomUUID()),
                new AgentContext(UUID.randomUUID(), "trace-approval", Map.of(
                        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT"
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );
        when(runtimeServiceProvider.getIfAvailable()).thenReturn(runtimeService);
        when(runtimeService.run(any(), any(), any()))
                .thenReturn(Mono.just(new AgentRuntimeResult(
                        "Masking finished",
                        false,
                        List.of(new AgentRuntimeObservation(
                                "data-subset-masker",
                                AgentRuntimeObservation.Status.SUCCESS,
                                "Masking finished",
                                Map.of()
                        )),
                        List.of(Map.of("event", "agent_runtime_final_answer")),
                        null,
                        java.util.List.of()
                )));

        StepVerifier.create(service.delegate(decision, state, parentExecutionId, true, "approval-123"))
                .assertNext(observation -> assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS))
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(runtimeService).run(any(), contextCaptor.capture(), any());
        assertThat(contextCaptor.getValue().payload())
                .containsEntry(AgentSubtaskService.DELEGATED_APPROVAL_SATISFIED_KEY, true)
                .containsEntry(AgentSubtaskService.DELEGATED_APPROVAL_TARGET_KEY, "data-subset-masker")
                .containsEntry(AgentSubtaskService.DELEGATED_APPROVAL_ID_KEY, "approval-123");
    }

    @Test
    void delegatesBackgroundChildAndPublishesLateReentry() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        AgentRuntimeTrajectoryService trajectoryService = mock(AgentRuntimeTrajectoryService.class);
        AgentBackgroundChildResultReentryService reentryService = mock(AgentBackgroundChildResultReentryService.class);
        OrchestrationIdSource ids = testIds();
        UUID expectedChildExecutionId = new UUID(0L, 1L);
        AgentAsyncDelegationRegistry asyncDelegationRegistry = registry(4, ids);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = new AgentSubtaskService(
                orchestratorService,
                runtimeServiceProvider,
                trajectoryService,
                reentryService,
                asyncDelegationRegistry,
                ids
        );
        UUID parentExecutionId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Run background checklist", "background", true),
                "late result"
        );
        UUID requestSessionId = UUID.randomUUID();
        AgentRuntimeCorrelationIds parentCorrelation = correlation(
                requestSessionId, parentExecutionId);
        AgentRuntimeState state = new AgentRuntimeState(
                request(requestSessionId),
                new AgentContext(null, null, Map.of(
                        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT",
                        AgentRuntimeCorrelationIds.CONTEXT_KEY, parentCorrelation
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );
        when(runtimeServiceProvider.getIfAvailable()).thenReturn(runtimeService);
        when(runtimeService.run(any(), any(), any()))
                .thenReturn(Mono.just(new AgentRuntimeResult(
                        "Late checklist finished",
                        false,
                        List.of(new AgentRuntimeObservation(
                                "read-only-checklist",
                                AgentRuntimeObservation.Status.SUCCESS,
                                "Late checklist finished",
                                Map.of()
                        )),
                        List.of(Map.of("event", "agent_runtime_final_answer")),
                        null,
                        java.util.List.of()
                )));
        when(trajectoryService.recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Mono.empty());
        when(reentryService.publish(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        final String[] asyncDelegationHandleId = new String[1];
        StepVerifier.create(service.delegateInBackground(decision, state, parentExecutionId, false, null))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("DELEGATE_TASK");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).contains("Фоновая дочерняя задача запущена");
                    assertThat(observation.summary())
                            .contains("Дескриптор:")
                            .contains("Статус: выполняется")
                            .contains("Результат будет добавлен в этот чат");
                    assertThat(observation.messageContent())
                            .contains("Дескриптор:")
                            .contains("Статус: выполняется");
                    assertThat(observation.details())
                            .containsEntry("background", true)
                            .containsEntry("reentryExpected", true)
                            .containsEntry("target", "read-only-checklist")
                            .containsEntry("childExecutionId", expectedChildExecutionId.toString())
                            .containsEntry("asyncDelegationStatus", AgentAsyncDelegationRegistry.Status.RUNNING.name())
                            .containsEntry("capacityDecision", "ACCEPTED")
                            .containsEntry("notificationPolicy", "append_late_result_to_parent_chat");
                    asyncDelegationHandleId[0] = observation.details().get("asyncDelegationHandleId").toString();
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> childContextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        ArgumentCaptor<UUID> childExecutionCaptor = ArgumentCaptor.forClass(UUID.class);
        verify(runtimeService, timeout(1000)).run(
                any(), childContextCaptor.capture(), childExecutionCaptor.capture());
        AgentRuntimeCorrelationIds childCorrelation =
                AgentRuntimeCorrelationIds.from(childContextCaptor.getValue());
        assertThat(childCorrelation.executionId())
                .isEqualTo(childExecutionCaptor.getValue())
                .isEqualTo(expectedChildExecutionId);
        assertThat(childCorrelation.runId())
                .isNotEqualTo(parentCorrelation.runId())
                .isNotEqualTo(childCorrelation.executionId());
        verify(reentryService, timeout(1000)).publish(
                eq(decision),
                eq(state),
                eq(parentExecutionId),
                eq(expectedChildExecutionId),
                eq(UUID.fromString(asyncDelegationHandleId[0])),
                eq("read-only-checklist"),
                any(AgentRuntimeObservation.class)
        );
        AgentAsyncDelegationRegistry.Entry completedEntry = awaitAsyncDelegationStatus(
                asyncDelegationRegistry,
                UUID.fromString(asyncDelegationHandleId[0]),
                AgentAsyncDelegationRegistry.Status.SUCCEEDED
        );
        assertThat(completedEntry).isNotNull();
        assertThat(completedEntry.status()).isEqualTo(AgentAsyncDelegationRegistry.Status.SUCCEEDED);
        assertThat(completedEntry.childExecutionId()).isEqualTo(expectedChildExecutionId);
        assertThat(completedEntry.metadata())
                .containsEntry("notificationPolicy", "append_late_result_to_parent_chat")
                .containsEntry("sessionId", requestSessionId.toString());
        verify(orchestratorService, never()).runSingleAgent(any(), any());
    }

    @Test
    void revokedLeaseStopsDetachedChildBeforeItsRuntimeStarts() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        OrchestrationIdSource ids = testIds();
        AgentAsyncDelegationRegistry asyncDelegationRegistry = registry(4, ids);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = new AgentSubtaskService(
                orchestratorService,
                runtimeServiceProvider,
                null,
                null,
                asyncDelegationRegistry,
                ids);
        BackgroundAuthorizationService authorization = mock(BackgroundAuthorizationService.class);
        BackgroundAuthorizationLease accessLease = mock(BackgroundAuthorizationLease.class);
        service.configureBackgroundAuthorization(authorization);
        when(authorization.authorizeStreamingSideEffect(eq(accessLease), any()))
                .thenReturn(Flux.error(new StaleBackgroundAuthorizationException()));
        when(runtimeServiceProvider.getIfAvailable()).thenReturn(runtimeService);
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Run background checklist", "background", true),
                "late result");
        UUID parentExecutionId = UUID.randomUUID();
        AgentRuntimeState state = new AgentRuntimeState(
                request(UUID.randomUUID()),
                new AgentContext(null, null, Map.of(
                        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT")),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0);
        AtomicReference<UUID> handleId = new AtomicReference<>();

        StepVerifier.create(service.delegateInBackground(decision, state, parentExecutionId, false, null)
                        .contextWrite(context -> context.put(BackgroundAuthorizationLease.class, accessLease)))
                .assertNext(observation -> handleId.set(UUID.fromString(
                        observation.details().get("asyncDelegationHandleId").toString())))
                .verifyComplete();

        AgentAsyncDelegationRegistry.Entry failed = awaitAsyncDelegationStatus(
                asyncDelegationRegistry,
                handleId.get(),
                AgentAsyncDelegationRegistry.Status.FAILED);
        assertThat(failed).isNotNull();
        assertThat(failed.status()).isEqualTo(AgentAsyncDelegationRegistry.Status.FAILED);
        verify(authorization, timeout(1000)).authorizeStreamingSideEffect(eq(accessLease), any());
        verifyNoInteractions(runtimeService);
    }

    @Test
    void cancelsBackgroundChildBeforeDelayedRuntimeStarts() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        AgentRuntimeTrajectoryService trajectoryService = mock(AgentRuntimeTrajectoryService.class);
        AgentBackgroundChildResultReentryService reentryService = mock(AgentBackgroundChildResultReentryService.class);
        OrchestrationIdSource ids = testIds();
        AgentAsyncDelegationRegistry asyncDelegationRegistry = registry(4, ids);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = new AgentSubtaskService(
                orchestratorService,
                runtimeServiceProvider,
                trajectoryService,
                reentryService,
                asyncDelegationRegistry,
                ids
        );
        UUID parentExecutionId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of(
                        "subtask", "Run cancellable background checklist",
                        "background", true,
                        "runtimeHoldMs", 5_000
                ),
                "late result"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(UUID.randomUUID()),
                new AgentContext(UUID.randomUUID(), null, Map.of(
                        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT"
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );
        when(runtimeServiceProvider.getIfAvailable()).thenReturn(runtimeService);
        when(runtimeService.run(any(), any(), any()))
                .thenReturn(Mono.just(new AgentRuntimeResult(
                        "Late checklist finished",
                        false,
                        List.of(new AgentRuntimeObservation(
                                "read-only-checklist",
                                AgentRuntimeObservation.Status.SUCCESS,
                                "Late checklist finished",
                                Map.of()
                        )),
                        List.of(Map.of("event", "agent_runtime_final_answer")),
                        null,
                        java.util.List.of()
                )));

        final String[] asyncDelegationHandleId = new String[1];
        StepVerifier.create(service.delegateInBackground(decision, state, parentExecutionId, false, null))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).contains("Фоновая дочерняя задача запущена");
                    assertThat(observation.details())
                            .containsEntry("background", true)
                            .containsEntry("asyncDelegationStatus", AgentAsyncDelegationRegistry.Status.RUNNING.name())
                            .containsEntry("capacityDecision", "ACCEPTED");
                    asyncDelegationHandleId[0] = observation.details().get("asyncDelegationHandleId").toString();
                })
                .verifyComplete();

        UUID handleId = UUID.fromString(asyncDelegationHandleId[0]);
        asyncDelegationRegistry.cancel(handleId, "Фоновый дочерний запуск отменен через UI доски задач.");
        AgentAsyncDelegationRegistry.Entry cancelledEntry = awaitAsyncDelegationStatus(
                asyncDelegationRegistry,
                handleId,
                AgentAsyncDelegationRegistry.Status.CANCELLED
        );
        assertThat(cancelledEntry).isNotNull();
        assertThat(cancelledEntry.failureReason()).isEqualTo("Фоновый дочерний запуск отменен через UI доски задач.");

        LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(300));
        verify(runtimeService, never()).run(any(), any(), any());
        verify(trajectoryService, never()).recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList());
        verify(reentryService, never()).publish(any(), any(), any(), any(), any(), any(), any());
        verify(orchestratorService, never()).runSingleAgent(any(), any());
    }

    @Test
    void rejectsBackgroundDelegationWhenAsyncRegistryCapacityIsExhausted() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        AgentBackgroundChildResultReentryService reentryService = mock(AgentBackgroundChildResultReentryService.class);
        OrchestrationIdSource ids = testIds();
        AgentAsyncDelegationRegistry asyncDelegationRegistry = registry(0, ids);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = new AgentSubtaskService(
                orchestratorService,
                runtimeServiceProvider,
                null,
                reentryService,
                asyncDelegationRegistry,
                ids
        );
        UUID parentExecutionId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Run background checklist", "background", true),
                "late result"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(UUID.randomUUID()),
                new AgentContext(UUID.randomUUID(), null, Map.of(
                        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT"
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );
        when(runtimeServiceProvider.getIfAvailable()).thenReturn(runtimeService);

        StepVerifier.create(service.delegateInBackground(decision, state, parentExecutionId, false, null))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("DELEGATE_TASK");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.details())
                            .containsEntry("background", true)
                            .containsEntry("capacityDecision", "REJECTED")
                            .containsEntry("asyncDelegationStatus", AgentAsyncDelegationRegistry.Status.REJECTED.name())
                            .containsEntry("rejectionReason", "BACKGROUND_CAPACITY_EXCEEDED");
                    assertThat(observation.details()).containsKey("asyncDelegationHandleId");
                })
                .verifyComplete();

        verify(runtimeService, never()).run(any(), any(), any());
        verify(reentryService, never()).publish(any(), any(), any(), any(), any(), any(), any());
        verify(orchestratorService, never()).runSingleAgent(any(), any());
        assertThat(asyncDelegationRegistry.listByParent(parentExecutionId))
                .singleElement()
                .satisfies(entry -> assertThat(entry.status()).isEqualTo(AgentAsyncDelegationRegistry.Status.REJECTED));
    }

    @Test
    void rejectsBackgroundDelegationAtMaxDepthBeforeRegistryAndRuntimeCall() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        AgentBackgroundChildResultReentryService reentryService = mock(AgentBackgroundChildResultReentryService.class);
        OrchestrationIdSource ids = testIds();
        AgentAsyncDelegationRegistry asyncDelegationRegistry = registry(4, ids);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = new AgentSubtaskService(
                orchestratorService,
                runtimeServiceProvider,
                null,
                reentryService,
                asyncDelegationRegistry,
                ids
        );
        UUID parentExecutionId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Nested background checklist", "background", true),
                "nested background"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(UUID.randomUUID()),
                new AgentContext(UUID.randomUUID(), "trace-background-depth", Map.of(
                        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT",
                        AgentSubtaskService.DELEGATION_DEPTH_KEY, 1
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );

        StepVerifier.create(service.delegateInBackground(decision, state, parentExecutionId, false, null))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("DELEGATE_TASK");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary()).contains("лимит глубины");
                    assertThat(observation.details())
                            .containsEntry("target", "read-only-checklist")
                            .containsEntry("parentExecutionId", parentExecutionId.toString())
                            .containsEntry("delegationDepth", 1)
                            .containsEntry("maxDelegationDepth", 1);
                })
                .verifyComplete();

        assertThat(asyncDelegationRegistry.listByParent(parentExecutionId)).isEmpty();
        verifyNoInteractions(runtimeServiceProvider, runtimeService, reentryService, orchestratorService);
    }

    @Test
    void rejectsLeafChildDelegationByPolicyBeforeRuntimeCall() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = service(orchestratorService, runtimeServiceProvider, null);
        UUID parentExecutionId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer",
                Map.of("subtask", "Try nested delegation"),
                "leaf should not delegate"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(UUID.randomUUID()),
                new AgentContext(UUID.randomUUID(), "trace-leaf", Map.of(
                        AgentDelegationPolicy.ROLE_KEY, AgentDelegationPolicy.ROLE_LEAF
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );

        StepVerifier.create(service.delegate(decision, state, parentExecutionId))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("DELEGATE_TASK");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.details())
                            .containsEntry("delegationPolicyBlocked", true)
                            .containsEntry("currentRole", AgentDelegationPolicy.ROLE_LEAF)
                            .containsEntry("target", "root-cause-analyzer")
                            .containsEntry("rawPromptIncluded", false);
                })
                .verifyComplete();

        verify(runtimeService, never()).run(any(), any(), any());
        verify(orchestratorService, never()).runSingleAgent(any(), any());
    }

    @Test
    void rejectsParallelDelegationAtMaxDepthBeforeChildRuntimeCalls() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        AgentRuntimeTrajectoryService trajectoryService = mock(AgentRuntimeTrajectoryService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = service(orchestratorService, runtimeServiceProvider, trajectoryService);
        UUID parentExecutionId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of(
                        "parallel", true,
                        "targets", List.of("read-only-checklist", "read-only-checklist"),
                        "subtasks", List.of("Nested first checklist", "Nested second checklist")
                ),
                "nested parallel"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(UUID.randomUUID()),
                new AgentContext(UUID.randomUUID(), "trace-parallel-depth", Map.of(
                        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT",
                        AgentSubtaskService.DELEGATION_DEPTH_KEY, 1
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );

        StepVerifier.create(service.delegateParallel(decision, state, parentExecutionId, false, null))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("DELEGATE_TASK");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary()).contains("лимит глубины");
                    assertThat(observation.details())
                            .containsEntry("parallel", true)
                            .containsEntry("parentExecutionId", parentExecutionId.toString())
                            .containsEntry("delegationDepth", 1)
                            .containsEntry("maxDelegationDepth", 1);
                    assertThat(observation.details().get("targets"))
                            .isEqualTo(List.of("read-only-checklist", "read-only-checklist"));
                })
                .verifyComplete();

        verifyNoInteractions(runtimeServiceProvider, runtimeService, trajectoryService, orchestratorService);
    }

    @Test
    void delegatesParallelChildrenAndAggregatesObservations() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        AgentRuntimeTrajectoryService trajectoryService = mock(AgentRuntimeTrajectoryService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = service(orchestratorService, runtimeServiceProvider, trajectoryService);
        UUID parentExecutionId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeCorrelationIds parentCorrelation = correlation(sessionId, parentExecutionId);
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of(
                        "parallel", true,
                        "targets", List.of("read-only-checklist", "read-only-checklist"),
                        "subtasks", List.of("First checklist", "Second checklist")
                ),
                "parallel read-only fanout"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(sessionId),
                new AgentContext(UUID.randomUUID(), "trace-parallel", Map.of(
                        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT",
                        AgentRuntimeCorrelationIds.CONTEXT_KEY, parentCorrelation
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );
        when(runtimeServiceProvider.getIfAvailable()).thenReturn(runtimeService);
        when(runtimeService.run(any(), any(), any())).thenAnswer(invocation -> {
            AgentContext context = invocation.getArgument(1);
            String subtask = context.payload().get("subtask").toString();
            return Mono.just(new AgentRuntimeResult(
                    subtask + " finished",
                    false,
                    List.of(new AgentRuntimeObservation(
                            "read-only-checklist",
                            AgentRuntimeObservation.Status.SUCCESS,
                            subtask + " finished",
                            Map.of()
                    )),
                    List.of(Map.of("event", "agent_runtime_final_answer")),
                    null,
                    java.util.List.of()
            ));
        });
        when(trajectoryService.recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.delegateParallel(decision, state, parentExecutionId, false, null))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("DELEGATE_TASK");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary())
                            .contains("Результаты параллельно делегированных подагентов:")
                            .contains("First checklist finished")
                            .contains("Second checklist finished");
                    assertThat(observation.details())
                            .containsEntry("parallel", true)
                            .containsEntry("targetCount", 2)
                            .containsEntry("successCount", 2L)
                            .containsEntry("failureCount", 0L);
                    assertThat((List<?>) observation.details().get("childResults"))
                            .hasSize(2)
                            .allSatisfy(result -> {
                                assertThat(result).isInstanceOf(Map.class);
                                Map<?, ?> map = (Map<?, ?>) result;
                                assertThat(map.get("hasVerifiableHandle")).isEqualTo(true);
                                assertThat(map.get("verifiableHandleKeys").toString())
                                        .contains("childExecutionId", "trajectoryExecutionId");
                            });
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        ArgumentCaptor<UUID> executionCaptor = ArgumentCaptor.forClass(UUID.class);
        verify(runtimeService, org.mockito.Mockito.times(2)).run(
                any(), contextCaptor.capture(), executionCaptor.capture());
        assertThat(contextCaptor.getAllValues())
                .extracting(context -> context.payload().get("subtask"))
                .containsExactlyInAnyOrder("First checklist", "Second checklist");
        List<UUID> childRunIds = new java.util.ArrayList<>();
        for (int index = 0; index < contextCaptor.getAllValues().size(); index++) {
            AgentRuntimeCorrelationIds childCorrelation =
                    AgentRuntimeCorrelationIds.from(contextCaptor.getAllValues().get(index));
            assertThat(childCorrelation.executionId()).isEqualTo(executionCaptor.getAllValues().get(index));
            assertThat(childCorrelation.runId())
                    .isNotEqualTo(parentCorrelation.runId())
                    .isNotEqualTo(childCorrelation.executionId());
            childRunIds.add(childCorrelation.runId());
        }
        assertThat(childRunIds).doesNotHaveDuplicates();
        verify(trajectoryService, org.mockito.Mockito.times(2))
                .recordTurnBestEffort(eq(sessionId), isNull(), any(), any(), eq(InteractionMode.AGENT), any(), any(), anyList());
        verify(orchestratorService, never()).runSingleAgent(any(), any());
    }

    @Test
    void delegatesParallelChildrenWithSanitizedParentControlText() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        AgentRuntimeTrajectoryService trajectoryService = mock(AgentRuntimeTrajectoryService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = service(orchestratorService, runtimeServiceProvider, trajectoryService);
        UUID parentExecutionId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String rawParentCommand = "use parallel delegation targets: read-only-checklist, read-only-checklist; compare child results for COMPLEX_E2E_PARALLEL_FIX.";
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of(
                        "parallel", true,
                        "targets", List.of("read-only-checklist", "read-only-checklist"),
                        "subtask", rawParentCommand
                ),
                "parallel read-only fanout"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(sessionId),
                new AgentContext(UUID.randomUUID(), "trace-parallel-sanitize", Map.of(
                        AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "AGENT"
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );
        when(runtimeServiceProvider.getIfAvailable()).thenReturn(runtimeService);
        when(runtimeService.run(any(), any(), any())).thenAnswer(invocation -> {
            AgentContext context = invocation.getArgument(1);
            String subtask = context.payload().get("subtask").toString();
            return Mono.just(new AgentRuntimeResult(
                    subtask + " finished",
                    false,
                    List.of(new AgentRuntimeObservation(
                            "read-only-checklist",
                            AgentRuntimeObservation.Status.SUCCESS,
                            subtask + " finished",
                            Map.of()
                    )),
                    List.of(Map.of("event", "agent_runtime_final_answer")),
                    null,
                    java.util.List.of()
            ));
        });
        when(trajectoryService.recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.delegateParallel(decision, state, parentExecutionId, false, null))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary())
                            .contains("compare child results for COMPLEX_E2E_PARALLEL_FIX")
                            .doesNotContain("use parallel delegation targets");
                })
                .verifyComplete();

        ArgumentCaptor<UniversalRequest> requestCaptor = ArgumentCaptor.forClass(UniversalRequest.class);
        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(runtimeService, times(2)).run(requestCaptor.capture(), contextCaptor.capture(), any());
        assertThat(contextCaptor.getAllValues())
                .allSatisfy(context -> {
                    assertThat(context.payload().get("subtask").toString())
                            .contains("compare child results for COMPLEX_E2E_PARALLEL_FIX")
                            .doesNotContain("use parallel delegation")
                            .doesNotContain("targets:")
                            .doesNotContain("read-only-checklist, read-only-checklist");
                    assertThat(context.payload())
                            .containsKey("question")
                            .containsKey("context")
                            .doesNotContainKeys("userQuestion", "technicalContext");
                    assertThat(context.payload().get("question").toString())
                            .contains("compare child results for COMPLEX_E2E_PARALLEL_FIX");
                    Map<?, ?> requestContext = (Map<?, ?>) context.payload().get("context");
                    assertThat(requestContext.get("route")).isEqualTo("agent-runtime-delegated-subtask");
                    assertThat(requestContext.get("target")).isEqualTo("read-only-checklist");
                });
        assertThat(requestCaptor.getAllValues())
                .allSatisfy(request -> assertThat(request.query())
                        .contains("compare child results for COMPLEX_E2E_PARALLEL_FIX")
                        .doesNotContain("use parallel delegation")
                        .doesNotContain("targets:"));
        verify(orchestratorService, never()).runSingleAgent(any(), any());
    }

    @Test
    void rejectsNestedDelegationAtMaxDepth() {
        AgentPipelineExecutionService orchestratorService = mock(AgentPipelineExecutionService.class);
        AgentRuntimeService runtimeService = mock(AgentRuntimeService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<AgentRuntimeService> runtimeServiceProvider = mock(ObjectProvider.class);
        AgentSubtaskService service = service(orchestratorService, runtimeServiceProvider, null);
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "root-cause-analyzer",
                Map.of("subtask", "Nested task"),
                "nested"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request(UUID.randomUUID()),
                new AgentContext(UUID.randomUUID(), "trace-1", Map.of(
                        AgentSubtaskService.DELEGATED_RUNTIME_KEY, true,
                        AgentSubtaskService.DELEGATION_DEPTH_KEY, 1
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );

        StepVerifier.create(service.delegate(decision, state, UUID.randomUUID()))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("DELEGATE_TASK");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary()).contains("лимит глубины");
                    assertThat(observation.details())
                            .containsEntry("target", "root-cause-analyzer")
                            .containsEntry("delegationDepth", 1)
                            .containsEntry("maxDelegationDepth", 1);
                })
                .verifyComplete();

        verifyNoInteractions(runtimeServiceProvider, runtimeService, orchestratorService);
    }

    private static AgentSubtaskService service(
            AgentPipelineExecutionService orchestratorService,
            ObjectProvider<AgentRuntimeService> runtimeServiceProvider,
            AgentRuntimeTrajectoryService trajectoryService
    ) {
        OrchestrationIdSource ids = testIds();
        return new AgentSubtaskService(
                orchestratorService,
                runtimeServiceProvider,
                trajectoryService,
                null,
                registry(4, ids),
                ids);
    }

    private static AgentAsyncDelegationRegistry registry(int maxRunningPerParent, OrchestrationIdSource ids) {
        return new AgentAsyncDelegationRegistry(
                maxRunningPerParent,
                com.svedentsov.qa.orchestration.support.DeterministicOrchestrationSources.fixedTime(),
                ids);
    }

    private static OrchestrationIdSource testIds() {
        return com.svedentsov.qa.orchestration.support.DeterministicOrchestrationSources.sequentialIds();
    }

    private static AgentRuntimeCorrelationIds correlation(UUID sessionId, UUID executionId) {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(sessionId),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.ExecutionId(executionId),
                null).withNewToolCallId();
    }

    private AgentAsyncDelegationRegistry.Entry awaitAsyncDelegationStatus(
            AgentAsyncDelegationRegistry registry,
            UUID handleId,
            AgentAsyncDelegationRegistry.Status expectedStatus
    ) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        AgentAsyncDelegationRegistry.Entry latest = null;
        while (System.nanoTime() < deadline) {
            latest = registry.find(handleId).orElse(null);
            if (latest != null && latest.status() == expectedStatus) {
                return latest;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
        return registry.find(handleId).orElse(latest);
    }

    private UniversalRequest request(UUID sessionId) {
        return new UniversalRequest(
                "Parent query",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
    }
}
