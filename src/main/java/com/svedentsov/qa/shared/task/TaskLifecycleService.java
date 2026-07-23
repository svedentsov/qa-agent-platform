package com.svedentsov.qa.shared.task;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.AgentSessionLifecycleService;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionCancellationRequestedException;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionHeartbeatException;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionLease;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRejectedException;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRejectionReason;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRequest;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionService;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeWorkClass;
import com.svedentsov.qa.orchestration.runtime.admission.StaleRuntimeAdmissionFenceException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot;
import com.svedentsov.qa.shared.task.model.AsyncTask;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.util.context.ContextView;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Durable lifecycle for user-visible orchestration tasks.
 *
 * <p>The admission lease is the sole execution ownership primitive. In-memory
 * records only deliver local stream events and cancellation signals; they never
 * decide whether another turn may start.</p>
 */
@Slf4j
@Service
public class TaskLifecycleService {

    static final String ORPHANED_EXECUTION_MESSAGE =
            "Task execution was interrupted because its process owner disappeared.";

    private final AsyncTaskRepository taskRepository;
    private final AgentSessionLifecycleService sessionLifecycleService;
    private final RuntimeAdmissionService admissionService;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final BackgroundAuthorizationService backgroundAuthorizationService;
    private final String ownerId;

    private final ConcurrentMap<UUID, TaskRecord> runningTasks = new ConcurrentHashMap<>();
    private final Cache<UUID, List<UniversalResponse>> recentTaskEvents = CacheBuilder.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(30))
            .build();

    @Autowired
    public TaskLifecycleService(
            AsyncTaskRepository taskRepository,
            AgentSessionLifecycleService sessionLifecycleService,
            RuntimeAdmissionService admissionService,
            OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
            BackgroundAuthorizationService backgroundAuthorizationService,
            @Value("${app.agent-runtime.admission.owner-id:}") String configuredOwnerId
    ) {
        this.taskRepository = Objects.requireNonNull(taskRepository, "taskRepository");
        this.sessionLifecycleService = Objects.requireNonNull(sessionLifecycleService, "sessionLifecycleService");
        this.admissionService = Objects.requireNonNull(admissionService, "admissionService");
        this.backgroundSupervisor = Objects.requireNonNull(backgroundSupervisor, "backgroundSupervisor");
        this.backgroundAuthorizationService = Objects.requireNonNull(
                backgroundAuthorizationService, "backgroundAuthorizationService");
        this.ownerId = ownerId(configuredOwnerId);
    }

    /** Compatibility constructor for isolated admission tests without a Spring security context. */
    TaskLifecycleService(
            AsyncTaskRepository taskRepository,
            AgentSessionLifecycleService sessionLifecycleService,
            RuntimeAdmissionService admissionService,
            OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
            String configuredOwnerId
    ) {
        this.taskRepository = Objects.requireNonNull(taskRepository, "taskRepository");
        this.sessionLifecycleService = Objects.requireNonNull(sessionLifecycleService, "sessionLifecycleService");
        this.admissionService = Objects.requireNonNull(admissionService, "admissionService");
        this.backgroundSupervisor = Objects.requireNonNull(backgroundSupervisor, "backgroundSupervisor");
        this.backgroundAuthorizationService = null;
        this.ownerId = ownerId(configuredOwnerId);
    }

    /** Isolated unit-test adapter; production always uses the admission-aware constructor. */
    TaskLifecycleService(
            AsyncTaskRepository taskRepository,
            AgentSessionLifecycleService sessionLifecycleService,
            OrchestrationBackgroundProcessSupervisor backgroundSupervisor
    ) {
        this.taskRepository = Objects.requireNonNull(taskRepository, "taskRepository");
        this.sessionLifecycleService = Objects.requireNonNull(sessionLifecycleService, "sessionLifecycleService");
        this.admissionService = null;
        this.backgroundSupervisor = Objects.requireNonNull(backgroundSupervisor, "backgroundSupervisor");
        this.backgroundAuthorizationService = null;
        this.ownerId = "task-lifecycle-test";
    }

    public Mono<UUID> submitTask(UUID sessionId, Function<UUID, Mono<?>> taskFactory) {
        Function<UUID, Mono<?>> factory = Objects.requireNonNull(taskFactory, "taskFactory");
        return Mono.deferContextual(contextView -> createRunningTask(
                        sessionId,
                        contextView,
                        inheritedSnapshot(contextView))
                .doOnNext(taskId -> launchTaskExecution(taskId, factory, contextView)));
    }

    public Mono<UUID> submitAuthorizedTask(
            UUID sessionId,
            BackgroundAuthorizationSnapshot authorizationSnapshot,
            Function<UUID, Mono<?>> taskFactory
    ) {
        BackgroundAuthorizationSnapshot snapshot = Objects.requireNonNull(
                authorizationSnapshot, "authorizationSnapshot");
        Function<UUID, Mono<?>> factory = Objects.requireNonNull(taskFactory, "taskFactory");
        return Mono.deferContextual(contextView -> createRunningTask(sessionId, contextView, snapshot)
                .doOnNext(taskId -> launchTaskExecution(taskId, factory, contextView)));
    }

    public Mono<UUID> registerStreamTask(UUID sessionId) {
        return Mono.deferContextual(contextView -> createRunningTask(
                sessionId,
                contextView,
                inheritedSnapshot(contextView)));
    }

    private BackgroundAuthorizationSnapshot inheritedSnapshot(ContextView contextView) {
        BackgroundAuthorizationLease lease = contextView == null
                ? null : contextView.getOrDefault(BackgroundAuthorizationLease.class, null);
        return lease != null && lease.local() ? lease.localSnapshot() : null;
    }

    private Mono<UUID> createRunningTask(
            UUID sessionId,
            ContextView contextView,
            BackgroundAuthorizationSnapshot authorizationSnapshot
    ) {
        UUID taskId = UUID.randomUUID();
        if (admissionService == null) {
            return saveLegacyTask(taskId, sessionId, authorizationSnapshot)
                    .map(task -> registerLocalTask(task, null));
        }

        RuntimeAdmissionRequest request = admissionRequest(taskId, sessionId, contextView);
        return admissionService.admitThen(
                        request,
                        lease -> insertTask(taskId, sessionId, authorizationSnapshot)
                                .switchIfEmpty(Mono.error(new IllegalStateException(
                                        "Task insert returned no row")))
                                .map(task -> new AdmittedTask(task, lease)))
                .onErrorMap(
                        RuntimeAdmissionRejectedException.class,
                        error -> admissionRejection(sessionId, error.reason()))
                .flatMap(admitted -> Mono.fromCallable(() -> registerLocalTask(
                                admitted.task(),
                                admitted.lease()))
                        .onErrorResume(error -> compensateRegistrationFailure(admitted, error)));
    }

    private Mono<UUID> compensateRegistrationFailure(
            AdmittedTask admitted,
            Throwable registrationError
    ) {
        AsyncTask task = admitted.task();
        String message = "Local execution registration failed";
        return admissionService.releaseThen(
                        admitted.lease(),
                        () -> taskRepository.compareAndSetStatusWithError(
                                        task.getId(),
                                        TaskStatus.FAILED,
                                        message,
                                        new String[]{TaskStatus.RUNNING.name()})
                                .map(Optional::of)
                                .defaultIfEmpty(Optional.empty()))
                .doOnNext(transition -> transition.ifPresent(changed -> handleSuccessfulTransition(
                        changed,
                        TaskStatus.FAILED,
                        message,
                        false,
                        true)))
                .doFinally(ignored -> cleanupLocalRecord(task.getId(), runningTasks.get(task.getId()), null))
                .then(Mono.error(registrationError));
    }

    private Mono<AsyncTask> insertTask(
            UUID taskId,
            UUID sessionId,
            BackgroundAuthorizationSnapshot snapshot
    ) {
        if (snapshot == null) {
            return taskRepository.insert(taskId, sessionId, TaskStatus.RUNNING);
        }
        return taskRepository.insertAuthorized(
                taskId,
                sessionId,
                TaskStatus.RUNNING,
                snapshot.actorUserId(),
                snapshot.authorizationStamp(),
                snapshot.requiredPermission(),
                snapshot.resourceScope().kind().name(),
                snapshot.resourceScope().identifier(),
                snapshot.capturedAt().atOffset(ZoneOffset.UTC)
        );
    }

    private Mono<AsyncTask> saveLegacyTask(
            UUID taskId,
            UUID sessionId,
            BackgroundAuthorizationSnapshot snapshot
    ) {
        AsyncTask.AsyncTaskBuilder builder = AsyncTask.builder()
                .sessionId(sessionId)
                .status(TaskStatus.RUNNING);
        if (snapshot != null) {
            builder.actorUserId(snapshot.actorUserId())
                    .authorizationStamp(snapshot.authorizationStamp())
                    .requiredPermission(snapshot.requiredPermission())
                    .resourceScopeType(snapshot.resourceScope().kind().name())
                    .resourceScopeId(snapshot.resourceScope().identifier())
                    .authorizationCapturedAt(snapshot.capturedAt().atOffset(ZoneOffset.UTC));
        }
        return taskRepository.save(builder.build());
    }

    private UUID registerLocalTask(AsyncTask task, RuntimeAdmissionLease lease) {
        UUID taskId = Objects.requireNonNull(task.getId(), "persisted task id");
        TaskRecord record = new TaskRecord(lease);
        TaskRecord previous = runningTasks.putIfAbsent(taskId, record);
        if (previous != null) {
            throw new IllegalStateException("Task is already registered locally");
        }
        recentTaskEvents.put(taskId, new CopyOnWriteArrayList<>());
        sessionLifecycleService.markRunning(task.getSessionId(), taskId);
        if (lease != null) {
            launchHeartbeat(taskId, record);
        }
        log.info("Registered admitted orchestration task {}", taskId);
        return taskId;
    }

    private void launchTaskExecution(
            UUID taskId,
            Function<UUID, Mono<?>> taskFactory,
            ContextView contextView
    ) {
        TaskRecord record = runningTasks.get(taskId);
        if (record == null) {
            throw new IllegalStateException("Task record disappeared before execution launch");
        }
        Mono<Void> rawWork = Mono.defer(() -> Objects.requireNonNull(
                        taskFactory.apply(taskId),
                        "taskFactory result"))
                .then();
        BackgroundAuthorizationLease authorizationLease = contextView == null
                ? null : contextView.getOrDefault(BackgroundAuthorizationLease.class, null);
        Mono<Void> work = guardedWork(authorizationLease, rawWork);
        Mono<Void> cancellation = record.cancellationMono()
                .then(Mono.error(new CancellationException("Task cancellation requested")));
        Mono<Void> execution = Mono.firstWithSignal(work, cancellation)
                .then(Mono.defer(() -> completeTask(taskId)))
                .onErrorResume(CancellationException.class, ignored -> acknowledgeCancellation(taskId))
                .onErrorResume(error -> failTask(taskId, error)
                        .then(Mono.error(error)));
        backgroundSupervisor.launch("async-task:" + taskId, execution, contextView);
    }

    private Mono<Void> guardedWork(
            BackgroundAuthorizationLease authorizationLease,
            Mono<Void> work
    ) {
        if (authorizationLease == null) {
            return work;
        }
        if (backgroundAuthorizationService == null) {
            return Mono.error(new IllegalStateException(
                    "Background authorization service is unavailable for an authorized task"));
        }
        return backgroundAuthorizationService.authorizeStreamingSideEffect(
                        authorizationLease,
                        () -> work)
                .then();
    }

    private void launchHeartbeat(UUID taskId, TaskRecord record) {
        Duration heartbeatInterval = admissionService.recommendedHeartbeatInterval();
        Mono<Void> heartbeat = Mono.defer(() -> renewWithRetry(record))
                // Schedule from the completion of the previous renewal. Flux.interval
                // fails with an overflow when a retry temporarily replenishes demand
                // slower than the next tick, which would turn a transient DB failure
                // into a false terminal task failure.
                .delaySubscription(heartbeatInterval)
                .doOnNext(record::updateLease)
                .repeat()
                .takeUntilOther(record.heartbeatStopMono())
                .then()
                .onErrorResume(RuntimeAdmissionCancellationRequestedException.class, ignored -> {
                    record.signalCancellation();
                    return acknowledgeCancellation(taskId);
                })
                .onErrorResume(StaleRuntimeAdmissionFenceException.class, ignored -> {
                    discardStaleLocalOwner(taskId, record);
                    return Mono.empty();
                })
                .onErrorResume(error -> {
                    record.signalCancellation();
                    return failTask(taskId, error);
                });
        backgroundSupervisor.launch("runtime-admission-heartbeat:" + taskId, heartbeat);
    }

    private Mono<RuntimeAdmissionLease> renewWithRetry(TaskRecord record) {
        Duration heartbeatInterval = admissionService.recommendedHeartbeatInterval();
        Duration retryDelay = heartbeatInterval.dividedBy(8);
        if (retryDelay.isZero()) {
            retryDelay = Duration.ofMillis(1);
        }
        return Mono.defer(() -> admissionService.renew(record.lease()))
                .retryWhen(Retry.backoff(3, retryDelay)
                        .maxBackoff(heartbeatInterval.dividedBy(2))
                        .filter(this::retryableHeartbeatFailure)
                        .onRetryExhaustedThrow((spec, signal) ->
                                new RuntimeAdmissionHeartbeatException(signal.failure())));
    }

    private boolean retryableHeartbeatFailure(Throwable error) {
        return !(error instanceof RuntimeAdmissionCancellationRequestedException)
                && !(error instanceof StaleRuntimeAdmissionFenceException);
    }

    public Mono<Void> completeTask(UUID taskId) {
        return transitionWithFence(taskId, TaskStatus.COMPLETED, null, false, true, null);
    }

    public Mono<Void> markTaskControlledStop(UUID taskId) {
        return transitionWithFence(taskId, TaskStatus.CONTROLLED_STOP, null, false, true, null);
    }

    public Mono<Void> markTaskTimedOut(UUID taskId) {
        return transitionWithFence(
                taskId,
                TaskStatus.TIMEOUT,
                "Agent runtime finished with status TIMEOUT.",
                true,
                true,
                null);
    }

    public Mono<Void> markTaskPendingApproval(UUID taskId) {
        return transitionWithFence(taskId, TaskStatus.PENDING_APPROVAL, null, false, true, null);
    }

    public Mono<Void> terminalizeRuntimeStatus(
            UUID taskId,
            AgentRuntimeStatus status,
            Throwable failure
    ) {
        AgentRuntimeStatus value = status == null ? AgentRuntimeStatus.FAILED : status;
        return switch (value) {
            case COMPLETED -> completeTask(taskId);
            case PENDING_APPROVAL -> markTaskPendingApproval(taskId);
            case CONTROLLED_STOP -> markTaskControlledStop(taskId);
            case TIMEOUT -> markTaskTimedOut(taskId);
            case CANCELLED -> acknowledgeCancellation(taskId);
            case PROVIDER_ERROR, BUDGET_EXHAUSTED, INCOMPLETE, FAILED ->
                    failTaskAfterTerminalResponse(
                            taskId,
                            failure == null
                                    ? new IllegalStateException("Runtime finished with status " + value)
                                    : failure);
        };
    }

    /**
     * Atomically releases the approval re-entry lease and terminalizes the exact
     * correlated pending task. A stale re-entry owner cannot mutate the task row.
     */
    public Mono<Void> terminalizeApprovalTask(
            AgentRuntimeCorrelationIds correlation,
            TaskStatus targetStatus
    ) {
        return terminalizeApprovalTask(correlation, targetStatus, Mono::empty);
    }

    public Mono<Void> terminalizeApprovalTask(
            AgentRuntimeCorrelationIds correlation,
            TaskStatus targetStatus,
            Supplier<Mono<Void>> companionMutation
    ) {
        AgentRuntimeCorrelationIds ids = Objects.requireNonNull(correlation, "correlation")
                .withoutToolCallId();
        TaskStatus target = requireApprovalTerminalStatus(targetStatus);
        Supplier<Mono<Void>> companion = Objects.requireNonNull(
                companionMutation,
                "companionMutation");
        return Mono.deferContextual(contextView -> {
            Mono<Optional<AsyncTask>> mutation = Mono.defer(() -> Objects.requireNonNull(
                            companion.get(),
                            "companion mutation result"))
                    .then(Mono.defer(() -> Objects.requireNonNull(
                            taskRepository.compareAndSetApprovalTerminalStatus(
                                    ids.taskId(), ids.sessionId(), target),
                            "approval terminal transition")))
                    .map(Optional::of)
                    .switchIfEmpty(Mono.defer(() -> approvalTransitionResult(ids, target)));
            return runFencedMutation(
                    ids.taskId(),
                    contextView,
                    mutation,
                    transition -> transition.ifPresent(task -> handleSuccessfulTransition(
                            task,
                            target,
                            null,
                            false,
                            true)));
        });
    }

    public Mono<Void> failTask(UUID taskId, Throwable error) {
        return failTask(taskId, error, true);
    }

    public Mono<Void> failTaskAfterTerminalResponse(UUID taskId, Throwable error) {
        return failTask(taskId, error, false);
    }

    private Mono<Void> failTask(
            UUID taskId,
            Throwable error,
            boolean interruptRunningStreamOnFailure
    ) {
        Throwable cause = error != null && error.getCause() != null ? error.getCause() : error;
        String message = cause != null && cause.getMessage() != null
                ? cause.getMessage()
                : "Unknown orchestration failure";
        boolean recoverable = cause != null
                && "AgentRuntimeRecoverableException".equals(cause.getClass().getSimpleName());
        return transitionWithFence(
                taskId,
                TaskStatus.FAILED,
                message,
                recoverable,
                interruptRunningStreamOnFailure,
                null);
    }

    /**
     * First phase of cancellation. The durable lease and task row are changed in
     * one transaction. A live owner alone performs the later CANCELLED ack.
     */
    public Mono<Void> cancel(UUID taskId) {
        UUID id = Objects.requireNonNull(taskId, "taskId");
        if (admissionService == null) {
            return legacyTransition(id, TaskStatus.CANCELLED, null, false, true, null);
        }
        return taskRepository.findById(id)
                .flatMap(task -> {
                    if (isTerminal(task.getStatus())) {
                        return Mono.empty();
                    }
                    return admissionService.requestCancelThen(
                                    id,
                                    task.getSessionId(),
                                    "user-requested",
                                    cancellation -> cancellationMutation(task, cancellation))
                            .doOnNext(transition -> {
                                if (transition.isPresent()) {
                                    AsyncTask changed = transition.orElseThrow();
                                    if (changed.getStatus() == TaskStatus.CANCELLED) {
                                        handleSuccessfulTransition(
                                                changed,
                                                TaskStatus.CANCELLED,
                                                null,
                                                false,
                                                true);
                                        cleanupLocalRecord(id, runningTasks.get(id), null);
                                    } else {
                                        signalLocalCancellation(id);
                                    }
                                }
                            })
                            .then();
                });
    }

    /**
     * Reconciliation-only close. If a live owner appears, the transaction is
     * rolled back (including the provisional cancel request) and no task changes.
     */
    public Mono<Boolean> cancelIfOrphaned(UUID taskId) {
        UUID id = Objects.requireNonNull(taskId, "taskId");
        if (admissionService == null) {
            return Mono.just(false);
        }
        return taskRepository.findById(id)
                .flatMap(task -> {
                    if (isTerminal(task.getStatus())) {
                        return Mono.just(false);
                    }
                    return admissionService.requestCancelThen(
                                    id,
                                    task.getSessionId(),
                                    "orphan-reconciliation",
                                    activity -> {
                                        if (activity == RuntimeAdmissionService.RemoteCancellationResult.REQUESTED) {
                                            return Mono.error(new ActiveAdmissionLeaseException());
                                        }
                                        return orphanedFailureMutation(task);
                                    })
                            .map(transition -> {
                                transition.ifPresent(changed -> {
                                    handleSuccessfulTransition(
                                            changed,
                                            TaskStatus.FAILED,
                                            ORPHANED_EXECUTION_MESSAGE,
                                            true,
                                            true);
                                    cleanupLocalRecord(id, runningTasks.get(id), null);
                                });
                                return transition.isPresent();
                            })
                            .onErrorResume(ActiveAdmissionLeaseException.class, ignored -> Mono.just(false));
                })
                .defaultIfEmpty(false);
    }

    private Mono<Optional<AsyncTask>> orphanedFailureMutation(AsyncTask task) {
        return taskRepository.compareAndSetStatusWithError(
                        task.getId(),
                        TaskStatus.FAILED,
                        ORPHANED_EXECUTION_MESSAGE,
                        new String[]{task.getStatus().name()})
                .map(Optional::of)
                .switchIfEmpty(Mono.error(new ConcurrentTaskTransitionException()));
    }

    /** Owner acknowledgement after the heartbeat observes CANCEL_REQUESTED. */
    public Mono<Void> acknowledgeCancellation(UUID taskId) {
        UUID id = Objects.requireNonNull(taskId, "taskId");
        if (admissionService == null) {
            return legacyTransition(id, TaskStatus.CANCELLED, null, false, true, null);
        }
        return taskRepository.findById(id)
                .flatMap(task -> {
                    if (isTerminal(task.getStatus())) {
                        return Mono.empty();
                    }
                    if (task.getStatus() != TaskStatus.CANCELLATION_REQUESTED) {
                        return cancel(id).then(Mono.defer(() -> acknowledgeCancellation(id)));
                    }
                    return transitionWithFence(
                            id,
                            TaskStatus.CANCELLED,
                            null,
                            false,
                            true,
                            List.of(TaskStatus.CANCELLATION_REQUESTED));
                });
    }

    private Mono<Optional<AsyncTask>> cancellationMutation(
            AsyncTask task,
            RuntimeAdmissionService.RemoteCancellationResult cancellation
    ) {
        TaskStatus target = cancellation == RuntimeAdmissionService.RemoteCancellationResult.NOT_ACTIVE
                ? TaskStatus.CANCELLED
                : TaskStatus.CANCELLATION_REQUESTED;
        return taskRepository.compareAndSetStatus(
                        task.getId(),
                        target,
                        new String[]{task.getStatus().name()})
                .map(Optional::of)
                .switchIfEmpty(Mono.error(new ConcurrentTaskTransitionException()));
    }

    private Mono<Void> transitionWithFence(
            UUID taskId,
            TaskStatus status,
            String errorMessage,
            boolean recoverableFailure,
            boolean interruptRunningStreamOnFailure,
            List<TaskStatus> explicitSources
    ) {
        List<TaskStatus> allowedSources = explicitSources == null
                ? allowedSourceStatuses(status)
                : List.copyOf(explicitSources);
        if (allowedSources.isEmpty()) {
            return Mono.empty();
        }
        return Mono.deferContextual(contextView -> {
            Mono<Optional<AsyncTask>> mutation = transitionMutation(
                    taskId,
                    status,
                    errorMessage,
                    allowedSources);
            java.util.function.Consumer<Optional<AsyncTask>> sideEffects = transition ->
                    transition.ifPresent(task -> handleSuccessfulTransition(
                            task,
                            status,
                            errorMessage,
                            recoverableFailure,
                            interruptRunningStreamOnFailure));
            if (admissionService != null && runningTasks.get(taskId) == null) {
                return Objects.requireNonNull(
                                taskRepository.findById(taskId),
                                "task lookup"
                        )
                        .flatMap(task -> isTerminal(task.getStatus())
                                ? Mono.empty()
                                : runFencedMutation(
                                        taskId,
                                        contextView,
                                        mutation,
                                        sideEffects
                                ))
                        .then();
            }
            return runFencedMutation(
                    taskId,
                    contextView,
                    mutation,
                    sideEffects);
        });
    }

    private Mono<Optional<AsyncTask>> transitionMutation(
            UUID taskId,
            TaskStatus status,
            String errorMessage,
            List<TaskStatus> allowedSources
    ) {
        String[] sourceNames = allowedSources.stream().map(TaskStatus::name).toArray(String[]::new);
        return Mono.defer(() -> {
            Mono<AsyncTask> transition = errorMessage == null
                    ? taskRepository.compareAndSetStatus(taskId, status, sourceNames)
                    : taskRepository.compareAndSetStatusWithError(
                            taskId,
                            status,
                            errorMessage,
                            sourceNames);
            return Objects.requireNonNull(transition, "task status transition")
                    .map(Optional::of)
                    .defaultIfEmpty(Optional.empty());
        });
    }

    private Mono<Void> runFencedMutation(
            UUID taskId,
            ContextView contextView,
            Mono<Optional<AsyncTask>> mutation,
            java.util.function.Consumer<Optional<AsyncTask>> sideEffects
    ) {
        TaskRecord record = runningTasks.get(taskId);
        if (record != null && !record.beginTerminalization()) {
            return Mono.empty();
        }
        RuntimeAdmissionLease lease = currentLease(record, contextView);
        if (admissionService == null) {
            return mutation
                    .doOnNext(sideEffects)
                    .doOnSuccess(ignored -> cleanupLocalRecord(taskId, record, null))
                    .then();
        }
        if (lease == null) {
            if (record != null) {
                record.resetTerminalization();
            }
            return Mono.error(new IllegalStateException(
                    "Task transition requires the current runtime admission fence"));
        }
        Supplier<Mono<Optional<AsyncTask>>> terminalMutation = () -> mutation;
        return admissionService.releaseThen(lease, terminalMutation)
                .doOnNext(sideEffects)
                .doOnSuccess(ignored -> cleanupLocalRecord(taskId, record, null))
                .doOnError(error -> {
                    if (error instanceof StaleRuntimeAdmissionFenceException) {
                        discardStaleLocalOwner(taskId, record);
                    } else if (record != null) {
                        record.resetTerminalization();
                    }
                })
                .then();
    }

    private Mono<Void> legacyTransition(
            UUID taskId,
            TaskStatus status,
            String errorMessage,
            boolean recoverableFailure,
            boolean interruptRunningStreamOnFailure,
            List<TaskStatus> explicitSources
    ) {
        List<TaskStatus> sources = explicitSources == null
                ? allowedSourceStatuses(status)
                : explicitSources;
        return transitionMutation(taskId, status, errorMessage, sources)
                .doOnNext(transition -> transition.ifPresent(task -> handleSuccessfulTransition(
                        task,
                        status,
                        errorMessage,
                        recoverableFailure,
                        interruptRunningStreamOnFailure)))
                .then();
    }

    private Mono<Optional<AsyncTask>> approvalTransitionResult(
            AgentRuntimeCorrelationIds ids,
            TaskStatus target
    ) {
        return taskRepository.findById(ids.taskId())
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Approval runtime task checkpoint is missing.")))
                .flatMap(task -> {
                    if (!Objects.equals(task.getSessionId(), ids.sessionId())) {
                        return Mono.error(new IllegalStateException(
                                "Approval runtime task does not belong to the correlated session."));
                    }
                    if (task.getStatus() != target) {
                        return Mono.error(new IllegalStateException(
                                "Approval runtime task is already closed with a different status."));
                    }
                    return Mono.just(Optional.empty());
                });
    }

    private RuntimeAdmissionLease currentLease(TaskRecord record, ContextView contextView) {
        if (record != null && record.lease() != null) {
            return record.lease();
        }
        return contextView.getOrDefault(RuntimeAdmissionLease.class, null);
    }

    private void handleSuccessfulTransition(
            AsyncTask task,
            TaskStatus status,
            String errorMessage,
            boolean recoverableFailure,
            boolean interruptRunningStreamOnFailure
    ) {
        UUID taskId = task.getId();
        UUID sessionId = task.getSessionId();
        if (sessionId != null) {
            switch (status) {
                case COMPLETED -> sessionLifecycleService.markCompleted(sessionId, taskId);
                case CONTROLLED_STOP -> sessionLifecycleService.markFailed(
                        sessionId, taskId, true, "runtime-controlled-stop");
                case TIMEOUT -> sessionLifecycleService.markFailed(
                        sessionId, taskId, true, "runtime-timeout");
                case FAILED -> sessionLifecycleService.markFailed(
                        sessionId, taskId, recoverableFailure, errorMessage);
                case PENDING_APPROVAL -> sessionLifecycleService.markPendingApproval(sessionId, taskId);
                case CANCELLED -> sessionLifecycleService.markCancelled(sessionId, taskId);
                case RUNNING, CANCELLATION_REQUESTED -> {
                    // Not terminal session projections.
                }
            }
        }

        TaskRecord record = runningTasks.get(taskId);
        if (record == null) {
            return;
        }
        if (status == TaskStatus.CANCELLED) {
            record.signalCancellation();
            record.streamSink().tryEmitError(new CancellationException("Task was cancelled"));
        } else if (status == TaskStatus.FAILED
                && !recoverableFailure
                && interruptRunningStreamOnFailure) {
            record.streamSink().tryEmitError(new RuntimeException(errorMessage));
        } else {
            record.streamSink().tryEmitComplete();
        }
    }

    private void signalLocalCancellation(UUID taskId) {
        TaskRecord record = runningTasks.get(taskId);
        if (record != null) {
            record.signalCancellation();
        }
    }

    private void cleanupLocalRecord(UUID taskId, TaskRecord record, Throwable streamError) {
        if (record == null || !runningTasks.remove(taskId, record)) {
            return;
        }
        record.stopHeartbeat();
        if (streamError != null) {
            record.streamSink().tryEmitError(streamError);
        }
    }

    private void discardStaleLocalOwner(UUID taskId, TaskRecord record) {
        if (record == null) {
            return;
        }
        record.signalCancellation();
        cleanupLocalRecord(
                taskId,
                record,
                new StaleRuntimeAdmissionFenceException());
    }

    private RuntimeAdmissionRequest admissionRequest(
            UUID taskId,
            UUID sessionId,
            ContextView contextView
    ) {
        RequestIdentity identity = contextView.getOrDefault(RequestIdentity.CONTEXT_KEY, null);
        String tenantId = null;
        String principalId = null;
        if (identity != null && identity.trustedForWorkflow()) {
            tenantId = identity.tenantIds().stream().findFirst().orElse(null);
            principalId = identity.userId();
        }
        return new RuntimeAdmissionRequest(
                taskId,
                sessionId,
                tenantId,
                principalId,
                RuntimeWorkClass.INTERACTIVE,
                ownerId);
    }

    private RuntimeException admissionRejection(
            UUID sessionId,
            RuntimeAdmissionRejectionReason reason
    ) {
        if (reason == RuntimeAdmissionRejectionReason.SESSION_BUSY
                || reason == RuntimeAdmissionRejectionReason.GLOBAL_CAPACITY_EXCEEDED
                || reason == RuntimeAdmissionRejectionReason.TENANT_CAPACITY_EXCEEDED
                || reason == RuntimeAdmissionRejectionReason.PRINCIPAL_CAPACITY_EXCEEDED
                || reason == RuntimeAdmissionRejectionReason.WORK_ALREADY_ACTIVE) {
            return new BusySessionException(sessionId, null, "REJECT");
        }
        return new RuntimeAdmissionRejectedException(RuntimeWorkClass.INTERACTIVE, reason);
    }

    private List<TaskStatus> allowedSourceStatuses(TaskStatus target) {
        return Arrays.stream(TaskStatus.values())
                .filter(current -> canTransition(current, target))
                .toList();
    }

    private boolean canTransition(TaskStatus current, TaskStatus target) {
        if (current == null || target == null || current == target) {
            return false;
        }
        return switch (current) {
            case RUNNING -> true;
            case PENDING_APPROVAL -> target == TaskStatus.RUNNING
                    || target == TaskStatus.FAILED
                    || target == TaskStatus.CANCELLED
                    || target == TaskStatus.CANCELLATION_REQUESTED;
            case CANCELLATION_REQUESTED -> target == TaskStatus.CANCELLED
                    || target == TaskStatus.FAILED;
            case COMPLETED, CONTROLLED_STOP, TIMEOUT, CANCELLED, FAILED -> false;
        };
    }

    private boolean isTerminal(TaskStatus status) {
        return status == TaskStatus.COMPLETED
                || status == TaskStatus.CONTROLLED_STOP
                || status == TaskStatus.TIMEOUT
                || status == TaskStatus.CANCELLED
                || status == TaskStatus.FAILED;
    }

    private TaskStatus requireApprovalTerminalStatus(TaskStatus status) {
        if (status == TaskStatus.COMPLETED
                || status == TaskStatus.CONTROLLED_STOP
                || status == TaskStatus.FAILED) {
            return status;
        }
        throw new IllegalArgumentException(
                "Approval re-entry requires COMPLETED, CONTROLLED_STOP or FAILED task status.");
    }

    private static String ownerId(String configuredOwnerId) {
        String configured = configuredOwnerId == null ? "" : configuredOwnerId.trim();
        return configured.isEmpty()
                ? "task-lifecycle:" + UUID.randomUUID()
                : configured + ":task-lifecycle:" + UUID.randomUUID();
    }

    /** FIFO ownership was removed; retained as a source-compatible no-op for callers. */
    public int clearQueuedStreamTasks(UUID sessionId, String reason) {
        return 0;
    }

    public int snapshotQueuedStreamTaskCount(UUID sessionId) {
        return 0;
    }

    public Mono<AsyncTask> getActiveTaskForSession(UUID sessionId) {
        return admissionService == null
                ? taskRepository.findBySessionIdAndStatus(sessionId, TaskStatus.RUNNING)
                : taskRepository.findFirstOpenBySessionId(sessionId);
    }

    public Mono<TaskStatus> getTaskStatus(UUID taskId) {
        return taskRepository.findById(taskId).map(AsyncTask::getStatus);
    }

    public Mono<UUID> getTaskSessionId(UUID taskId) {
        return taskRepository.findById(taskId).map(AsyncTask::getSessionId);
    }

    public Mono<BackgroundAuthorizationSnapshot> getAuthorizationSnapshot(UUID taskId) {
        return taskRepository.findById(taskId)
                .filter(task -> task.getActorUserId() != null)
                .map(this::authorizationSnapshot);
    }

    private BackgroundAuthorizationSnapshot authorizationSnapshot(AsyncTask task) {
        if (task.getAuthorizationStamp() == null
                || task.getRequiredPermission() == null
                || task.getResourceScopeType() == null
                || task.getResourceScopeId() == null
                || task.getAuthorizationCapturedAt() == null) {
            throw new IllegalStateException("Persisted task authorization snapshot is incomplete");
        }
        return new BackgroundAuthorizationSnapshot(
                task.getActorUserId(),
                task.getAuthorizationStamp(),
                task.getRequiredPermission(),
                new AuthorizationResourceScope(
                        AuthorizationResourceScope.Kind.valueOf(task.getResourceScopeType()),
                        task.getResourceScopeId()
                ),
                task.getAuthorizationCapturedAt().toInstant()
        );
    }

    public Optional<Flux<UniversalResponse>> getTaskStream(UUID taskId) {
        return Optional.ofNullable(runningTasks.get(taskId))
                .map(record -> record.streamSink().asFlux());
    }

    public Mono<Void> getCancelMono(UUID taskId) {
        TaskRecord record = runningTasks.get(taskId);
        return record == null ? Mono.never() : record.cancellationMono();
    }

    public void emitEvent(UUID taskId, UniversalResponse event) {
        recentTaskEvents.asMap()
                .computeIfAbsent(taskId, ignored -> new CopyOnWriteArrayList<>())
                .add(event);
        TaskRecord record = runningTasks.get(taskId);
        if (record != null) {
            record.streamSink().tryEmitNext(event);
        }
    }

    public List<UniversalResponse.WorkflowTrace> workflowTraceEvents(UUID taskId) {
        List<UniversalResponse> events = recentTaskEvents.getIfPresent(taskId);
        if (events == null || events.isEmpty()) {
            return List.of();
        }
        return events.stream()
                .filter(UniversalResponse.WorkflowTrace.class::isInstance)
                .map(UniversalResponse.WorkflowTrace.class::cast)
                .toList();
    }

    private static final class TaskRecord {
        private final AtomicReference<RuntimeAdmissionLease> lease;
        private final Sinks.Many<UniversalResponse> streamSink = Sinks.many().replay().all();
        private final Sinks.One<Void> cancellationSink = Sinks.one();
        private final Sinks.One<Void> heartbeatStopSink = Sinks.one();
        private final AtomicBoolean terminalization = new AtomicBoolean();

        private TaskRecord(RuntimeAdmissionLease lease) {
            this.lease = new AtomicReference<>(lease);
        }

        private RuntimeAdmissionLease lease() {
            return lease.get();
        }

        private void updateLease(RuntimeAdmissionLease renewed) {
            lease.set(Objects.requireNonNull(renewed, "renewed"));
        }

        private Sinks.Many<UniversalResponse> streamSink() {
            return streamSink;
        }

        private Mono<Void> cancellationMono() {
            return cancellationSink.asMono();
        }

        private Mono<Void> heartbeatStopMono() {
            return heartbeatStopSink.asMono();
        }

        private void signalCancellation() {
            cancellationSink.tryEmitEmpty();
        }

        private void stopHeartbeat() {
            heartbeatStopSink.tryEmitEmpty();
        }

        private boolean beginTerminalization() {
            return terminalization.compareAndSet(false, true);
        }

        private void resetTerminalization() {
            terminalization.set(false);
        }
    }

    private static final class ConcurrentTaskTransitionException extends RuntimeException {
        private ConcurrentTaskTransitionException() {
            super("Task status changed concurrently with cancellation request");
        }
    }

    private static final class ActiveAdmissionLeaseException extends RuntimeException {
        private ActiveAdmissionLeaseException() {
            super("Task still has a live admission owner");
        }
    }

    private record AdmittedTask(AsyncTask task, RuntimeAdmissionLease lease) {
        private AdmittedTask {
            Objects.requireNonNull(task, "task");
            Objects.requireNonNull(lease, "lease");
        }
    }
}
