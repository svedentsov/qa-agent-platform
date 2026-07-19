package com.svedentsov.qa.agentops.infrastructure.scheduler;

import com.svedentsov.qa.agentops.application.service.ObservabilitySnapshotService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Slf4j
@Component
@RequiredArgsConstructor
public class SnapshotCleanupScheduler {

    private final ObservabilitySnapshotService snapshotService;

    @Scheduled(fixedRate = 300000)
    public Mono<Void> cleanupExpiredSnapshots() {
        return snapshotService.cleanupExpired()
                .doOnNext(deleted -> {
                    if (deleted != null && deleted > 0) {
                        log.debug("AgentOps snapshot cleanup removed {} expired rows", deleted);
                    }
                })
                .then();
    }
}
