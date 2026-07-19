package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillQueueStats;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

@Repository
@RequiredArgsConstructor
public class LegacySourceBackfillDiagnosticsRepository {

    private final DatabaseClient databaseClient;

    public Mono<LegacySourceBackfillQueueStats> queueStats() {
        return databaseClient.sql("""
                        SELECT
                            count(*) FILTER (
                                WHERE stage = 'EXTRACTION' AND status IN ('PENDING', 'RETRY_WAIT')
                            ) AS extraction_pending,
                            count(*) FILTER (
                                WHERE stage = 'EXTRACTION' AND status = 'CLAIMED'
                            ) AS extraction_claimed,
                            count(*) FILTER (
                                WHERE stage = 'INDEXING' AND status IN ('PENDING', 'RETRY_WAIT')
                            ) AS indexing_pending,
                            count(*) FILTER (
                                WHERE stage = 'INDEXING' AND status = 'CLAIMED'
                            ) AS indexing_claimed,
                            count(*) FILTER (WHERE status = 'RETRY_WAIT') AS retry_waiting,
                            count(*) FILTER (WHERE status = 'DEAD_LETTER') AS dead_lettered
                        FROM agent_source_ingestion_outbox
                        """)
                .map((row, metadata) -> new LegacySourceBackfillQueueStats(
                        value(row.get("extraction_pending", Long.class)),
                        value(row.get("extraction_claimed", Long.class)),
                        value(row.get("indexing_pending", Long.class)),
                        value(row.get("indexing_claimed", Long.class)),
                        value(row.get("retry_waiting", Long.class)),
                        value(row.get("dead_lettered", Long.class))
                ))
                .one();
    }

    private static long value(Long value) {
        return value == null ? 0L : value;
    }
}
