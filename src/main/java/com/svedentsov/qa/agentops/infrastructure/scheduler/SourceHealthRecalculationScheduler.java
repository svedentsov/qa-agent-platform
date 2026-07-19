package com.svedentsov.qa.agentops.infrastructure.scheduler;

import com.svedentsov.qa.agentops.application.service.SourceDataCollectionService;
import com.svedentsov.qa.agentops.application.service.SourceHealthService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Slf4j
@Component
@RequiredArgsConstructor
public class SourceHealthRecalculationScheduler {

    private final SourceHealthService sourceHealthService;
    private final SourceDataCollectionService sourceDataCollectionService;

    @Scheduled(fixedDelayString = "${agentops.source-health.recalculate-delay-ms:900000}")
    public Mono<Void> recalculate() {
        return sourceDataCollectionService.refreshFromRunReadModel()
                .doOnNext(count -> log.debug("Refreshed AgentOps raw signals from run read model: {}", count))
                .then(sourceHealthService.recalculateSnapshots())
                .doOnNext(count -> log.debug("Recalculated AgentOps source health snapshots: {}", count))
                .doOnError(error -> log.warn("Failed to recalculate AgentOps source health snapshots: {}", error.getMessage()))
                .then();
    }
}
