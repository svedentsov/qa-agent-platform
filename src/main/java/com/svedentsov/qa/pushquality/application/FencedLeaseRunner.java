package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushWorkerLeaseMetricsPort.LeaseEvent;
import com.svedentsov.qa.pushquality.application
        .PushWorkerLeaseMetricsPort.QueueSnapshot;
import com.svedentsov.qa.pushquality.application
        .PushWorkerLeaseMetricsPort.WorkerKind;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.MonoSink;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Owns one processor subscription and its fenced heartbeat.
 *
 * <p>Once renewal is lost, a natural processor termination may finish its
 * physical cleanup for a bounded grace period, but its value is never exposed
 * as a successful completion. Expiry of that grace cancels the processor.</p>
 */
public final class FencedLeaseRunner {

    private static final Duration MAX_HEARTBEAT = Duration.ofSeconds(30);
    private static final Duration MAX_CLEANUP_GRACE = Duration.ofSeconds(30);

    private final PushWorkerLeaseMetricsPort metrics;

    public FencedLeaseRunner(PushWorkerLeaseMetricsPort metrics) {
        this.metrics = Objects.requireNonNull(metrics, "metrics");
    }

    public static FencedLeaseRunner noop() {
        return new FencedLeaseRunner(PushWorkerLeaseMetricsPort.noop());
    }

    public <T> Mono<FenceOutcome<T>> run(
            WorkerKind worker,
            Duration leaseDuration,
            Supplier<Mono<Boolean>> renewer,
            Supplier<Mono<T>> processor
    ) {
        Objects.requireNonNull(worker, "worker");
        Duration lease = positive(leaseDuration, "leaseDuration");
        Objects.requireNonNull(renewer, "renewer");
        Objects.requireNonNull(processor, "processor");
        Duration heartbeatEvery = heartbeatInterval(lease);
        Duration grace = cleanupGrace(lease);

        return Mono.create(sink -> {
            Execution<T> execution = new Execution<>(
                    worker,
                    heartbeatEvery,
                    grace,
                    renewer,
                    processor,
                    sink
            );
            sink.onCancel(execution::cancel);
            execution.start();
        });
    }

    public Mono<Void> observeQueue(
            WorkerKind worker,
            Supplier<Mono<QueueSnapshot>> observation
    ) {
        Objects.requireNonNull(worker, "worker");
        Objects.requireNonNull(observation, "observation");
        return Mono.defer(() -> {
            Mono<QueueSnapshot> source = observation.get();
            if (source == null) {
                return Mono.empty();
            }
            return source
                    .doOnNext(snapshot -> metrics.observeQueue(
                            worker,
                            snapshot
                    ))
                    .onErrorResume(ignored -> Mono.empty())
                    .then();
        });
    }

    public static Duration heartbeatInterval(Duration leaseDuration) {
        Duration interval = positive(
                leaseDuration,
                "leaseDuration"
        ).dividedBy(3);
        if (interval.isZero()) {
            interval = Duration.ofMillis(1);
        }
        return interval.compareTo(MAX_HEARTBEAT) > 0
                ? MAX_HEARTBEAT
                : interval;
    }

    public static Duration cleanupGrace(Duration leaseDuration) {
        Duration lease = positive(leaseDuration, "leaseDuration");
        return lease.compareTo(MAX_CLEANUP_GRACE) > 0
                ? MAX_CLEANUP_GRACE
                : lease;
    }

    private static <T> Mono<T> requiredProcessor(
            Supplier<Mono<T>> processor
    ) {
        Mono<T> result;
        try {
            result = processor.get();
        } catch (Throwable error) {
            return Mono.error(error);
        }
        return result == null
                ? Mono.error(new IllegalStateException(
                        "lease processor returned null"
                ))
                : result;
    }

    private static Mono<Boolean> requiredRenewal(
            Supplier<Mono<Boolean>> renewer
    ) {
        Mono<Boolean> result;
        try {
            result = renewer.get();
        } catch (Throwable error) {
            return Mono.error(error);
        }
        return result == null
                ? Mono.error(new IllegalStateException(
                        "lease renewer returned null"
                ))
                : result.defaultIfEmpty(false);
    }

    private static Duration positive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    private final class Execution<T> {

        private final WorkerKind worker;
        private final Duration heartbeatEvery;
        private final Duration grace;
        private final Supplier<Mono<Boolean>> renewer;
        private final Supplier<Mono<T>> processor;
        private final MonoSink<FenceOutcome<T>> sink;
        private final AtomicBoolean terminal = new AtomicBoolean();
        private final AtomicBoolean leaseLost = new AtomicBoolean();
        private final AtomicReference<Throwable> leaseFailure =
                new AtomicReference<>();
        private final AtomicReference<Disposable> processorSubscription =
                new AtomicReference<>();
        private final AtomicReference<Disposable> heartbeatSubscription =
                new AtomicReference<>();
        private final AtomicReference<Disposable> graceSubscription =
                new AtomicReference<>();

        private Execution(
                WorkerKind worker,
                Duration heartbeatEvery,
                Duration grace,
                Supplier<Mono<Boolean>> renewer,
                Supplier<Mono<T>> processor,
                MonoSink<FenceOutcome<T>> sink
        ) {
            this.worker = worker;
            this.heartbeatEvery = heartbeatEvery;
            this.grace = grace;
            this.renewer = renewer;
            this.processor = processor;
            this.sink = sink;
        }

        private void start() {
            Disposable heartbeat = Flux.interval(
                            heartbeatEvery,
                            heartbeatEvery
                    )
                    .concatMap(ignored -> requiredRenewal(renewer)
                            .timeout(heartbeatEvery), 1)
                    .contextWrite(context -> context.putAll(
                            sink.contextView()
                    ))
                    .subscribe(
                            this::renewed,
                            this::renewalError
                    );
            install(heartbeatSubscription, heartbeat);
            if (terminal.get()) {
                return;
            }
            Disposable processing = requiredProcessor(processor)
                    .contextWrite(context -> context.putAll(
                            sink.contextView()
                    ))
                    .subscribe(
                            this::processorValue,
                            this::processorError,
                            this::processorEmpty
                    );
            install(processorSubscription, processing);
        }

        private void processorValue(T value) {
            processorFinished(FenceOutcome.completed(value));
        }

        private void processorError(Throwable failure) {
            processorFinished(FenceOutcome.failed(failure));
        }

        private void processorEmpty() {
            processorFinished(FenceOutcome.empty());
        }

        private void processorFinished(FenceOutcome<T> normal) {
            FenceOutcome<T> outcome = leaseLost.get()
                    ? FenceOutcome.leaseLost(
                            requiredLeaseFailure(),
                            false
                    )
                    : normal;
            finish(outcome);
        }

        private void renewed(Boolean renewed) {
            if (Boolean.TRUE.equals(renewed)) {
                metrics.recordLeaseEvent(worker, LeaseEvent.RENEWED);
                return;
            }
            loseLease(new LeaseLostException(), LeaseEvent.LOST);
        }

        private void renewalError(Throwable failure) {
            loseLease(failure, LeaseEvent.RENEW_ERROR);
        }

        private void loseLease(Throwable failure, LeaseEvent event) {
            if (terminal.get()
                    || !leaseLost.compareAndSet(false, true)) {
                return;
            }
            leaseFailure.set(Objects.requireNonNull(failure, "failure"));
            metrics.recordLeaseEvent(worker, event);
            dispose(heartbeatSubscription);
            Disposable timer = Mono.delay(grace)
                    .contextWrite(context -> context.putAll(
                            sink.contextView()
                    ))
                    .subscribe(ignored -> cleanupTimedOut());
            install(graceSubscription, timer);
        }

        private void cleanupTimedOut() {
            if (!terminal.compareAndSet(false, true)) {
                return;
            }
            metrics.recordLeaseEvent(worker, LeaseEvent.CLEANUP_TIMEOUT);
            dispose(processorSubscription);
            dispose(heartbeatSubscription);
            sink.success(FenceOutcome.leaseLost(
                    requiredLeaseFailure(),
                    true
            ));
        }

        private void finish(FenceOutcome<T> outcome) {
            if (!terminal.compareAndSet(false, true)) {
                return;
            }
            dispose(heartbeatSubscription);
            dispose(graceSubscription);
            sink.success(outcome);
        }

        private void cancel() {
            if (!terminal.compareAndSet(false, true)) {
                return;
            }
            metrics.recordLeaseEvent(worker, LeaseEvent.CANCELLED);
            dispose(heartbeatSubscription);
            dispose(graceSubscription);
            dispose(processorSubscription);
        }

        private Throwable requiredLeaseFailure() {
            Throwable failure = leaseFailure.get();
            return failure == null ? new LeaseLostException() : failure;
        }

        private void install(
                AtomicReference<Disposable> target,
                Disposable disposable
        ) {
            Disposable previous = target.getAndSet(disposable);
            if (previous != null) {
                previous.dispose();
            }
            if (terminal.get()) {
                disposable.dispose();
            }
        }

        private void dispose(AtomicReference<Disposable> target) {
            Disposable disposable = target.getAndSet(null);
            if (disposable != null) {
                disposable.dispose();
            }
        }
    }

    public enum FenceStatus {
        COMPLETED,
        EMPTY,
        FAILED,
        LEASE_LOST
    }

    public record FenceOutcome<T>(
            FenceStatus status,
            T value,
            Throwable failure,
            boolean cleanupTimedOut
    ) {

        public FenceOutcome {
            Objects.requireNonNull(status, "status");
            if (status == FenceStatus.COMPLETED && value == null) {
                throw new IllegalArgumentException(
                        "completed fence outcome requires a value"
                );
            }
            if ((status == FenceStatus.FAILED
                    || status == FenceStatus.LEASE_LOST)
                    != (failure != null)) {
                throw new IllegalArgumentException(
                        "fence failure binding is invalid"
                );
            }
            if (cleanupTimedOut && status != FenceStatus.LEASE_LOST) {
                throw new IllegalArgumentException(
                        "cleanup timeout requires lost lease"
                );
            }
        }

        public static <T> FenceOutcome<T> completed(T value) {
            return new FenceOutcome<>(
                    FenceStatus.COMPLETED,
                    Objects.requireNonNull(value, "value"),
                    null,
                    false
            );
        }

        public static <T> FenceOutcome<T> empty() {
            return new FenceOutcome<>(
                    FenceStatus.EMPTY,
                    null,
                    null,
                    false
            );
        }

        public static <T> FenceOutcome<T> failed(Throwable failure) {
            return new FenceOutcome<>(
                    FenceStatus.FAILED,
                    null,
                    Objects.requireNonNull(failure, "failure"),
                    false
            );
        }

        public static <T> FenceOutcome<T> leaseLost(
                Throwable failure,
                boolean cleanupTimedOut
        ) {
            return new FenceOutcome<>(
                    FenceStatus.LEASE_LOST,
                    null,
                    Objects.requireNonNull(failure, "failure"),
                    cleanupTimedOut
            );
        }
    }

    public static final class LeaseLostException
            extends RuntimeException {

        public LeaseLostException() {
            super("worker lease was lost");
        }
    }
}
