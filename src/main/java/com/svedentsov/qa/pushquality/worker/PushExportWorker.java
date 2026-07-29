package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.application.PushExportProcessor;
import com.svedentsov.qa.pushquality.application.PushExportFailure;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceOutcome;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceStatus;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .WorkerKind;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ClaimedExport;
import com.svedentsov.qa.pushquality.infrastructure.PushQualitySafeTelemetry;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .Stage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(
        prefix = "app.pushquality.export-worker",
        name = "enabled",
        havingValue = "true"
)
@EnableConfigurationProperties(PushExportWorkerProperties.class)
public final class PushExportWorker {

    private final ExportRepository repository;
    private final PushExportProcessor processor;
    private final PushExportWorkerProperties properties;
    private final Clock clock;
    private final String leaseOwner;
    private final PushQualitySafeTelemetry telemetry;
    private final FencedLeaseRunner leaseRunner;
    private final AtomicBoolean polling = new AtomicBoolean();

    @Autowired
    public PushExportWorker(
            ExportRepository repository,
            PushExportProcessor processor,
            PushExportWorkerProperties properties,
            PushQualitySafeTelemetry telemetry,
            PushWorkerLeaseMetricsPort leaseMetrics
    ) {
        this(
                repository,
                processor,
                properties,
                Clock.systemUTC(),
                "push-quality-export-" + UUID.randomUUID(),
                telemetry,
                leaseMetrics
        );
    }

    public PushExportWorker(
            ExportRepository repository,
            PushExportProcessor processor,
            PushExportWorkerProperties properties
    ) {
        this(
                repository,
                processor,
                properties,
                Clock.systemUTC(),
                "push-quality-export-" + UUID.randomUUID(),
                PushQualitySafeTelemetry.noop(),
                PushWorkerLeaseMetricsPort.noop()
        );
    }

    PushExportWorker(
            ExportRepository repository,
            PushExportProcessor processor,
            PushExportWorkerProperties properties,
            Clock clock,
            String leaseOwner
    ) {
        this(
                repository,
                processor,
                properties,
                clock,
                leaseOwner,
                PushQualitySafeTelemetry.noop(),
                PushWorkerLeaseMetricsPort.noop()
        );
    }

    PushExportWorker(
            ExportRepository repository,
            PushExportProcessor processor,
            PushExportWorkerProperties properties,
            Clock clock,
            String leaseOwner,
            PushQualitySafeTelemetry telemetry
    ) {
        this(
                repository,
                processor,
                properties,
                clock,
                leaseOwner,
                telemetry,
                PushWorkerLeaseMetricsPort.noop()
        );
    }

    PushExportWorker(
            ExportRepository repository,
            PushExportProcessor processor,
            PushExportWorkerProperties properties,
            Clock clock,
            String leaseOwner,
            PushQualitySafeTelemetry telemetry,
            PushWorkerLeaseMetricsPort leaseMetrics
    ) {
        this.repository = repository;
        this.processor = processor;
        this.properties = properties;
        this.clock = clock;
        this.leaseOwner = leaseOwner;
        this.telemetry = telemetry;
        this.leaseRunner = new FencedLeaseRunner(leaseMetrics);
    }

    @Scheduled(
            fixedDelayString = "${app.pushquality.export-worker.poll-delay:PT1S}",
            initialDelayString = "${app.pushquality.export-worker.initial-delay:PT5S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return processNext()
                    .onErrorResume(ignored -> Mono.empty())
                    .doFinally(ignored -> polling.set(false))
                    .then();
        });
    }

    @Scheduled(
            fixedDelayString = "${app.pushquality.export-worker.expiry-delay:PT15M}",
            initialDelayString = "${app.pushquality.export-worker.expiry-initial-delay:PT1M}"
    )
    Mono<Void> expire() {
        return processor.expireDue(100)
                .onErrorResume(ignored -> Mono.empty())
                .then();
    }

    Mono<Boolean> processNext() {
        Instant now = clock.instant();
        return observeQueue().then(repository.claimNext(
                        leaseOwner,
                        now,
                        properties.leaseDuration()
                ))
                .flatMap(claimed -> telemetry.observe(
                                Operation.EXPORT,
                                DiagnosticContext.run(
                                        claimed.leaseToken(),
                                        claimed.job().runId(),
                                        claimed.job().projectId(),
                                        0,
                                        Stage.EXPORT
                                ),
                                processWithHeartbeat(claimed)
                        )
                        .onErrorResume(error -> handleFailure(
                                claimed,
                                error
                        )))
                .defaultIfEmpty(false)
                .flatMap(processed -> observeQueue()
                        .thenReturn(processed));
    }

    private Mono<Boolean> processWithHeartbeat(ClaimedExport claimed) {
        return leaseRunner.run(
                        WorkerKind.EXPORT,
                        properties.leaseDuration(),
                        () -> repository.renewLease(
                                claimed,
                                clock.instant(),
                                properties.leaseDuration()
                        ),
                        () -> processor.process(claimed)
                )
                .flatMap(outcome -> complete(outcome));
    }

    private Mono<Boolean> complete(FenceOutcome<Boolean> outcome) {
        if (outcome.status() == FenceStatus.LEASE_LOST) {
            return Mono.just(false);
        }
        if (outcome.status() == FenceStatus.FAILED) {
            return Mono.error(outcome.failure());
        }
        if (outcome.status() == FenceStatus.EMPTY) {
            return Mono.empty();
        }
        return Mono.just(outcome.value());
    }

    private Mono<Void> observeQueue() {
        return leaseRunner.observeQueue(
                WorkerKind.EXPORT,
                repository::queueSnapshot
        );
    }

    private Mono<Boolean> handleFailure(
            ClaimedExport claimed,
            Throwable error
    ) {
        Instant occurredAt = clock.instant();
        String code = "EXPORT_GENERATION_FAILED";
        boolean retryable = true;
        if (error instanceof PushExportFailure failure) {
            code = failure.failureCode();
            retryable = failure.retryable();
        }
        if (!retryable
                || claimed.job().attemptCount() >= properties.maxAttempts()) {
            return repository.fail(claimed, code, occurredAt);
        }
        return repository.retry(
                claimed,
                code,
                occurredAt.plus(retryDelay(
                        claimed.job().attemptCount()
                )),
                occurredAt
        );
    }

    private Duration retryDelay(int attemptCount) {
        long multiplier = 1L << Math.min(
                20,
                Math.max(0, attemptCount - 1)
        );
        Duration delay;
        try {
            delay = properties.retryBaseDelay().multipliedBy(multiplier);
        } catch (ArithmeticException ignored) {
            delay = properties.retryMaxDelay();
        }
        return delay.compareTo(properties.retryMaxDelay()) > 0
                ? properties.retryMaxDelay()
                : delay;
    }
}
