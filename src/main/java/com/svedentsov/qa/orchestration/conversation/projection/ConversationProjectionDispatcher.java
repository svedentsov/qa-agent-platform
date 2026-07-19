package com.svedentsov.qa.orchestration.conversation.projection;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.durability.QueueRetryPolicy;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueIsolationReason;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueMetrics;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueOperation;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueOutcome;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

@Component
class ConversationProjectionDispatcher {

    private static final Duration OUTBOX_LEASE = Duration.ofSeconds(60);
    private static final Duration LEASE_HEARTBEAT_INTERVAL = Duration.ofSeconds(20);
    private static final String FAILURE_CODE = "PROJECTION_CONSUMER_FAILED";
    private static final QueueRetryPolicy RETRY_POLICY =
            new QueueRetryPolicy(Duration.ofSeconds(1), Duration.ofSeconds(60));

    private final ConversationProjectionRepository repository;
    private final List<ConversationProjectionListener> listeners;
    private final String workerId;
    private final DurableQueueMetrics metrics;
    private final OrchestrationTimeSource timeSource;

    public ConversationProjectionDispatcher(
            ConversationProjectionRepository repository,
            List<ConversationProjectionListener> listeners,
            DurableQueueMetrics metrics
    ) {
        this(repository, listeners, metrics,
                new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    @Autowired
    public ConversationProjectionDispatcher(
            ConversationProjectionRepository repository,
            List<ConversationProjectionListener> listeners,
            DurableQueueMetrics metrics,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this(repository, listeners,
                "conversation-projection-" + java.util.Objects.requireNonNull(idSource, "idSource")
                        .next("conversation-projection-worker"),
                metrics,
                timeSource);
    }

    ConversationProjectionDispatcher(
            ConversationProjectionRepository repository,
            List<ConversationProjectionListener> listeners,
            String workerId
    ) {
        this(repository, listeners, workerId, null, new SystemOrchestrationTimeSource());
    }

    ConversationProjectionDispatcher(
            ConversationProjectionRepository repository,
            List<ConversationProjectionListener> listeners,
            String workerId,
            DurableQueueMetrics metrics
    ) {
        this(repository, listeners, workerId, metrics, new SystemOrchestrationTimeSource());
    }

    ConversationProjectionDispatcher(
            ConversationProjectionRepository repository,
            List<ConversationProjectionListener> listeners,
            String workerId,
            DurableQueueMetrics metrics,
            OrchestrationTimeSource timeSource
    ) {
        this.repository = repository;
        this.listeners = listeners == null ? List.of() : listeners.stream()
                .sorted(Comparator.comparing(ConversationProjectionListener::consumerName))
                .toList();
        this.workerId = workerId;
        this.metrics = metrics;
        this.timeSource = java.util.Objects.requireNonNull(timeSource, "timeSource");
    }

    /** Claims and durably settles at most one event. Empty queues complete with {@code false}. */
    public Mono<Boolean> dispatchOnce() {
        Instant claimTime = timeSource.now();
        long claimStarted = System.nanoTime();
        Mono<ConversationProjectionEvent> claim = repository.claimNext(workerId, claimTime, OUTBOX_LEASE)
                .doOnNext(ignored -> record(
                        DurableQueueOperation.CLAIM,
                        DurableQueueOutcome.SUCCEEDED,
                        claimStarted))
                .doOnError(ignored -> record(
                        DurableQueueOperation.CLAIM,
                        DurableQueueOutcome.FAILED,
                        claimStarted))
                .switchIfEmpty(Mono.defer(() -> {
                    record(DurableQueueOperation.CLAIM, DurableQueueOutcome.EMPTY, claimStarted);
                    return Mono.empty();
                }));
        return claim
                .flatMap(event -> dispatchClaimed(event)
                        .then(Mono.defer(() -> acknowledge(event)))
                        .onErrorResume(error -> Mono.defer(() -> retry(event, error))))
                .defaultIfEmpty(false);
    }

    /** Drains a bounded number of events without overlapping claims in one dispatcher instance. */
    public Mono<Integer> dispatchBatch(int maxEvents) {
        int limit = Math.max(1, Math.min(maxEvents, 100));
        return Flux.range(0, limit)
                .concatMap(ignored -> dispatchOnce())
                .takeUntil(processed -> !processed)
                .filter(Boolean::booleanValue)
                .count()
                .map(Math::toIntExact);
    }

    private Mono<Void> dispatchClaimed(ConversationProjectionEvent event) {
        List<ConversationProjectionListener> applicable = listeners.stream()
                .filter(listener -> listener.supports(event.eventType()))
                .toList();
        if (applicable.isEmpty()) {
            return Mono.error(new IllegalStateException(
                    "No projection listener registered for " + event.eventType()));
        }
        return Flux.fromIterable(applicable)
                .concatMap(listener -> invoke(listener, event))
                .then();
    }

    private Mono<Void> invoke(
            ConversationProjectionListener listener,
            ConversationProjectionEvent event
    ) {
        return Mono.defer(() -> {
            Instant claimTime = timeSource.now();
            return repository.claimConsumer(event.eventId(), listener.consumerName(), claimTime, OUTBOX_LEASE)
                    .flatMap(claim -> withLeaseHeartbeat(
                            event,
                            claim,
                            listener.project(event)
                                    .then(Mono.defer(() -> repository.completeConsumer(claim, timeSource.now())))
                                    .flatMap(completed -> completed
                                            ? Mono.just(Boolean.TRUE)
                                            : Mono.error(new IllegalStateException(
                                                    "Projection inbox completion lost its claim")))
                                    .onErrorResume(error -> repository.releaseConsumer(claim, timeSource.now())
                                            .then(Mono.error(error)))
                    ))
                    .switchIfEmpty(Mono.defer(() -> repository.consumerCompleted(
                                    event.eventId(), listener.consumerName())
                            .flatMap(completed -> completed
                                    ? Mono.just(Boolean.TRUE)
                                    : Mono.error(new IllegalStateException(
                                            "Projection consumer has a non-expired competing inbox claim")))))
                    .then();
        });
    }

    private <T> Mono<T> withLeaseHeartbeat(
            ConversationProjectionEvent event,
            ConversationProjectionInboxClaim inboxClaim,
            Mono<T> work
    ) {
        Flux<Void> heartbeat = Flux.defer(() -> Mono.delay(LEASE_HEARTBEAT_INTERVAL)
                        .then(repository.renewClaims(event, inboxClaim, timeSource.now(), OUTBOX_LEASE)))
                .flatMap(renewed -> renewed
                        ? Mono.<Void>empty()
                        : Mono.error(new IllegalStateException(
                                "Projection lease heartbeat lost its fenced claim")))
                .repeat();
        Mono<T> heartbeatGuard = heartbeat.then(Mono.never());
        return Mono.firstWithSignal(work, heartbeatGuard);
    }

    private Mono<Boolean> acknowledge(ConversationProjectionEvent event) {
        long started = System.nanoTime();
        Mono<Boolean> acknowledgement = repository.acknowledge(
                        event.eventId(),
                        event.claimToken(),
                        event.optimisticVersion(),
                        timeSource.now())
                .doOnError(ignored -> record(
                        DurableQueueOperation.COMPLETE,
                        DurableQueueOutcome.FAILED,
                        started));
        return acknowledgement
                .flatMap(acknowledged -> acknowledged
                        ? recordedSuccess(DurableQueueOperation.COMPLETE, started)
                        : recordedConflict(
                                DurableQueueOperation.COMPLETE,
                                started,
                                "Projection outbox acknowledgement lost its claim"));
    }

    private Mono<Boolean> retry(ConversationProjectionEvent event, Throwable error) {
        Instant failedAt = timeSource.now();
        QueueRetryPolicy.Decision decision = RETRY_POLICY.decide(
                QueueRetryPolicy.FailureClass.TRANSIENT,
                event.attemptCount(),
                event.maxAttempts(),
                failedAt,
                FAILURE_CODE);
        Instant retryAt = switch (decision) {
            case QueueRetryPolicy.Decision.Retry retry -> retry.retryAt();
            case QueueRetryPolicy.Decision.DeadLetter ignored -> failedAt;
            case QueueRetryPolicy.Decision.Reconcile ignored -> throw new IllegalStateException(
                    "Transient projection failure unexpectedly requires reconciliation");
        };
        long started = System.nanoTime();
        return repository.retryOrDeadLetter(
                        event.eventId(),
                        event.claimToken(),
                        event.optimisticVersion(),
                        retryAt,
                        FAILURE_CODE,
                        AgentRuntimeLogSanitizer.errorSummary(error),
                        failedAt)
                .doOnNext(settled -> {
                    record(DurableQueueOperation.RETRY, DurableQueueOutcome.SUCCEEDED, started);
                    if (settled.status() == ConversationProjectionStatus.DEAD_LETTER && metrics != null) {
                        metrics.recordIsolation(
                                DurableQueueName.CONVERSATION_PROJECTION,
                                DurableQueueIsolationReason.PROJECTION_CONSUMER_FAILED);
                    }
                })
                .doOnError(ignored -> record(
                        DurableQueueOperation.RETRY,
                        DurableQueueOutcome.FAILED,
                        started))
                .map(ignored -> true)
                .switchIfEmpty(Mono.defer(() -> reconcileLostClaim(event, error, started)));
    }

    private Mono<Boolean> reconcileLostClaim(
            ConversationProjectionEvent event,
            Throwable originalError,
            long startedNanos
    ) {
        IllegalStateException unresolved = new IllegalStateException(
                "Projection failure could not be durably settled because the claim was lost",
                originalError);
        return repository.findByEventKey(event.eventKey())
                .flatMap(current -> {
                    Instant observedAt = timeSource.now();
                    boolean ownershipAdvanced = current.status() != ConversationProjectionStatus.CLAIMED
                            || !Objects.equals(current.claimToken(), event.claimToken())
                            || current.optimisticVersion() != event.optimisticVersion()
                            || current.leaseExpiresAt() == null
                            || !current.leaseExpiresAt().isAfter(observedAt);
                    if (!ownershipAdvanced) {
                        return Mono.error(unresolved);
                    }
                    record(DurableQueueOperation.RETRY, DurableQueueOutcome.CONFLICT, startedNanos);
                    return Mono.just(true);
                })
                .switchIfEmpty(Mono.error(unresolved));
    }

    private Mono<Boolean> recordedSuccess(DurableQueueOperation operation, long startedNanos) {
        record(operation, DurableQueueOutcome.SUCCEEDED, startedNanos);
        return Mono.just(true);
    }

    private Mono<Boolean> recordedConflict(
            DurableQueueOperation operation,
            long startedNanos,
            String message
    ) {
        record(operation, DurableQueueOutcome.CONFLICT, startedNanos);
        return Mono.error(new IllegalStateException(message));
    }

    private void record(
            DurableQueueOperation operation,
            DurableQueueOutcome outcome,
            long startedNanos
    ) {
        if (metrics != null) {
            metrics.recordOperation(
                    DurableQueueName.CONVERSATION_PROJECTION,
                    operation,
                    outcome,
                    Duration.ofNanos(Math.max(0L, System.nanoTime() - startedNanos)));
        }
    }
}
