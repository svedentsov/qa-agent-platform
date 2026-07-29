package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application
        .PushAgentOpsPublicationProcessor;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceOutcome;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceStatus;
import com.svedentsov.qa.pushquality.application.PushAgentOpsPublicationPort
        .ClaimedPublication;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .WorkerKind;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition
        .ConditionalOnProperty;
import org.springframework.boot.context.properties
        .EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(
        prefix = "app.pushquality.agentops-publication-worker",
        name = "enabled",
        havingValue = "true"
)
@EnableConfigurationProperties(
        PushAgentOpsPublicationWorkerProperties.class
)
public final class PushAgentOpsPublicationWorker {

    private final PushAgentOpsPublicationProcessor processor;
    private final PushAgentOpsPublicationWorkerProperties properties;
    private final String leaseOwner;
    private final FencedLeaseRunner leaseRunner;
    private final AtomicBoolean polling = new AtomicBoolean();

    @Autowired
    public PushAgentOpsPublicationWorker(
            PushAgentOpsPublicationProcessor processor,
            PushAgentOpsPublicationWorkerProperties properties,
            PushWorkerLeaseMetricsPort leaseMetrics
    ) {
        this(
                processor,
                properties,
                "push-agentops-publication-" + UUID.randomUUID(),
                leaseMetrics
        );
    }

    PushAgentOpsPublicationWorker(
            PushAgentOpsPublicationProcessor processor,
            PushAgentOpsPublicationWorkerProperties properties,
            String leaseOwner
    ) {
        this(
                processor,
                properties,
                leaseOwner,
                PushWorkerLeaseMetricsPort.noop()
        );
    }

    PushAgentOpsPublicationWorker(
            PushAgentOpsPublicationProcessor processor,
            PushAgentOpsPublicationWorkerProperties properties,
            String leaseOwner,
            PushWorkerLeaseMetricsPort leaseMetrics
    ) {
        this.processor = Objects.requireNonNull(processor, "processor");
        this.properties = Objects.requireNonNull(
                properties,
                "properties"
        );
        this.leaseOwner = Objects.requireNonNull(
                leaseOwner,
                "leaseOwner"
        );
        this.leaseRunner = new FencedLeaseRunner(
                Objects.requireNonNull(leaseMetrics, "leaseMetrics")
        );
    }

    @Scheduled(
            fixedDelayString = "${app.pushquality."
                    + "agentops-publication-worker.poll-delay:PT1S}",
            initialDelayString = "${app.pushquality."
                    + "agentops-publication-worker.initial-delay:PT5S}"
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
        return observeQueue().then(processor.claimNext(
                        leaseOwner,
                        properties.leaseDuration()
                ))
                .flatMap(claim -> leaseRunner.run(
                                WorkerKind.PUBLICATION,
                                properties.leaseDuration(),
                                () -> processor.renewLease(
                                        claim,
                                        properties.leaseDuration()
                                ),
                                () -> processor.publish(claim)
                        )
                        .flatMap(outcome -> complete(claim, outcome)))
                .defaultIfEmpty(false)
                .flatMap(processed -> observeQueue()
                        .thenReturn(processed));
    }

    private Mono<Boolean> complete(
            ClaimedPublication claim,
            FenceOutcome<Boolean> outcome
    ) {
        if (outcome.status() == FenceStatus.LEASE_LOST) {
            return Mono.just(false);
        }
        if (outcome.status() == FenceStatus.FAILED) {
            return processor.retryOrFail(
                            claim,
                            properties.retryDelay(),
                            properties.maxAttempts()
                    )
                    .thenReturn(false);
        }
        if (outcome.status() == FenceStatus.EMPTY) {
            return Mono.just(false);
        }
        return Mono.just(outcome.value());
    }

    private Mono<Void> observeQueue() {
        return leaseRunner.observeQueue(
                WorkerKind.PUBLICATION,
                processor::queueSnapshot
        );
    }
}
