package com.svedentsov.qa.agentops.infrastructure.scheduler;

import com.svedentsov.qa.agentops.application.service.SourceHealthService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class SourceHealthRecalculationScheduler {

    private final SourceHealthService sourceHealthService;

    @Scheduled(fixedDelayString = "${agentops.source-health.recalculate-delay-ms:900000}")
    public void recalculate() {
        sourceHealthService.recalculateSnapshots()
                .doOnNext(count -> log.debug("Recalculated AgentOps source health snapshots: {}", count))
                .doOnError(error -> log.warn("Failed to recalculate AgentOps source health snapshots: {}", error.getMessage()))
                .onErrorComplete()
                .subscribe();
    }
}
