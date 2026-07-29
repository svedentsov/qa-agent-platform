package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application
        .PushProjectOperationalObservationPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Bounded retention cleanup for privacy-safe project operational rollups.
 */
@Component
@ConditionalOnProperty(
        prefix = "app.pushquality.operational-observations",
        name = "cleanup-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public final class PushProjectOperationalObservationCleanupWorker {

    private static final int CLEANUP_BATCH = 1_000;

    private final PushProjectOperationalObservationPort observations;

    public PushProjectOperationalObservationCleanupWorker(
            PushProjectOperationalObservationPort observations
    ) {
        this.observations = observations;
    }

    @Scheduled(
            fixedDelayString =
                    "${app.pushquality.operational-observations.cleanup-delay:PT1H}",
            initialDelayString =
                    "${app.pushquality.operational-observations.cleanup-initial-delay:PT5M}"
    )
    Mono<Void> cleanup() {
        return observations.purgeExpired(CLEANUP_BATCH)
                .onErrorResume(ignored -> Mono.empty())
                .then();
    }
}
