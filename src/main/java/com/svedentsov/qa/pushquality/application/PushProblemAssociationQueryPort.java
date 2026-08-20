package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.AggregateFacts;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.OccurrenceFacts;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.RunCandidate;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Project-partitioned persistence boundary for problem association snapshots.
 */
public interface PushProblemAssociationQueryPort {

    Mono<List<RunCandidate>> findCandidateRuns(
        UUID projectId,
        Instant from,
        Instant to
    );

    Mono<AggregateFacts> aggregate(
        UUID projectId,
        List<UUID> runIds,
        UUID catalogRunId,
        Set<String> rowVerdicts,
        BigDecimal problemThreshold
    );

    Mono<OccurrenceFacts> findOccurrences(
        UUID projectId,
        List<UUID> runIds,
        String leftEvaluatorCode,
        String rightEvaluatorCode,
        Set<String> rowVerdicts,
        BigDecimal problemThreshold,
        int page,
        int size
    );
}
