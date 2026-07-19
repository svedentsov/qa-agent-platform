package com.svedentsov.qa.orchestration.journal;

import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;

/** Explicit eligible-retention boundary; projection completion is reconciled by the V346 inbox gate. */
@Service
public class TurnJournalMaintenanceService {

    private final TurnJournalRepository repository;

    public TurnJournalMaintenanceService(TurnJournalRepository repository) {
        this.repository = repository;
    }

    public Mono<Long> retainResolvedProjectedBefore(Instant cutoff, int limit) {
        return repository.deleteResolvedProjectedBefore(cutoff, limit);
    }
}
