package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentSessionLifecycleService;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionLease;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRejectedException;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRejectionReason;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionService;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeWorkClass;
import com.svedentsov.qa.orchestration.runtime.admission.StaleRuntimeAdmissionFenceException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.task.model.AsyncTask;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.atLeast;

class TaskLifecycleAdmissionTest {

    private final AsyncTaskRepository repository = mock(AsyncTaskRepository.class);
    private final RuntimeAdmissionService admission = mock(RuntimeAdmissionService.class);
    private final OrchestrationBackgroundProcessSupervisor supervisor = mock(
            OrchestrationBackgroundProcessSupervisor.class);
    private final AgentSessionLifecycleService sessions = new AgentSessionLifecycleService(
            null,
            supervisor);
    private final TaskLifecycleService service = new TaskLifecycleService(
            repository,
            sessions,
            admission,
            supervisor,
            "replica-a");

    @Test
    void authorizedTaskPersistsAndCanReloadCompleteActorPermissionAndScopeSnapshot() {
        UUID sessionId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Instant capturedAt = Instant.parse("2026-07-16T00:00:00Z");
        BackgroundAuthorizationSnapshot snapshot = new BackgroundAuthorizationSnapshot(
                actorId,
                "authorization-stamp",
                IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE,
                AuthorizationResourceScope.instance("model:qwen"),
                capturedAt
        );
        RuntimeAdmissionLease lease = lease(sessionId);
        AsyncTask task = AsyncTask.builder()
                .id(lease.workId())
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .actorUserId(actorId)
                .authorizationStamp(snapshot.authorizationStamp())
                .requiredPermission(snapshot.requiredPermission())
                .resourceScopeType(snapshot.resourceScope().kind().name())
                .resourceScopeId(snapshot.resourceScope().identifier())
                .authorizationCapturedAt(capturedAt.atOffset(ZoneOffset.UTC))
                .build();
        when(repository.insertAuthorized(
                any(), eq(sessionId), eq(TaskStatus.RUNNING), eq(actorId),
                eq(snapshot.authorizationStamp()), eq(snapshot.requiredPermission()),
                eq("INSTANCE"), eq("model:qwen"), eq(capturedAt.atOffset(ZoneOffset.UTC))))
                .thenReturn(Mono.just(task));
        when(admission.admitThen(any(), any())).thenAnswer(invocation -> {
            Function<RuntimeAdmissionLease, Mono<Object>> mutation = invocation.getArgument(1);
            return mutation.apply(lease);
        });
        when(admission.recommendedHeartbeatInterval()).thenReturn(Duration.ofSeconds(10));
        when(repository.findById(task.getId())).thenReturn(Mono.just(task));

        UUID taskId = withIdentity(service.submitAuthorizedTask(
                sessionId, snapshot, ignored -> Mono.never())).block();

        assertThat(taskId).isEqualTo(task.getId());
        verify(repository).insertAuthorized(
                any(), eq(sessionId), eq(TaskStatus.RUNNING), eq(actorId),
                eq(snapshot.authorizationStamp()), eq(snapshot.requiredPermission()),
                eq("INSTANCE"), eq("model:qwen"), eq(capturedAt.atOffset(ZoneOffset.UTC)));
        StepVerifier.create(service.getAuthorizationSnapshot(taskId))
                .expectNext(snapshot)
                .verifyComplete();
    }

    @Test
    void inheritedHumanLeaseIsPersistedAndGuardsTheDetachedTask() {
        BackgroundAuthorizationService authorization = mock(BackgroundAuthorizationService.class);
        TaskLifecycleService authorizedService = new TaskLifecycleService(
                repository,
                sessions,
                admission,
                supervisor,
                authorization,
                "replica-authorized");
        UUID sessionId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Instant capturedAt = Instant.parse("2026-07-16T01:00:00Z");
        BackgroundAuthorizationSnapshot snapshot = new BackgroundAuthorizationSnapshot(
                actorId,
                "assistant-authorization-stamp",
                IamPermissionCatalog.PLATFORM_USE,
                AuthorizationResourceScope.instance("assistant-turn:" + sessionId),
                capturedAt);
        BackgroundAuthorizationLease accessLease = BackgroundAuthorizationLease.local(snapshot);
        RuntimeAdmissionLease runtimeLease = lease(sessionId);
        AsyncTask task = AsyncTask.builder()
                .id(runtimeLease.workId())
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .actorUserId(actorId)
                .authorizationStamp(snapshot.authorizationStamp())
                .requiredPermission(snapshot.requiredPermission())
                .resourceScopeType(snapshot.resourceScope().kind().name())
                .resourceScopeId(snapshot.resourceScope().identifier())
                .authorizationCapturedAt(capturedAt.atOffset(ZoneOffset.UTC))
                .build();
        when(repository.insertAuthorized(
                any(), eq(sessionId), eq(TaskStatus.RUNNING), eq(actorId),
                eq(snapshot.authorizationStamp()), eq(snapshot.requiredPermission()),
                eq("INSTANCE"), eq(snapshot.resourceScope().identifier()),
                eq(capturedAt.atOffset(ZoneOffset.UTC))))
                .thenReturn(Mono.just(task));
        when(admission.admitThen(any(), any())).thenAnswer(invocation -> {
            Function<RuntimeAdmissionLease, Mono<Object>> mutation = invocation.getArgument(1);
            return mutation.apply(runtimeLease);
        });
        when(admission.recommendedHeartbeatInterval()).thenReturn(Duration.ofSeconds(10));
        when(authorization.authorizeStreamingSideEffect(eq(accessLease), any()))
                .thenReturn(Flux.never());
        AtomicInteger factorySubscriptions = new AtomicInteger();

        UUID taskId = withIdentity(authorizedService.submitTask(
                        sessionId,
                        ignored -> Mono.defer(() -> {
                            factorySubscriptions.incrementAndGet();
                            return Mono.never();
                        })))
                .contextWrite(context -> context.put(BackgroundAuthorizationLease.class, accessLease))
                .block();

        assertThat(taskId).isEqualTo(task.getId());
        assertThat(factorySubscriptions).hasValue(0);
        verify(repository).insertAuthorized(
                any(), eq(sessionId), eq(TaskStatus.RUNNING), eq(actorId),
                eq(snapshot.authorizationStamp()), eq(snapshot.requiredPermission()),
                eq("INSTANCE"), eq(snapshot.resourceScope().identifier()),
                eq(capturedAt.atOffset(ZoneOffset.UTC)));
        verify(authorization).authorizeStreamingSideEffect(eq(accessLease), any());
        verify(supervisor).launch(eq("async-task:" + taskId), any(Mono.class), any());
    }

    @Test
    void saturatedSessionIsRejectedWithoutCancellingForeignTaskOrCreatingFifoWork() {
        UUID sessionId = UUID.randomUUID();
        when(admission.admitThen(any(), any())).thenReturn(Mono.error(
                new RuntimeAdmissionRejectedException(
                        RuntimeWorkClass.INTERACTIVE,
                        RuntimeAdmissionRejectionReason.SESSION_BUSY)));

        StepVerifier.create(withIdentity(service.registerStreamTask(sessionId)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(BusySessionException.class);
                    assertThat(((BusySessionException) error).policy()).isEqualTo("REJECT");
                })
                .verify();

        assertThat(service.snapshotQueuedStreamTaskCount(sessionId)).isZero();
        verify(repository, never()).insert(any(), any(), any());
        verify(repository, never()).compareAndSetStatus(any(), any(), any());
    }

    @Test
    void staleOwnerCannotWriteCompletedStatusOrLifecycleSideEffects() {
        UUID sessionId = UUID.randomUUID();
        RuntimeAdmissionLease lease = lease(sessionId);
        stubAdmissionAndInsert(sessionId, lease);
        when(admission.releaseThen(eq(lease), any())).thenReturn(Mono.error(
                new StaleRuntimeAdmissionFenceException()));

        UUID taskId = withIdentity(service.registerStreamTask(sessionId)).block();

        StepVerifier.create(service.completeTask(taskId))
                .expectError(StaleRuntimeAdmissionFenceException.class)
                .verify();

        verify(repository, never()).compareAndSetStatus(
                eq(taskId),
                eq(TaskStatus.COMPLETED),
                any());
        assertThat(sessions.snapshot(sessionId).status())
                .isEqualTo(AgentSessionLifecycleService.AgentSessionStatus.RUNNING);
    }

    @Test
    void repeatedCompletionAfterFenceReleaseIsIdempotent() {
        UUID sessionId = UUID.randomUUID();
        RuntimeAdmissionLease lease = lease(sessionId);
        AsyncTask task = stubAdmissionAndInsert(sessionId, lease);
        when(repository.compareAndSetStatus(eq(task.getId()), eq(TaskStatus.COMPLETED), any()))
                .thenAnswer(invocation -> {
                    task.setStatus(TaskStatus.COMPLETED);
                    return Mono.just(task);
                });
        when(admission.releaseThen(eq(lease), any())).thenAnswer(invocation -> {
            Supplier<Mono<Object>> mutation = invocation.getArgument(1);
            return mutation.get();
        });
        when(repository.findById(task.getId())).thenReturn(Mono.just(task));

        UUID taskId = withIdentity(service.registerStreamTask(sessionId)).block();

        StepVerifier.create(service.completeTask(taskId)
                        .then(service.completeTask(taskId)))
                .verifyComplete();

        assertThat(task.getStatus()).isEqualTo(TaskStatus.COMPLETED);
        verify(admission).releaseThen(eq(lease), any());
        verify(repository).findById(taskId);
    }

    @Test
    void remoteCancellationIsRequestedBeforeOwnerAcknowledgesCancelled() {
        UUID sessionId = UUID.randomUUID();
        RuntimeAdmissionLease lease = lease(sessionId);
        AsyncTask task = stubAdmissionAndInsert(sessionId, lease);
        when(repository.findById(task.getId())).thenReturn(Mono.defer(() -> Mono.just(task)));
        when(admission.requestCancelThen(eq(task.getId()), eq(sessionId), any(), any()))
                .thenAnswer(invocation -> applyCancellationMutation(
                        invocation,
                        RuntimeAdmissionService.RemoteCancellationResult.REQUESTED));
        when(repository.compareAndSetStatus(eq(task.getId()), any(), any()))
                .thenAnswer(invocation -> transition(
                        task,
                        invocation.getArgument(1),
                        invocation.getArgument(2)));
        when(admission.releaseThen(eq(lease), any())).thenAnswer(invocation -> {
            Supplier<Mono<Object>> mutation = invocation.getArgument(1);
            return mutation.get();
        });

        UUID taskId = withIdentity(service.registerStreamTask(sessionId)).block();

        StepVerifier.create(service.cancel(taskId)).verifyComplete();
        assertThat(task.getStatus()).isEqualTo(TaskStatus.CANCELLATION_REQUESTED);

        StepVerifier.create(service.acknowledgeCancellation(taskId)).verifyComplete();
        assertThat(task.getStatus()).isEqualTo(TaskStatus.CANCELLED);
    }

    @Test
    void notActiveCancellationClosesOrphanedRunningTaskDirectly() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AsyncTask task = AsyncTask.builder()
                .id(taskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        when(repository.findById(taskId)).thenReturn(Mono.just(task));
        when(admission.requestCancelThen(eq(taskId), eq(sessionId), any(), any()))
                .thenAnswer(invocation -> applyCancellationMutation(
                        invocation,
                        RuntimeAdmissionService.RemoteCancellationResult.NOT_ACTIVE));
        when(repository.compareAndSetStatus(eq(taskId), any(), any()))
                .thenAnswer(invocation -> transition(
                        task,
                        invocation.getArgument(1),
                        invocation.getArgument(2)));

        StepVerifier.create(service.cancel(taskId)).verifyComplete();

        assertThat(task.getStatus()).isEqualTo(TaskStatus.CANCELLED);
        verify(admission, never()).releaseThen(any(), any());
    }

    @Test
    void reconciliationMarksProvenOrphanAsRecoverableFailure() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AsyncTask task = AsyncTask.builder()
                .id(taskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        when(repository.findById(taskId)).thenReturn(Mono.just(task));
        when(admission.requestCancelThen(eq(taskId), eq(sessionId), any(), any()))
                .thenAnswer(invocation -> applyCancellationMutation(
                        invocation,
                        RuntimeAdmissionService.RemoteCancellationResult.NOT_ACTIVE));
        when(repository.compareAndSetStatusWithError(
                eq(taskId),
                eq(TaskStatus.FAILED),
                eq(TaskLifecycleService.ORPHANED_EXECUTION_MESSAGE),
                any()
        )).thenAnswer(invocation -> {
            task.setStatus(TaskStatus.FAILED);
            task.setErrorMessage(invocation.getArgument(2));
            return Mono.just(task);
        });

        StepVerifier.create(service.cancelIfOrphaned(taskId))
                .expectNext(true)
                .verifyComplete();

        assertThat(task.getStatus()).isEqualTo(TaskStatus.FAILED);
        assertThat(task.getErrorMessage()).isEqualTo(TaskLifecycleService.ORPHANED_EXECUTION_MESSAGE);
    }

    @Test
    void reconciliationNeverMutatesTaskWhileDurableAdmissionOwnerIsLive() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AsyncTask task = AsyncTask.builder()
                .id(taskId)
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        when(repository.findById(taskId)).thenReturn(Mono.just(task));
        when(admission.requestCancelThen(eq(taskId), eq(sessionId), any(), any()))
                .thenAnswer(invocation -> applyCancellationMutation(
                        invocation,
                        RuntimeAdmissionService.RemoteCancellationResult.REQUESTED));

        StepVerifier.create(service.cancelIfOrphaned(taskId))
                .expectNext(false)
                .verifyComplete();

        assertThat(task.getStatus()).isEqualTo(TaskStatus.RUNNING);
        verify(repository, never()).compareAndSetStatusWithError(any(), any(), any(), any());
    }

    @Test
    void transientHeartbeatFailureIsRetriedWithoutFalseTaskFailure() {
        AsyncTaskRepository localRepository = mock(AsyncTaskRepository.class);
        RuntimeAdmissionService localAdmission = mock(RuntimeAdmissionService.class);
        OrchestrationBackgroundProcessSupervisor localSupervisor =
                new OrchestrationBackgroundProcessSupervisor();
        AgentSessionLifecycleService localSessions = new AgentSessionLifecycleService(
                null,
                localSupervisor);
        TaskLifecycleService localService = new TaskLifecycleService(
                localRepository,
                localSessions,
                localAdmission,
                localSupervisor,
                "retry-replica");
        UUID sessionId = UUID.randomUUID();
        RuntimeAdmissionLease lease = lease(sessionId);
        AtomicInteger renewalAttempts = new AtomicInteger();
        Sinks.One<Void> retryObserved = Sinks.one();
        AsyncTask task = AsyncTask.builder()
                .id(lease.workId())
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        when(localRepository.insert(any(), eq(sessionId), eq(TaskStatus.RUNNING)))
                .thenReturn(Mono.just(task));
        when(localAdmission.admitThen(any(), any())).thenAnswer(invocation -> {
            Function<RuntimeAdmissionLease, Mono<Object>> mutation = invocation.getArgument(1);
            return mutation.apply(lease);
        });
        when(localAdmission.recommendedHeartbeatInterval()).thenReturn(Duration.ofMillis(20));
        when(localAdmission.renew(lease)).thenAnswer(ignored -> {
            int attempt = renewalAttempts.incrementAndGet();
            if (attempt == 1) {
                return Mono.error(new IllegalStateException("temporary database timeout"));
            }
            retryObserved.tryEmitEmpty();
            return Mono.just(lease);
        });
        when(localRepository.compareAndSetStatus(eq(task.getId()), eq(TaskStatus.COMPLETED), any()))
                .thenAnswer(invocation -> {
                    task.setStatus(TaskStatus.COMPLETED);
                    return Mono.just(task);
                });
        when(localAdmission.releaseThen(eq(lease), any())).thenAnswer(invocation -> {
            Supplier<Mono<Object>> mutation = invocation.getArgument(1);
            return mutation.get();
        });

        UUID taskId = withIdentity(localService.registerStreamTask(sessionId)).block();

        StepVerifier.create(retryObserved.asMono()
                        .timeout(Duration.ofSeconds(2))
                        .then(localService.completeTask(taskId)))
                .expectComplete()
                .verify(Duration.ofSeconds(3));

        assertThat(renewalAttempts.get()).isGreaterThanOrEqualTo(2);
        verify(localAdmission, atLeast(2)).renew(lease);
        verify(localRepository, never()).compareAndSetStatusWithError(
                eq(taskId),
                eq(TaskStatus.FAILED),
                any(),
                any());
        assertThat(task.getStatus()).isEqualTo(TaskStatus.COMPLETED);
    }

    private AsyncTask stubAdmissionAndInsert(UUID sessionId, RuntimeAdmissionLease lease) {
        AsyncTask task = AsyncTask.builder()
                .id(lease.workId())
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING)
                .build();
        when(repository.insert(any(), eq(sessionId), eq(TaskStatus.RUNNING))).thenReturn(Mono.just(task));
        when(admission.admitThen(any(), any())).thenAnswer(invocation -> {
            Function<RuntimeAdmissionLease, Mono<Object>> mutation = invocation.getArgument(1);
            return mutation.apply(lease);
        });
        return task;
    }

    private Object applyCancellationMutation(
            org.mockito.invocation.InvocationOnMock invocation,
            RuntimeAdmissionService.RemoteCancellationResult result
    ) {
        Function<RuntimeAdmissionService.RemoteCancellationResult, Mono<Object>> mutation =
                invocation.getArgument(3);
        return mutation.apply(result);
    }

    private Mono<AsyncTask> transition(AsyncTask task, TaskStatus target, String[] sources) {
        if (!List.of(sources).contains(task.getStatus().name())) {
            return Mono.empty();
        }
        task.setStatus(target);
        return Mono.just(task);
    }

    private <T> Mono<T> withIdentity(Mono<T> source) {
        RequestIdentity identity = RequestIdentity.serverFixed(
                "qa",
                "qa-1",
                List.of("QA"),
                List.of(),
                List.of(),
                List.of("tenant-a"));
        return source.contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity));
    }

    private RuntimeAdmissionLease lease(UUID sessionId) {
        RuntimeAdmissionLease lease = mock(RuntimeAdmissionLease.class);
        when(lease.workId()).thenReturn(UUID.randomUUID());
        when(lease.workClass()).thenReturn(RuntimeWorkClass.INTERACTIVE);
        return lease;
    }
}
