package com.svedentsov.qa.orchestration.runtime.admission;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/** Atomic coordinator for the optional session mutex and all required capacity bulkheads. */
@Service
public class RuntimeAdmissionService {

    private static final int REMOTE_CANCEL_CAS_RETRIES = 3;

    private final SessionTurnLeaseStore sessionStore;
    private final CapacityPermitStore capacityStore;
    private final RuntimeAdmissionPolicy policy;
    private final TransactionalOperator transactionalOperator;
    private final RuntimeAdmissionLimits limits;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final RuntimeAdmissionDatabaseClock databaseClock;

    @Autowired
    RuntimeAdmissionService(
            SessionTurnLeaseStore sessionStore,
            CapacityPermitStore capacityStore,
            RuntimeAdmissionPolicy policy,
            TransactionalOperator transactionalOperator,
            RuntimeAdmissionDatabaseClock databaseClock,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource,
            @Value("${app.agent-runtime.admission.lease-duration:PT3M}") Duration leaseDuration,
            @Value("${app.agent-runtime.admission.global-limit:32}") int globalLimit,
            @Value("${app.agent-runtime.admission.scoped-limit:4}") int scopedLimit
    ) {
        this(
                sessionStore,
                capacityStore,
                policy,
                transactionalOperator,
                RuntimeAdmissionLimits.uniform(leaseDuration, globalLimit, scopedLimit),
                timeSource,
                idSource,
                databaseClock);
    }

    RuntimeAdmissionService(
            SessionTurnLeaseStore sessionStore,
            CapacityPermitStore capacityStore,
            RuntimeAdmissionPolicy policy,
            TransactionalOperator transactionalOperator,
            RuntimeAdmissionLimits limits,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this(sessionStore, capacityStore, policy, transactionalOperator, limits, timeSource, idSource, null);
    }

    RuntimeAdmissionService(
            SessionTurnLeaseStore sessionStore,
            CapacityPermitStore capacityStore,
            RuntimeAdmissionPolicy policy,
            TransactionalOperator transactionalOperator,
            RuntimeAdmissionLimits limits,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource,
            RuntimeAdmissionDatabaseClock databaseClock
    ) {
        this.sessionStore = Objects.requireNonNull(sessionStore, "sessionStore");
        this.capacityStore = Objects.requireNonNull(capacityStore, "capacityStore");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.transactionalOperator = Objects.requireNonNull(transactionalOperator, "transactionalOperator");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
        this.databaseClock = databaseClock;
    }

    Mono<RuntimeAdmissionResult> admit(RuntimeAdmissionRequest request) {
        RuntimeAdmissionRequest value = Objects.requireNonNull(request, "request");
        if (policy.evaluate(value.workClass()).bypassesAdmission()) {
            return admitAt(value, Instant.EPOCH);
        }
        return Mono.defer(() -> authoritativeNow().flatMap(now -> admitAt(value, now)));
    }

    /**
     * Atomically admits work and performs its first durable mutation. The value is
     * deliberately held until the outer transaction has committed, so callers can
     * start local execution only after both the lease and RUNNING row are visible.
     */
    public <T> Mono<T> admitThen(
            RuntimeAdmissionRequest request,
            Function<RuntimeAdmissionLease, Mono<T>> mutation
    ) {
        RuntimeAdmissionRequest value = Objects.requireNonNull(request, "request");
        Function<RuntimeAdmissionLease, Mono<T>> admittedMutation = Objects.requireNonNull(
                mutation,
                "mutation");
        return Mono.defer(() -> {
            java.util.concurrent.atomic.AtomicReference<T> committedValue =
                    new java.util.concurrent.atomic.AtomicReference<>();
            Mono<Void> transaction = authoritativeNow()
                    .flatMap(now -> admitAt(value, now))
                    .flatMap(result -> switch (result) {
                        case RuntimeAdmissionResult.Granted granted -> Mono.defer(() -> Objects.requireNonNull(
                                        admittedMutation.apply(granted.lease()),
                                        "mutation result"))
                                .switchIfEmpty(Mono.error(new IllegalStateException(
                                        "Admission mutation returned no value")));
                        case RuntimeAdmissionResult.Rejected rejected -> Mono.error(
                                new RuntimeAdmissionRejectedException(value.workClass(), rejected.reason()));
                        case RuntimeAdmissionResult.Bypassed ignored -> Mono.error(new IllegalArgumentException(
                                "Bypass command cannot perform an admission mutation"));
                    })
                    .doOnNext(committedValue::set)
                    .then();
            return transaction
                    .as(transactionalOperator::transactional)
                    .then(Mono.fromSupplier(() -> Objects.requireNonNull(
                            committedValue.get(),
                            "committed admission mutation value")));
        });
    }

    public Duration recommendedHeartbeatInterval() {
        // RuntimeAdmissionLimits guarantees a lease long enough for this interval to
        // remain strictly before expiry. Keeping the calculation proportional also
        // makes property changes predictable instead of introducing a hidden floor.
        return limits.leaseDuration().dividedBy(3);
    }

    Mono<RuntimeAdmissionResult> admitAt(RuntimeAdmissionRequest request, Instant now) {
        RuntimeAdmissionRequest value = Objects.requireNonNull(request, "request");
        Instant admittedAt = Objects.requireNonNull(now, "now");
        RuntimeAdmissionPolicy.Decision decision = policy.evaluate(value.workClass());
        if (decision.bypassesAdmission()) {
            return Mono.just(new RuntimeAdmissionResult.Bypassed(
                    value.workClass(),
                    decision.bypassReason()));
        }

        Validation validation = validate(value);
        if (!validation.valid()) {
            return Mono.just(new RuntimeAdmissionResult.Rejected(value.workClass(), validation.reason()));
        }

        Instant expiresAt = admittedAt.plus(limits.leaseDuration());
        UUID sessionToken = Objects.requireNonNull(
                idSource.next("runtime-admission-session-token:" + value.workId()),
                "generated sessionToken");
        UUID capacityToken = Objects.requireNonNull(
                idSource.next("runtime-admission-capacity-token:" + value.workId()),
                "generated capacityToken");
        Mono<RuntimeAdmissionResult> admission = acquireSessionIfRequired(
                        value,
                        decision,
                        sessionToken,
                        admittedAt,
                        expiresAt)
                .flatMap(sessionLease -> capacityStore.acquire(new CapacityPermitStore.AcquireCommand(
                                value.workId(),
                                value.workClass(),
                                value.ownerId(),
                                capacityToken,
                                validation.scope(),
                                limits.globalLimit(value.workClass()),
                                limits.scopedLimit(value.workClass()),
                                admittedAt,
                                expiresAt))
                        .flatMap(result -> switch (result) {
                            case CapacityPermitStore.AcquireResult.Granted granted -> Mono.just(
                                    new RuntimeAdmissionResult.Granted(new RuntimeAdmissionLease(
                                            value.workId(),
                                            value.workClass(),
                                            sessionLease,
                                            granted.permit())));
                            case CapacityPermitStore.AcquireResult.Rejected rejected -> Mono.error(
                                    new AdmissionDenied(rejected.reason()));
                        }));

        return transactionalValue(admission)
                .onErrorResume(AdmissionDenied.class, denied -> Mono.just(
                        new RuntimeAdmissionResult.Rejected(value.workClass(), denied.reason())));
    }

    public Mono<RuntimeAdmissionLease> renew(RuntimeAdmissionLease lease) {
        return Mono.defer(() -> authoritativeNow().flatMap(now -> renewAt(lease, now)));
    }

    Mono<RuntimeAdmissionLease> renewAt(RuntimeAdmissionLease lease, Instant now) {
        RuntimeAdmissionLease current = Objects.requireNonNull(lease, "lease");
        Instant heartbeatAt = Objects.requireNonNull(now, "now");
        Instant expiresAt = heartbeatAt.plus(limits.leaseDuration());

        Mono<RuntimeAdmissionLease> renewal = renewSession(current, heartbeatAt, expiresAt)
                .flatMap(sessionLease -> capacityStore.renew(
                                current.capacityPermit().fence(), heartbeatAt, expiresAt)
                        .switchIfEmpty(stale())
                        .map(capacityPermit -> continuableLease(current, sessionLease, capacityPermit)));
        return transactionalValue(renewal);
    }

    Mono<RuntimeAdmissionLease> requestCancel(RuntimeAdmissionLease lease, String reason) {
        return Mono.defer(() -> authoritativeNow().flatMap(now -> requestCancelAt(lease, now, reason)));
    }

    Mono<RuntimeAdmissionLease> requestCancelAt(
            RuntimeAdmissionLease lease,
            Instant now,
            String reason
    ) {
        RuntimeAdmissionLease current = Objects.requireNonNull(lease, "lease");
        Instant requestedAt = Objects.requireNonNull(now, "now");

        Mono<RuntimeAdmissionLease> cancellation = cancelSession(current, requestedAt, reason)
                .flatMap(sessionLease -> capacityStore.requestCancel(
                                current.capacityPermit().fence(), requestedAt, reason)
                        .switchIfEmpty(stale())
                        .map(capacityPermit -> new RuntimeAdmissionLease(
                                current.workId(),
                                current.workClass(),
                                sessionLease,
                                capacityPermit)));
        return transactionalValue(cancellation);
    }

    /**
     * Requests cancellation without an in-memory lease handle. The current durable fences are read
     * and immediately reused as compare-and-set guards; a concurrent generation change retries the
     * complete transaction without returning tokens to the caller.
     */
    Mono<RemoteCancellationResult> requestCancel(
            UUID workId,
            UUID sessionId,
            String reason
    ) {
        return Mono.defer(() -> authoritativeNow()
                .flatMap(now -> requestCancelAt(workId, sessionId, now, reason)));
    }

    Mono<RemoteCancellationResult> requestCancelAt(
            UUID workId,
            UUID sessionId,
            Instant now,
            String reason
    ) {
        return requestCancelThenAt(workId, sessionId, now, reason, Mono::just);
    }

    /** Atomically combines the durable cancellation request with a caller-owned CAS mutation. */
    public <T> Mono<T> requestCancelThen(
            UUID workId,
            UUID sessionId,
            String reason,
            Function<RemoteCancellationResult, Mono<T>> mutation
    ) {
        return Mono.defer(() -> authoritativeNow().flatMap(now -> requestCancelThenAt(
                workId, sessionId, now, reason, mutation)));
    }

    <T> Mono<T> requestCancelThenAt(
            UUID workId,
            UUID sessionId,
            Instant now,
            String reason,
            Function<RemoteCancellationResult, Mono<T>> mutation
    ) {
        UUID targetWorkId = Objects.requireNonNull(workId, "workId");
        Instant requestedAt = Objects.requireNonNull(now, "now");
        Function<RemoteCancellationResult, Mono<T>> terminalMutation = Objects.requireNonNull(
                mutation,
                "mutation");
        return Mono.defer(() -> transactionalValue(requestCurrentCancellationOnce(
                        targetWorkId,
                        sessionId,
                        requestedAt,
                        reason)
                        .flatMap(result -> Mono.defer(() -> Objects.requireNonNull(
                                terminalMutation.apply(result),
                                "mutation result")))))
                .retryWhen(Retry.max(REMOTE_CANCEL_CAS_RETRIES)
                        .filter(StaleRuntimeAdmissionFenceException.class::isInstance)
                        .onRetryExhaustedThrow((spec, signal) -> signal.failure()));
    }

    public Mono<Void> release(RuntimeAdmissionLease lease) {
        return Mono.defer(() -> authoritativeNow().flatMap(now -> releaseAt(lease, now)));
    }

    Mono<Void> releaseAt(RuntimeAdmissionLease lease, Instant now) {
        RuntimeAdmissionLease current = Objects.requireNonNull(lease, "lease");
        Instant releasedAt = Objects.requireNonNull(now, "now");

        return releaseOwnedAt(current, releasedAt)
                .as(transactionalOperator::transactional);
    }

    /** Releases the current fence before running a caller mutation in the same reactive transaction. */
    public <T> Mono<T> releaseThen(
            RuntimeAdmissionLease lease,
            Supplier<Mono<T>> mutation
    ) {
        return Mono.defer(() -> authoritativeNow().flatMap(now -> releaseThenAt(lease, now, mutation)));
    }

    <T> Mono<T> releaseThenAt(
            RuntimeAdmissionLease lease,
            Instant now,
            Supplier<Mono<T>> mutation
    ) {
        RuntimeAdmissionLease current = Objects.requireNonNull(lease, "lease");
        Instant releasedAt = Objects.requireNonNull(now, "now");
        Supplier<Mono<T>> terminalMutation = Objects.requireNonNull(mutation, "mutation");
        return transactionalValue(releaseOwnedAt(current, releasedAt)
                .then(Mono.defer(() -> Objects.requireNonNull(
                        terminalMutation.get(),
                        "mutation result"))));
    }

    private Mono<Void> releaseOwnedAt(RuntimeAdmissionLease current, Instant releasedAt) {
        return releaseSession(current, releasedAt)
                .then(capacityStore.release(current.capacityPermit().fence(), releasedAt)
                        .filter(Boolean::booleanValue)
                        .switchIfEmpty(stale()))
                .then();
    }

    Mono<ReconciliationReport> reconcileExpired(int batchSize) {
        return Mono.defer(() -> authoritativeNow().flatMap(now -> reconcileExpiredAt(now, batchSize)));
    }

    Mono<ReconciliationReport> reconcileExpiredAt(Instant now, int batchSize) {
        Instant reconciledAt = Objects.requireNonNull(now, "now");
        if (batchSize < 1) {
            return Mono.error(new IllegalArgumentException("batchSize must be positive"));
        }
        Mono<ReconciliationReport> reconciliation = sessionStore.reconcileExpired(reconciledAt, batchSize)
                .flatMap(sessionCount -> capacityStore.reconcileExpired(reconciledAt, batchSize)
                        .map(capacityCount -> new ReconciliationReport(sessionCount, capacityCount)));
        return transactionalValue(reconciliation);
    }

    private Mono<Optional<SessionTurnLease>> acquireSessionIfRequired(
            RuntimeAdmissionRequest request,
            RuntimeAdmissionPolicy.Decision decision,
            UUID claimToken,
            Instant now,
            Instant expiresAt
    ) {
        if (!decision.requiresSessionLease() || request.sessionId() == null) {
            return Mono.just(Optional.empty());
        }
        return sessionStore.acquire(
                        request.sessionId(),
                        request.workId(),
                        request.workClass(),
                        request.ownerId(),
                        claimToken,
                        now,
                        expiresAt)
                .map(Optional::of)
                .switchIfEmpty(Mono.error(new AdmissionDenied(
                        RuntimeAdmissionRejectionReason.SESSION_BUSY)));
    }

    private Mono<Optional<SessionTurnLease>> renewSession(
            RuntimeAdmissionLease lease,
            Instant now,
            Instant expiresAt
    ) {
        if (lease.sessionLease().isEmpty()) {
            return Mono.just(Optional.empty());
        }
        SessionTurnLease sessionLease = lease.sessionLease().orElseThrow();
        return sessionStore.renew(sessionLease.sessionId(), sessionLease.fence(), now, expiresAt)
                .map(Optional::of)
                .switchIfEmpty(stale());
    }

    private Mono<Optional<SessionTurnLease>> cancelSession(
            RuntimeAdmissionLease lease,
            Instant now,
            String reason
    ) {
        if (lease.sessionLease().isEmpty()) {
            return Mono.just(Optional.empty());
        }
        SessionTurnLease sessionLease = lease.sessionLease().orElseThrow();
        return sessionStore.requestCancel(sessionLease.sessionId(), sessionLease.fence(), now, reason)
                .map(Optional::of)
                .switchIfEmpty(stale());
    }

    private Mono<Boolean> releaseSession(RuntimeAdmissionLease lease, Instant now) {
        if (lease.sessionLease().isEmpty()) {
            return Mono.just(true);
        }
        SessionTurnLease sessionLease = lease.sessionLease().orElseThrow();
        return sessionStore.release(sessionLease.sessionId(), sessionLease.fence(), now)
                .filter(Boolean::booleanValue)
                .switchIfEmpty(stale());
    }

    private Mono<RemoteCancellationResult> requestCurrentCancellationOnce(
            UUID workId,
            UUID sessionId,
            Instant now,
            String reason
    ) {
        return capacityStore.findActive(workId)
                .flatMap(permit -> permit.expiresAt().isAfter(now)
                        ? requestActiveCancellation(permit, sessionId, now, reason)
                        : capacityStore.expireIfElapsed(permit.fence(), now)
                                .flatMap(expired -> expired
                                        ? Mono.just(RemoteCancellationResult.NOT_ACTIVE)
                                        : stale()))
                .switchIfEmpty(Mono.just(RemoteCancellationResult.NOT_ACTIVE));
    }

    private Mono<RemoteCancellationResult> requestActiveCancellation(
            CapacityPermit permit,
            UUID sessionId,
            Instant now,
            String reason
    ) {
        return permit.workClass() == RuntimeWorkClass.INTERACTIVE
                ? requestInteractiveCancellation(permit, sessionId, now, reason)
                : capacityStore.requestCancel(permit.fence(), now, reason)
                        .switchIfEmpty(stale())
                        .thenReturn(RemoteCancellationResult.REQUESTED);
    }

    private Mono<RemoteCancellationResult> requestInteractiveCancellation(
            CapacityPermit permit,
            UUID sessionId,
            Instant now,
            String reason
    ) {
        if (sessionId == null) {
            return Mono.error(new IllegalArgumentException(
                    "sessionId is required to cancel interactive work"));
        }
        return sessionStore.findActive(sessionId)
                .filter(session -> session.expiresAt().isAfter(now))
                .filter(session -> session.fence().workId().equals(permit.fence().workId()))
                .filter(session -> session.fence().ownerId().equals(permit.fence().ownerId()))
                .switchIfEmpty(stale())
                .flatMap(session -> sessionStore.requestCancel(
                                sessionId,
                                session.fence(),
                                now,
                                reason)
                        .switchIfEmpty(stale())
                        .then(capacityStore.requestCancel(permit.fence(), now, reason)
                                .switchIfEmpty(stale()))
                        .thenReturn(RemoteCancellationResult.REQUESTED));
    }

    private static Validation validate(RuntimeAdmissionRequest request) {
        if (request.workId() == null || invalidOwner(request.ownerId())) {
            return Validation.rejected(RuntimeAdmissionRejectionReason.INVALID_REQUEST);
        }
        if (request.workClass() == RuntimeWorkClass.INTERACTIVE && request.sessionId() == null) {
            return Validation.rejected(RuntimeAdmissionRejectionReason.INVALID_REQUEST);
        }
        if (request.workClass() == RuntimeWorkClass.SYSTEM) {
            return Validation.accepted(null);
        }
        RuntimeCapacityScope scope;
        try {
            scope = request.capacityScope();
        } catch (IllegalArgumentException error) {
            return Validation.rejected(RuntimeAdmissionRejectionReason.INVALID_REQUEST);
        }
        if (scope == null) {
            return Validation.rejected(RuntimeAdmissionRejectionReason.MISSING_IDENTITY_SCOPE);
        }
        return Validation.accepted(scope);
    }

    private static boolean invalidOwner(String ownerId) {
        return ownerId == null || ownerId.length() > 255;
    }

    private static <T> Mono<T> stale() {
        return Mono.error(new StaleRuntimeAdmissionFenceException());
    }

    private Mono<Instant> authoritativeNow() {
        return databaseClock == null
                ? Mono.fromSupplier(() -> Objects.requireNonNull(timeSource.now(), "timeSource.now()"))
                : databaseClock.now();
    }

    /** Holds onNext until transaction completion, preventing pre-commit local side effects. */
    private <T> Mono<T> transactionalValue(Mono<T> body) {
        return Mono.defer(() -> {
            java.util.concurrent.atomic.AtomicReference<T> value =
                    new java.util.concurrent.atomic.AtomicReference<>();
            java.util.concurrent.atomic.AtomicBoolean present =
                    new java.util.concurrent.atomic.AtomicBoolean();
            return Objects.requireNonNull(body, "transaction body")
                    .doOnNext(item -> {
                        value.set(item);
                        present.set(true);
                    })
                    .then()
                    .as(transactionalOperator::transactional)
                    .then(Mono.defer(() -> present.get()
                            ? Mono.just(Objects.requireNonNull(value.get(), "transaction value"))
                            : Mono.empty()));
        });
    }

    private static RuntimeAdmissionLease continuableLease(
            RuntimeAdmissionLease current,
            Optional<SessionTurnLease> sessionLease,
            CapacityPermit capacityPermit
    ) {
        boolean cancellationRequested = capacityPermit.status() == RuntimeLeaseStatus.CANCEL_REQUESTED
                || sessionLease
                .map(SessionTurnLease::status)
                .filter(RuntimeLeaseStatus.CANCEL_REQUESTED::equals)
                .isPresent();
        if (cancellationRequested) {
            throw new RuntimeAdmissionCancellationRequestedException();
        }
        return new RuntimeAdmissionLease(
                current.workId(),
                current.workClass(),
                sessionLease,
                capacityPermit);
    }

    record ReconciliationReport(long sessionLeasesExpired, long capacityPermitsExpired) {
        public ReconciliationReport {
            if (sessionLeasesExpired < 0 || capacityPermitsExpired < 0) {
                throw new IllegalArgumentException("reconciliation counts cannot be negative");
            }
        }
    }

    public enum RemoteCancellationResult {
        REQUESTED,
        NOT_ACTIVE
    }

    private record Validation(
            boolean valid,
            RuntimeCapacityScope scope,
            RuntimeAdmissionRejectionReason reason
    ) {
        static Validation accepted(RuntimeCapacityScope scope) {
            return new Validation(true, scope, null);
        }

        static Validation rejected(RuntimeAdmissionRejectionReason reason) {
            return new Validation(false, null, Objects.requireNonNull(reason, "reason"));
        }
    }

    private static final class AdmissionDenied extends RuntimeException {
        private final RuntimeAdmissionRejectionReason reason;

        private AdmissionDenied(RuntimeAdmissionRejectionReason reason) {
            super("Runtime admission rejected");
            this.reason = Objects.requireNonNull(reason, "reason");
        }

        private RuntimeAdmissionRejectionReason reason() {
            return reason;
        }
    }
}
