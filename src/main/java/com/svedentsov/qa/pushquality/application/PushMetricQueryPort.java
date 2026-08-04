package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.AggregateFacts;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.PushEvaluationFilter;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotDraft;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotIdentity;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSource;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.StoredSnapshot;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotTokenRecord;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Project-partitioned indexed persistence boundary for product metrics.
 */
public interface PushMetricQueryPort {

    Mono<Instant> databaseTime();

    Mono<SnapshotSource> loadSource(UUID projectId, UUID runId);

    Mono<AggregateFacts> aggregate(
            SnapshotSource source,
            PushEvaluationFilter filter
    );

    Mono<StoredSnapshot> findByIdentity(SnapshotIdentity identity);

    Mono<SnapshotTokenRecord> findToken(String tokenHash);

    Mono<StoredSnapshot> createOrLoad(SnapshotDraft draft);

    Mono<RowsPage> findRows(
            SnapshotSelection selection,
            int page,
            int size
    );

    Mono<List<UUID>> findRowIds(
            SnapshotSelection selection,
            int afterRowNumber,
            int limit
    );

    Mono<List<SnapshotSource>> loadTrendSources(
            UUID projectId,
            String profileReference,
            Instant from,
            Instant to
    );

    default Mono<List<SnapshotSource>> loadTrendSources(
            UUID projectId,
            String profileReference,
            Instant from,
            Instant to,
            String auditApiVersion
    ) {
        return loadTrendSources(projectId, profileReference, from, to);
    }
}
