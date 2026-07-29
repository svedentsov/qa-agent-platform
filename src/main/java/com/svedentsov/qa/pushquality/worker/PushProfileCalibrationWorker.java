package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.FencedLeaseRunner;
import com.svedentsov.qa.pushquality.application.PushProfileCalibrationExecutor;
import com.svedentsov.qa.pushquality.application.PushProfileCalibrationPort;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .WorkerKind;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** Polls and executes one long-running, lease-fenced calibration job. */
@Component
@ConditionalOnProperty(
        prefix = "app.pushquality.profile-calibration-worker",
        name = "enabled",
        havingValue = "true"
)
@EnableConfigurationProperties(PushProfileCalibrationWorkerProperties.class)
public final class PushProfileCalibrationWorker {

    private final PushProfileCalibrationPort jobs;
    private final PushProfileCalibrationExecutor executor;
    private final PushProfileCalibrationWorkerProperties properties;
    private final Clock clock;
    private final String leaseOwner;
    private final FencedLeaseRunner leaseRunner;
    private final AtomicBoolean polling = new AtomicBoolean();

    public PushProfileCalibrationWorker(
            PushProfileCalibrationPort jobs,
            PushProfileCalibrationExecutor executor,
            PushProfileCalibrationWorkerProperties properties,
            PushWorkerLeaseMetricsPort metrics
    ) {
        this.jobs = Objects.requireNonNull(jobs, "jobs");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.properties = Objects.requireNonNull(
                properties,
                "properties"
        );
        this.clock = Clock.systemUTC();
        this.leaseOwner = "push-profile-calibration-" + UUID.randomUUID();
        this.leaseRunner = new FencedLeaseRunner(
                Objects.requireNonNull(metrics, "metrics")
        );
    }

    @Scheduled(
            fixedDelayString = "${app.pushquality."
                    + "profile-calibration-worker.poll-delay:PT1S}",
            initialDelayString = "${app.pushquality."
                    + "profile-calibration-worker.initial-delay:PT5S}"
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

    Mono<Boolean> processNext() {
        return observeQueue()
                .then(jobs.claim(
                        leaseOwner,
                        properties.leaseDuration()
                ))
                .flatMap(claimed -> leaseRunner.run(
                                WorkerKind.PROFILE_CALIBRATION,
                                properties.leaseDuration(),
                                () -> jobs.renew(
                                        claimed,
                                        properties.leaseDuration()
                                ),
                                () -> executor.execute(claimed)
                        )
                        .map(outcome -> outcome.status()
                                == FencedLeaseRunner.FenceStatus.COMPLETED))
                .defaultIfEmpty(false)
                .flatMap(processed -> observeQueue().thenReturn(processed));
    }

    private Mono<Void> observeQueue() {
        return leaseRunner.observeQueue(
                WorkerKind.PROFILE_CALIBRATION,
                () -> jobs.queueSnapshot(clock.instant())
        );
    }
}
