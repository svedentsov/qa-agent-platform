package com.svedentsov.qa.orchestration.stream;

import com.svedentsov.qa.orchestration.config.AssistantEventStreamProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.journal.TurnJournalMaintenanceService;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;

/** Bounded two-stage retention for the canonical turn journal and its V343 SSE projection. */
@Component
class AssistantEventStreamRetentionJob {

    private final TurnJournalMaintenanceService journalMaintenance;
    private final AssistantEventJournalRepository streamRepository;
    private final AssistantEventStreamProperties properties;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationBackgroundProcessSupervisor supervisor;

    AssistantEventStreamRetentionJob(
            TurnJournalMaintenanceService journalMaintenance,
            AssistantEventJournalRepository streamRepository,
            AssistantEventStreamProperties properties,
            OrchestrationTimeSource timeSource,
            OrchestrationBackgroundProcessSupervisor supervisor
    ) {
        this.journalMaintenance = journalMaintenance;
        this.streamRepository = streamRepository;
        this.properties = properties;
        this.timeSource = timeSource;
        this.supervisor = supervisor;
    }

    @Scheduled(cron = "${app.assistant-event-stream.retention-cron:0 41 4 * * *}")
    void scheduledRetention() {
        supervisor.launch("assistant-event-stream-retention", retainOnce().then());
    }

    /** Exposed as a composed operation for deterministic operations tests and manual runbooks. */
    Mono<RetentionResult> retainOnce() {
        return Mono.defer(() -> {
            Instant cutoff = timeSource.now().minus(Duration.ofDays(properties.retentionDays()));
            int limit = properties.retentionBatchSize();
            return journalMaintenance.retainResolvedProjectedBefore(cutoff, limit)
                    .flatMap(canonical -> streamRepository
                            .deleteCanonicallyRetainedBefore(cutoff, limit)
                            .map(projected -> new RetentionResult(canonical, projected, cutoff)));
        });
    }

    record RetentionResult(long canonicalJournals, long streamProjections, Instant cutoff) {
    }
}
