package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushAgentOpsPublicationPort.ClaimedPublication;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .QueueSnapshot;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Objects;

@Service
public final class PushAgentOpsPublicationProcessor {

    public static final String PUBLICATION_FAILED =
            "AGENTOPS_PUBLICATION_FAILED";

    private final PushAgentOpsPublicationPort publications;
    private final PushAgentOpsScorecardAdapter adapter;

    public PushAgentOpsPublicationProcessor(
            PushAgentOpsPublicationPort publications,
            PushAgentOpsScorecardAdapter adapter
    ) {
        this.publications = Objects.requireNonNull(
                publications,
                "publications"
        );
        this.adapter = Objects.requireNonNull(adapter, "adapter");
    }

    public Mono<Boolean> processNext(
            String leaseOwner,
            Duration leaseDuration,
            Duration retryDelay,
            int maxAttempts
    ) {
        return claimNext(leaseOwner, leaseDuration)
                .flatMap(claim -> publish(claim)
                        .onErrorResume(ignored ->
                                retryOrFail(
                                        claim,
                                        retryDelay,
                                        maxAttempts
                                ).thenReturn(false)))
                .defaultIfEmpty(false);
    }

    public Mono<ClaimedPublication> claimNext(
            String leaseOwner,
            Duration leaseDuration
    ) {
        return publications.claimNext(leaseOwner, leaseDuration);
    }

    public Mono<Boolean> renewLease(
            ClaimedPublication claim,
            Duration leaseDuration
    ) {
        return publications.renewLease(claim, leaseDuration);
    }

    public Mono<QueueSnapshot> queueSnapshot() {
        return publications.queueSnapshot();
    }

    public Mono<Boolean> publish(ClaimedPublication claim) {
        return publications.publish(
                claim,
                adapter.adapt(claim.decision())
        );
    }

    public Mono<Boolean> retryOrFail(
            ClaimedPublication claim,
            Duration retryDelay,
            int maxAttempts
    ) {
        return publications.retryOrFail(
                claim,
                PUBLICATION_FAILED,
                retryDelay,
                maxAttempts
        );
    }
}
