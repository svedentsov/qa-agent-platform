package com.svedentsov.qa.agentops.infrastructure.scheduler;

import com.svedentsov.qa.agentops.application.service.ScenarioLibrarySnapshotService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Slf4j
@Component
@RequiredArgsConstructor
public class ScenarioLibrarySnapshotScheduler {

    private final ScenarioLibrarySnapshotService snapshotService;

    @Scheduled(cron = "${agentops.scenario-library.snapshots.cron:0 15 2 * * *}")
    public Mono<Void> refreshDailySnapshots() {
        return snapshotService.refreshDailySnapshots()
                .doOnNext(count -> log.debug("Refreshed {} Scenario Library daily snapshots", count))
                .doOnError(error -> log.warn("Scenario Library daily snapshot refresh failed: {}", error.getMessage()))
                .then();
    }
}
