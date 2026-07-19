package com.svedentsov.qa.orchestration.runtime.admission;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Signal;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/** Composes admission, heartbeat, cancellation observation and fenced cleanup around one Mono. */
@Component
public class RuntimeAdmissionExecutionGuard {

    private final RuntimeAdmissionService admissionService;

    RuntimeAdmissionExecutionGuard(RuntimeAdmissionService admissionService) {
        this.admissionService = Objects.requireNonNull(admissionService, "admissionService");
    }

    public Mono<Void> acceptControl(RuntimeWorkClass commandClass) {
        RuntimeWorkClass value = Objects.requireNonNull(commandClass, "commandClass");
        return admissionService.admit(new RuntimeAdmissionRequest(
                        null, null, null, null, value, null))
                .flatMap(result -> switch (result) {
                    case RuntimeAdmissionResult.Bypassed ignored -> Mono.empty();
                    case RuntimeAdmissionResult.Rejected rejected -> Mono.error(
                            new RuntimeAdmissionRejectedException(value, rejected.reason()));
                    case RuntimeAdmissionResult.Granted granted -> admissionService.release(granted.lease())
                            .then(Mono.error(new IllegalStateException(
                                    "Control command unexpectedly acquired execution capacity")));
                });
    }

    /** Explicit terminal release for a caller terminalizer whose durable mutation failed to start. */
    public Mono<Void> releaseTerminal(RuntimeAdmissionLease lease) {
        return admissionService.release(Objects.requireNonNull(lease, "lease"));
    }

    public <T> Mono<T> execute(
            RuntimeAdmissionRequest request,
            Supplier<Mono<T>> execution
    ) {
        Supplier<Mono<T>> work = Objects.requireNonNull(execution, "execution");
        return execute(request, ignored -> work.get(), this::releaseTerminally);
    }

    public <T> Mono<T> execute(
            RuntimeAdmissionRequest request,
            Function<RuntimeAdmissionLease, Mono<T>> execution
    ) {
        return execute(request, execution, this::releaseTerminally);
    }

    /**
     * Runs one admitted execution and delegates its sole terminal signal to the caller.
     * The terminalizer must release the supplied lease, normally by composing
     * {@link RuntimeAdmissionService#releaseThen(RuntimeAdmissionLease, Supplier)}
     * with the durable task transition. The execution signal is not exposed until
     * that terminalizer succeeds, so a stale owner cannot report false success.
     */
    public <T> Mono<T> execute(
            RuntimeAdmissionRequest request,
            Function<RuntimeAdmissionLease, Mono<T>> execution,
            BiFunction<RuntimeAdmissionLease, TerminalSignal<T>, Mono<Void>> terminalizer
    ) {
        RuntimeAdmissionRequest value = Objects.requireNonNull(request, "request");
        Function<RuntimeAdmissionLease, Mono<T>> work = Objects.requireNonNull(execution, "execution");
        BiFunction<RuntimeAdmissionLease, TerminalSignal<T>, Mono<Void>> terminal = Objects.requireNonNull(
                terminalizer,
                "terminalizer");
        return admissionService.admit(value)
                .flatMap(result -> switch (result) {
                    case RuntimeAdmissionResult.Granted granted -> underLease(granted.lease(), work, terminal);
                    case RuntimeAdmissionResult.Rejected rejected -> Mono.error(
                            new RuntimeAdmissionRejectedException(value.workClass(), rejected.reason()));
                    case RuntimeAdmissionResult.Bypassed ignored -> Mono.error(new IllegalArgumentException(
                            "Bypass command cannot open an execution scope"));
                });
    }

    private <T> Mono<T> underLease(
            RuntimeAdmissionLease initialLease,
            Function<RuntimeAdmissionLease, Mono<T>> execution,
            BiFunction<RuntimeAdmissionLease, TerminalSignal<T>, Mono<Void>> terminalizer
    ) {
        AtomicReference<RuntimeAdmissionLease> current = new AtomicReference<>(initialLease);
        return Mono.usingWhen(
                Mono.just(current),
                leaseRef -> guardedExecution(leaseRef, execution, terminalizer),
                ignored -> Mono.empty(),
                (ignored, error) -> Mono.empty(),
                this::bestEffortCancelRelease);
    }

    private <T> Mono<T> guardedExecution(
            AtomicReference<RuntimeAdmissionLease> current,
            Function<RuntimeAdmissionLease, Mono<T>> execution,
            BiFunction<RuntimeAdmissionLease, TerminalSignal<T>, Mono<Void>> terminalizer
    ) {
        Mono<T> work = Mono.defer(() -> Objects.requireNonNull(
                        execution.apply(current.get()),
                        "execution result"))
                .contextWrite(context -> context.put(RuntimeAdmissionLease.class, current.get()));
        Mono<T> heartbeatFailure = Flux.interval(admissionService.recommendedHeartbeatInterval())
                .concatMap(ignored -> admissionService.renew(current.get())
                        .doOnNext(current::set))
                .then(Mono.never());
        return Mono.firstWithSignal(work, heartbeatFailure)
                .materialize()
                .flatMap(signal -> Mono.defer(() -> Objects.requireNonNull(
                                terminalizer.apply(current.get(), TerminalSignal.from(signal)),
                                "terminalizer result"))
                        .contextWrite(context -> context.put(RuntimeAdmissionLease.class, current.get()))
                        .then(replay(signal)));
    }

    private <T> Mono<Void> releaseTerminally(
            RuntimeAdmissionLease lease,
            TerminalSignal<T> ignored
    ) {
        return admissionService.release(lease);
    }

    private Mono<Void> bestEffortCancelRelease(AtomicReference<RuntimeAdmissionLease> current) {
        return admissionService.release(current.get())
                .onErrorResume(error -> Mono.empty());
    }

    private static <T> Mono<T> replay(Signal<T> signal) {
        if (signal.isOnError()) {
            return Mono.error(Objects.requireNonNull(signal.getThrowable(), "terminal error"));
        }
        if (signal.isOnNext()) {
            return Mono.just(Objects.requireNonNull(signal.get(), "terminal value"));
        }
        return Mono.empty();
    }

    public record TerminalSignal<T>(Kind kind, T value, Throwable error) {

        public TerminalSignal {
            kind = Objects.requireNonNull(kind, "kind");
            if (kind == Kind.VALUE && value == null) {
                throw new IllegalArgumentException("VALUE signal requires a value");
            }
            if (kind == Kind.ERROR && error == null) {
                throw new IllegalArgumentException("ERROR signal requires an error");
            }
            if (kind != Kind.VALUE && value != null) {
                throw new IllegalArgumentException(kind + " signal cannot carry a value");
            }
            if (kind != Kind.ERROR && error != null) {
                throw new IllegalArgumentException(kind + " signal cannot carry an error");
            }
        }

        static <T> TerminalSignal<T> from(Signal<T> signal) {
            if (signal.isOnError()) {
                return new TerminalSignal<>(Kind.ERROR, null, signal.getThrowable());
            }
            if (signal.isOnNext()) {
                return new TerminalSignal<>(Kind.VALUE, signal.get(), null);
            }
            return new TerminalSignal<>(Kind.EMPTY, null, null);
        }

        public boolean isCancellation() {
            return kind == Kind.ERROR && error instanceof java.util.concurrent.CancellationException;
        }

        public enum Kind {
            VALUE,
            EMPTY,
            ERROR
        }
    }
}
