package com.svedentsov.qa.orchestration.runtime.admission;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RuntimeAdmissionExecutionGuardTest {

    private final RuntimeAdmissionService admission = mock(RuntimeAdmissionService.class);
    private final RuntimeAdmissionExecutionGuard guard = new RuntimeAdmissionExecutionGuard(admission);

    @Test
    void terminalizerRunsBeforeValueIsExposed() {
        RuntimeAdmissionLease lease = lease();
        AtomicReference<RuntimeAdmissionExecutionGuard.TerminalSignal<String>> observed = new AtomicReference<>();
        when(admission.admit(any())).thenReturn(Mono.just(new RuntimeAdmissionResult.Granted(lease)));
        when(admission.recommendedHeartbeatInterval()).thenReturn(Duration.ofHours(1));

        StepVerifier.create(guard.execute(
                        request(lease.workId()),
                        ignored -> Mono.just("done"),
                        (ignored, signal) -> Mono.fromRunnable(() -> observed.set(signal))))
                .expectNext("done")
                .verifyComplete();

        assertThat(observed.get()).isNotNull();
        assertThat(observed.get().kind())
                .isEqualTo(RuntimeAdmissionExecutionGuard.TerminalSignal.Kind.VALUE);
        assertThat(observed.get().value()).isEqualTo("done");
        verify(admission, never()).release(any());
    }

    @Test
    void staleFenceOnNormalCompletionCannotBecomeSuccess() {
        RuntimeAdmissionLease lease = lease();
        when(admission.admit(any())).thenReturn(Mono.just(new RuntimeAdmissionResult.Granted(lease)));
        when(admission.recommendedHeartbeatInterval()).thenReturn(Duration.ofHours(1));
        when(admission.release(lease)).thenReturn(Mono.error(new StaleRuntimeAdmissionFenceException()));

        StepVerifier.create(guard.execute(request(lease.workId()), () -> Mono.just("unsafe-success")))
                .expectError(StaleRuntimeAdmissionFenceException.class)
                .verify();
    }

    @Test
    void heartbeatCancellationIsDeliveredToCallerTerminalizer() {
        RuntimeAdmissionLease lease = lease();
        AtomicReference<RuntimeAdmissionExecutionGuard.TerminalSignal<String>> observed = new AtomicReference<>();
        when(admission.admit(any())).thenReturn(Mono.just(new RuntimeAdmissionResult.Granted(lease)));
        when(admission.recommendedHeartbeatInterval()).thenReturn(Duration.ofMillis(1));
        when(admission.renew(lease)).thenReturn(Mono.error(
                new RuntimeAdmissionCancellationRequestedException()));

        StepVerifier.create(guard.execute(
                        request(lease.workId()),
                        ignored -> Mono.<String>never(),
                        (ignored, signal) -> Mono.fromRunnable(() -> observed.set(signal))))
                .expectError(RuntimeAdmissionCancellationRequestedException.class)
                .verify();

        assertThat(observed.get()).isNotNull();
        assertThat(observed.get().isCancellation()).isTrue();
    }

    @Test
    void steerControlIsAcceptedWithoutExecutionLeaseOrRelease() {
        when(admission.admit(any())).thenReturn(Mono.just(new RuntimeAdmissionResult.Bypassed(
                RuntimeWorkClass.STEER,
                RuntimeAdmissionPolicy.BypassReason.STEER_CONTROL)));

        StepVerifier.create(guard.acceptControl(RuntimeWorkClass.STEER)).verifyComplete();

        verify(admission, never()).renew(any());
        verify(admission, never()).release(any());
    }

    private static RuntimeAdmissionRequest request(UUID workId) {
        return new RuntimeAdmissionRequest(
                workId,
                UUID.randomUUID(),
                "tenant-a",
                null,
                RuntimeWorkClass.INTERACTIVE,
                "guard-test");
    }

    private static RuntimeAdmissionLease lease() {
        UUID workId = UUID.randomUUID();
        Instant now = Instant.parse("2026-07-11T00:00:00Z");
        RuntimeLeaseFence fence = new RuntimeLeaseFence(
                workId,
                "guard-test",
                UUID.randomUUID(),
                1);
        return new RuntimeAdmissionLease(
                workId,
                RuntimeWorkClass.INTERACTIVE,
                Optional.empty(),
                new CapacityPermit(
                        RuntimeWorkClass.INTERACTIVE,
                        fence,
                        RuntimeLeaseStatus.ACTIVE,
                        now,
                        now,
                        now.plusSeconds(60),
                        null));
    }
}
