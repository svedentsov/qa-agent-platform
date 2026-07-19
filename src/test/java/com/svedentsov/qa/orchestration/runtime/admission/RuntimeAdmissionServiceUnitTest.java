package com.svedentsov.qa.orchestration.runtime.admission;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RuntimeAdmissionServiceUnitTest {

    @Test
    void admitsInteractiveWorkWithTheSessionLeaseAndTheTenantCapacityPermit() {
        Fixture fixture = new Fixture();
        fixture.grantInteractive();
        AtomicReference<CapacityPermitStore.AcquireCommand> acquired = new AtomicReference<>();
        when(fixture.capacityStore.acquire(any())).thenAnswer(invocation -> {
            acquired.set(invocation.getArgument(0));
            return Mono.just(new CapacityPermitStore.AcquireResult.Granted(
                    fixture.capacity(RuntimeWorkClass.INTERACTIVE, RuntimeLeaseStatus.ACTIVE)));
        });

        StepVerifier.create(fixture.service.admitAt(fixture.interactiveRequest(), fixture.now))
                .assertNext(result -> {
                    assertThat(result).isInstanceOf(RuntimeAdmissionResult.Granted.class);
                    RuntimeAdmissionLease lease = ((RuntimeAdmissionResult.Granted) result).lease();
                    assertThat(lease.sessionLease()).hasValueSatisfying(session -> {
                        assertThat(session.sessionId()).isEqualTo(fixture.sessionId);
                        assertThat(session.fence().claimToken()).isEqualTo(fixture.sessionToken);
                    });
                    assertThat(lease.capacityPermit().fence().claimToken()).isEqualTo(fixture.capacityToken);
                })
                .verifyComplete();

        CapacityPermitStore.AcquireCommand command = acquired.get();
        assertThat(command).isNotNull();
        assertThat(command.workId()).isEqualTo(fixture.workId);
        assertThat(command.scope()).isEqualTo(new RuntimeCapacityScope(
                RuntimeCapacityScope.Type.TENANT, "tenant-a"));
        assertThat(command.globalLimit()).isEqualTo(3);
        assertThat(command.scopedLimit()).isEqualTo(2);
        assertThat(command.now()).isEqualTo(fixture.now);
        assertThat(command.expiresAt()).isEqualTo(fixture.expiresAt(fixture.now));
    }

    @Test
    void rejectsInvalidRequestsAndBypassesBoundedControlCommandsWithoutTouchingTheStores() {
        Fixture fixture = new Fixture();

        StepVerifier.create(fixture.service.admitAt(new RuntimeAdmissionRequest(
                        null,
                        null,
                        null,
                        null,
                        RuntimeWorkClass.STATUS,
                        null), fixture.now))
                .assertNext(result -> {
                    assertThat(result).isInstanceOf(RuntimeAdmissionResult.Bypassed.class);
                    assertThat(((RuntimeAdmissionResult.Bypassed) result).reason())
                            .isEqualTo(RuntimeAdmissionPolicy.BypassReason.STATUS_CONTROL);
                })
                .verifyComplete();

        StepVerifier.create(fixture.service.admitAt(new RuntimeAdmissionRequest(
                        fixture.workId,
                        null,
                        "tenant-a",
                        "principal-a",
                        RuntimeWorkClass.INTERACTIVE,
                        fixture.ownerId), fixture.now))
                .assertNext(result -> assertRejected(result, RuntimeAdmissionRejectionReason.INVALID_REQUEST))
                .verifyComplete();

        StepVerifier.create(fixture.service.admitAt(new RuntimeAdmissionRequest(
                        fixture.workId,
                        null,
                        null,
                        null,
                        RuntimeWorkClass.BACKGROUND,
                        fixture.ownerId), fixture.now))
                .assertNext(result -> assertRejected(result, RuntimeAdmissionRejectionReason.MISSING_IDENTITY_SCOPE))
                .verifyComplete();

        StepVerifier.create(fixture.service.admitAt(new RuntimeAdmissionRequest(
                        fixture.workId,
                        null,
                        "tenant-a",
                        "principal-a",
                        RuntimeWorkClass.BACKGROUND,
                        "x".repeat(256)), fixture.now))
                .assertNext(result -> assertRejected(result, RuntimeAdmissionRejectionReason.INVALID_REQUEST))
                .verifyComplete();

        verifyNoInteractions(fixture.sessionStore, fixture.capacityStore);
    }

    @Test
    void convertsBusySessionsAndCapacityDenialsIntoExplicitAdmissionResults() {
        Fixture busySession = new Fixture();
        when(busySession.sessionStore.acquire(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(busySession.service.admitAt(busySession.interactiveRequest(), busySession.now))
                .assertNext(result -> assertRejected(result, RuntimeAdmissionRejectionReason.SESSION_BUSY))
                .verifyComplete();
        verify(busySession.capacityStore, never()).acquire(any());

        Fixture fullTenant = new Fixture();
        when(fullTenant.sessionStore.acquire(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.just(fullTenant.session(RuntimeLeaseStatus.ACTIVE)));
        when(fullTenant.capacityStore.acquire(any())).thenReturn(Mono.just(
                new CapacityPermitStore.AcquireResult.Rejected(
                        RuntimeAdmissionRejectionReason.TENANT_CAPACITY_EXCEEDED)));

        StepVerifier.create(fullTenant.service.admitAt(fullTenant.interactiveRequest(), fullTenant.now))
                .assertNext(result -> assertRejected(result,
                        RuntimeAdmissionRejectionReason.TENANT_CAPACITY_EXCEEDED))
                .verifyComplete();
    }

    @Test
    void renewsLeasesAndFailsClosedForCancellationOrStaleFences() {
        Fixture renewed = new Fixture();
        RuntimeAdmissionLease lease = renewed.interactiveLease(RuntimeLeaseStatus.ACTIVE, RuntimeLeaseStatus.ACTIVE);
        when(renewed.sessionStore.renew(eq(renewed.sessionId), eq(lease.sessionLease().orElseThrow().fence()),
                eq(renewed.now), eq(renewed.expiresAt(renewed.now))))
                .thenReturn(Mono.just(renewed.session(RuntimeLeaseStatus.ACTIVE)));
        when(renewed.capacityStore.renew(eq(lease.capacityPermit().fence()), eq(renewed.now),
                eq(renewed.expiresAt(renewed.now))))
                .thenReturn(Mono.just(renewed.capacity(RuntimeWorkClass.INTERACTIVE, RuntimeLeaseStatus.ACTIVE)));

        StepVerifier.create(renewed.service.renewAt(lease, renewed.now))
                .assertNext(result -> {
                    assertThat(result.sessionLease()).hasValueSatisfying(session ->
                            assertThat(session.status()).isEqualTo(RuntimeLeaseStatus.ACTIVE));
                    assertThat(result.capacityPermit().status()).isEqualTo(RuntimeLeaseStatus.ACTIVE);
                })
                .verifyComplete();

        Fixture cancellationObserved = new Fixture();
        RuntimeAdmissionLease cancellable = cancellationObserved.interactiveLease(
                RuntimeLeaseStatus.ACTIVE, RuntimeLeaseStatus.ACTIVE);
        when(cancellationObserved.sessionStore.renew(any(), any(), any(), any()))
                .thenReturn(Mono.just(cancellationObserved.session(RuntimeLeaseStatus.CANCEL_REQUESTED)));
        when(cancellationObserved.capacityStore.renew(any(), any(), any()))
                .thenReturn(Mono.just(cancellationObserved.capacity(
                        RuntimeWorkClass.INTERACTIVE, RuntimeLeaseStatus.CANCEL_REQUESTED)));

        StepVerifier.create(cancellationObserved.service.renewAt(cancellable, cancellationObserved.now))
                .expectError(RuntimeAdmissionCancellationRequestedException.class)
                .verify();

        Fixture stale = new Fixture();
        RuntimeAdmissionLease staleLease = stale.interactiveLease(RuntimeLeaseStatus.ACTIVE, RuntimeLeaseStatus.ACTIVE);
        when(stale.sessionStore.renew(any(), any(), any(), any())).thenReturn(Mono.empty());

        StepVerifier.create(stale.service.renewAt(staleLease, stale.now))
                .expectError(StaleRuntimeAdmissionFenceException.class)
                .verify();
        verify(stale.capacityStore, never()).renew(any(), any(), any());
    }

    @Test
    void recordsCancellationReleaseAndExpiryReconciliationAgainstCurrentFencesOnly() {
        Fixture fixture = new Fixture();
        RuntimeAdmissionLease lease = fixture.interactiveLease(RuntimeLeaseStatus.ACTIVE, RuntimeLeaseStatus.ACTIVE);
        when(fixture.sessionStore.requestCancel(any(), any(), any(), eq("user requested stop")))
                .thenReturn(Mono.just(fixture.session(RuntimeLeaseStatus.CANCEL_REQUESTED)));
        when(fixture.capacityStore.requestCancel(any(), any(), eq("user requested stop")))
                .thenReturn(Mono.just(fixture.capacity(
                        RuntimeWorkClass.INTERACTIVE, RuntimeLeaseStatus.CANCEL_REQUESTED)));

        StepVerifier.create(fixture.service.requestCancelAt(lease, fixture.now, "user requested stop"))
                .assertNext(cancelled -> {
                    assertThat(cancelled.sessionLease()).hasValueSatisfying(session ->
                            assertThat(session.status()).isEqualTo(RuntimeLeaseStatus.CANCEL_REQUESTED));
                    assertThat(cancelled.capacityPermit().status())
                            .isEqualTo(RuntimeLeaseStatus.CANCEL_REQUESTED);
                })
                .verifyComplete();

        when(fixture.sessionStore.release(any(), any(), eq(fixture.now))).thenReturn(Mono.just(true));
        when(fixture.capacityStore.release(any(), eq(fixture.now))).thenReturn(Mono.just(true));
        StepVerifier.create(fixture.service.releaseAt(lease, fixture.now))
                .verifyComplete();

        when(fixture.sessionStore.reconcileExpired(fixture.now, 4)).thenReturn(Mono.just(2L));
        when(fixture.capacityStore.reconcileExpired(fixture.now, 4)).thenReturn(Mono.just(3L));
        StepVerifier.create(fixture.service.reconcileExpiredAt(fixture.now, 4))
                .expectNext(new RuntimeAdmissionService.ReconciliationReport(2, 3))
                .verifyComplete();
        StepVerifier.create(fixture.service.reconcileExpiredAt(fixture.now, 0))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("batchSize"))
                .verify();

        Fixture staleRelease = new Fixture();
        RuntimeAdmissionLease staleLease = staleRelease.interactiveLease(
                RuntimeLeaseStatus.ACTIVE, RuntimeLeaseStatus.ACTIVE);
        when(staleRelease.sessionStore.release(any(), any(), any())).thenReturn(Mono.just(true));
        when(staleRelease.capacityStore.release(any(), any())).thenReturn(Mono.just(false));
        StepVerifier.create(staleRelease.service.releaseAt(staleLease, staleRelease.now))
                .expectError(StaleRuntimeAdmissionFenceException.class)
                .verify();
    }

    @Test
    void cancelsRemoteInteractiveAndBackgroundWorkOnlyWhileTheDurableLeasesAreActive() {
        Fixture interactive = new Fixture();
        CapacityPermit activeInteractive = interactive.capacity(
                RuntimeWorkClass.INTERACTIVE, RuntimeLeaseStatus.ACTIVE);
        when(interactive.capacityStore.findActive(interactive.workId)).thenReturn(Mono.just(activeInteractive));
        when(interactive.sessionStore.findActive(interactive.sessionId))
                .thenReturn(Mono.just(interactive.session(RuntimeLeaseStatus.ACTIVE)));
        when(interactive.sessionStore.requestCancel(any(), any(), any(), eq("operator stop")))
                .thenReturn(Mono.just(interactive.session(RuntimeLeaseStatus.CANCEL_REQUESTED)));
        when(interactive.capacityStore.requestCancel(any(), any(), eq("operator stop")))
                .thenReturn(Mono.just(interactive.capacity(
                        RuntimeWorkClass.INTERACTIVE, RuntimeLeaseStatus.CANCEL_REQUESTED)));

        StepVerifier.create(interactive.service.requestCancelAt(
                        interactive.workId, interactive.sessionId, interactive.now, "operator stop"))
                .expectNext(RuntimeAdmissionService.RemoteCancellationResult.REQUESTED)
                .verifyComplete();

        Fixture background = new Fixture();
        when(background.capacityStore.findActive(background.workId)).thenReturn(Mono.just(background.capacity(
                RuntimeWorkClass.BACKGROUND, RuntimeLeaseStatus.ACTIVE)));
        when(background.capacityStore.requestCancel(any(), any(), eq("operator stop")))
                .thenReturn(Mono.just(background.capacity(
                        RuntimeWorkClass.BACKGROUND, RuntimeLeaseStatus.CANCEL_REQUESTED)));

        StepVerifier.create(background.service.requestCancelAt(
                        background.workId, null, background.now, "operator stop"))
                .expectNext(RuntimeAdmissionService.RemoteCancellationResult.REQUESTED)
                .verifyComplete();
        verifyNoInteractions(background.sessionStore);

        Fixture notActive = new Fixture();
        when(notActive.capacityStore.findActive(notActive.workId)).thenReturn(Mono.empty());
        StepVerifier.create(notActive.service.requestCancelAt(
                        notActive.workId, null, notActive.now, "operator stop"))
                .expectNext(RuntimeAdmissionService.RemoteCancellationResult.NOT_ACTIVE)
                .verifyComplete();

        Fixture elapsed = new Fixture();
        CapacityPermit elapsedPermit = elapsed.expiredCapacity(RuntimeWorkClass.INTERACTIVE);
        when(elapsed.capacityStore.findActive(elapsed.workId)).thenReturn(Mono.just(elapsedPermit));
        when(elapsed.capacityStore.expireIfElapsed(elapsedPermit.fence(), elapsed.now))
                .thenReturn(Mono.just(true));
        StepVerifier.create(elapsed.service.requestCancelAt(
                        elapsed.workId, elapsed.sessionId, elapsed.now, "orphan reconciliation"))
                .expectNext(RuntimeAdmissionService.RemoteCancellationResult.NOT_ACTIVE)
                .verifyComplete();
        verify(elapsed.capacityStore).expireIfElapsed(elapsedPermit.fence(), elapsed.now);
        verify(elapsed.capacityStore, never()).requestCancel(any(), any(), any());
        verifyNoInteractions(elapsed.sessionStore);

        Fixture heartbeatWon = new Fixture();
        CapacityPermit staleSnapshot = heartbeatWon.expiredCapacity(RuntimeWorkClass.INTERACTIVE);
        CapacityPermit renewedPermit = heartbeatWon.capacity(
                RuntimeWorkClass.INTERACTIVE,
                RuntimeLeaseStatus.ACTIVE);
        when(heartbeatWon.capacityStore.findActive(heartbeatWon.workId))
                .thenReturn(Mono.just(staleSnapshot), Mono.just(renewedPermit));
        when(heartbeatWon.capacityStore.expireIfElapsed(staleSnapshot.fence(), heartbeatWon.now))
                .thenReturn(Mono.just(false));
        when(heartbeatWon.sessionStore.findActive(heartbeatWon.sessionId))
                .thenReturn(Mono.just(heartbeatWon.session(RuntimeLeaseStatus.ACTIVE)));
        when(heartbeatWon.sessionStore.requestCancel(any(), any(), any(), eq("orphan reconciliation")))
                .thenReturn(Mono.just(heartbeatWon.session(RuntimeLeaseStatus.CANCEL_REQUESTED)));
        when(heartbeatWon.capacityStore.requestCancel(any(), any(), eq("orphan reconciliation")))
                .thenReturn(Mono.just(heartbeatWon.capacity(
                        RuntimeWorkClass.INTERACTIVE,
                        RuntimeLeaseStatus.CANCEL_REQUESTED)));
        StepVerifier.create(heartbeatWon.service.requestCancelAt(
                        heartbeatWon.workId,
                        heartbeatWon.sessionId,
                        heartbeatWon.now,
                        "orphan reconciliation"))
                .expectNext(RuntimeAdmissionService.RemoteCancellationResult.REQUESTED)
                .verifyComplete();

        StepVerifier.create(interactive.service.requestCancelAt(
                        interactive.workId, null, interactive.now, "operator stop"))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("sessionId"))
                .verify();
    }

    @Test
    void combinesGrantedAdmissionAndReleaseWithCallerMutationsButRejectsOtherPaths() {
        Fixture granted = new Fixture();
        granted.grantInteractive();

        StepVerifier.create(granted.service.admitThen(granted.interactiveRequest(), lease ->
                        Mono.just("started:" + lease.workId())))
                .expectNext("started:" + granted.workId)
                .verifyComplete();

        RuntimeAdmissionLease lease = granted.interactiveLease(RuntimeLeaseStatus.ACTIVE, RuntimeLeaseStatus.ACTIVE);
        when(granted.sessionStore.release(any(), any(), any())).thenReturn(Mono.just(true));
        when(granted.capacityStore.release(any(), any())).thenReturn(Mono.just(true));
        StepVerifier.create(granted.service.releaseThen(lease, () -> Mono.just("released")))
                .expectNext("released")
                .verifyComplete();

        Fixture rejected = new Fixture();
        when(rejected.sessionStore.acquire(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Mono.empty());
        StepVerifier.create(rejected.service.admitThen(rejected.interactiveRequest(), leaseValue -> Mono.just("never")))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(RuntimeAdmissionRejectedException.class);
                    assertThat(((RuntimeAdmissionRejectedException) error).reason())
                            .isEqualTo(RuntimeAdmissionRejectionReason.SESSION_BUSY);
                })
                .verify();

        StepVerifier.create(granted.service.admitThen(new RuntimeAdmissionRequest(
                        granted.workId,
                        null,
                        null,
                        null,
                        RuntimeWorkClass.STATUS,
                        null), leaseValue -> Mono.just("never")))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void usesTheDatabaseClockForSystemWorkAndDoesNotRequireAnIdentityScopeForIt() {
        RuntimeAdmissionDatabaseClock databaseClock = mock(RuntimeAdmissionDatabaseClock.class);
        Fixture fixture = new Fixture(databaseClock);
        Instant databaseNow = fixture.now.plusSeconds(17);
        when(databaseClock.now()).thenReturn(Mono.just(databaseNow));
        AtomicReference<CapacityPermitStore.AcquireCommand> acquired = new AtomicReference<>();
        when(fixture.capacityStore.acquire(any())).thenAnswer(invocation -> {
            acquired.set(invocation.getArgument(0));
            return Mono.just(new CapacityPermitStore.AcquireResult.Granted(new CapacityPermit(
                    RuntimeWorkClass.SYSTEM,
                    new RuntimeLeaseFence(fixture.workId, fixture.ownerId, fixture.capacityToken, 1),
                    RuntimeLeaseStatus.ACTIVE,
                    databaseNow,
                    databaseNow,
                    fixture.expiresAt(databaseNow),
                    null)));
        });

        StepVerifier.create(fixture.service.admit(new RuntimeAdmissionRequest(
                        fixture.workId,
                        null,
                        null,
                        null,
                        RuntimeWorkClass.SYSTEM,
                        fixture.ownerId)))
                .assertNext(result -> assertThat(result).isInstanceOf(RuntimeAdmissionResult.Granted.class))
                .verifyComplete();

        CapacityPermitStore.AcquireCommand command = acquired.get();
        assertThat(command).isNotNull();
        assertThat(command.scope()).isNull();
        assertThat(command.now()).isEqualTo(databaseNow);
        assertThat(command.expiresAt()).isEqualTo(fixture.expiresAt(databaseNow));
        verifyNoInteractions(fixture.sessionStore);
    }

    private static void assertRejected(
            RuntimeAdmissionResult result,
            RuntimeAdmissionRejectionReason expectedReason
    ) {
        assertThat(result).isInstanceOf(RuntimeAdmissionResult.Rejected.class);
        assertThat(((RuntimeAdmissionResult.Rejected) result).reason()).isEqualTo(expectedReason);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static TransactionalOperator immediateTransactions() {
        TransactionalOperator operator = mock(TransactionalOperator.class);
        when(operator.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
        return operator;
    }

    private static final class Fixture {

        private static final Duration LEASE_DURATION = Duration.ofSeconds(60);

        private final Instant now = Instant.parse("2026-07-12T10:00:00Z");
        private final UUID workId = UUID.fromString("00000000-0000-0000-0000-000000000701");
        private final UUID sessionId = UUID.fromString("00000000-0000-0000-0000-000000000702");
        private final UUID sessionToken = UUID.fromString("00000000-0000-0000-0000-000000000703");
        private final UUID capacityToken = UUID.fromString("00000000-0000-0000-0000-000000000704");
        private final String ownerId = "runtime-owner";
        private final SessionTurnLeaseStore sessionStore = mock(SessionTurnLeaseStore.class);
        private final CapacityPermitStore capacityStore = mock(CapacityPermitStore.class);
        private final RuntimeAdmissionService service;

        private Fixture() {
            this(null);
        }

        private Fixture(RuntimeAdmissionDatabaseClock databaseClock) {
            service = new RuntimeAdmissionService(
                    sessionStore,
                    capacityStore,
                    new RuntimeAdmissionPolicy(),
                    immediateTransactions(),
                    RuntimeAdmissionLimits.uniform(LEASE_DURATION, 3, 2),
                    () -> now,
                    namespace -> namespace.startsWith("runtime-admission-session-token:")
                            ? sessionToken
                            : capacityToken,
                    databaseClock);
        }

        private RuntimeAdmissionRequest interactiveRequest() {
            return new RuntimeAdmissionRequest(
                    workId,
                    sessionId,
                    "tenant-a",
                    "principal-a",
                    RuntimeWorkClass.INTERACTIVE,
                    ownerId);
        }

        private void grantInteractive() {
            when(sessionStore.acquire(any(), any(), any(), any(), any(), any(), any()))
                    .thenReturn(Mono.just(session(RuntimeLeaseStatus.ACTIVE)));
            when(capacityStore.acquire(any())).thenReturn(Mono.just(
                    new CapacityPermitStore.AcquireResult.Granted(
                            capacity(RuntimeWorkClass.INTERACTIVE, RuntimeLeaseStatus.ACTIVE))));
        }

        private RuntimeAdmissionLease interactiveLease(
                RuntimeLeaseStatus sessionStatus,
                RuntimeLeaseStatus capacityStatus
        ) {
            return new RuntimeAdmissionLease(
                    workId,
                    RuntimeWorkClass.INTERACTIVE,
                    Optional.of(session(sessionStatus)),
                    capacity(RuntimeWorkClass.INTERACTIVE, capacityStatus));
        }

        private SessionTurnLease session(RuntimeLeaseStatus status) {
            return new SessionTurnLease(
                    sessionId,
                    RuntimeWorkClass.INTERACTIVE,
                    new RuntimeLeaseFence(workId, ownerId, sessionToken, 1),
                    status,
                    now,
                    now,
                    expiresAt(now),
                    status == RuntimeLeaseStatus.CANCEL_REQUESTED ? now : null);
        }

        private CapacityPermit capacity(RuntimeWorkClass workClass, RuntimeLeaseStatus status) {
            return new CapacityPermit(
                    workClass,
                    new RuntimeLeaseFence(workId, ownerId, capacityToken, 1),
                    status,
                    now,
                    now,
                    expiresAt(now),
                    status == RuntimeLeaseStatus.CANCEL_REQUESTED ? now : null);
        }

        private CapacityPermit expiredCapacity(RuntimeWorkClass workClass) {
            return new CapacityPermit(
                    workClass,
                    new RuntimeLeaseFence(workId, ownerId, capacityToken, 1),
                    RuntimeLeaseStatus.ACTIVE,
                    now.minusSeconds(120),
                    now.minusSeconds(61),
                    now.minusSeconds(1),
                    null);
        }

        private Instant expiresAt(Instant timestamp) {
            return timestamp.plus(LEASE_DURATION);
        }
    }
}
