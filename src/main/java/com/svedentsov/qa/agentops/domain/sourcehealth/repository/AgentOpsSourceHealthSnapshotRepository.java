package com.svedentsov.qa.agentops.domain.sourcehealth.repository;

import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSourceHealthSnapshot;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface AgentOpsSourceHealthSnapshotRepository extends ReactiveCrudRepository<AgentOpsSourceHealthSnapshot, UUID> {

    @Query("""
            SELECT DISTINCT ON (source_id) *
            FROM agentops_source_health_snapshots
            WHERE source_id = ANY(:sourceIds)
            ORDER BY source_id, period_end DESC, calculated_at DESC
            """)
    Flux<AgentOpsSourceHealthSnapshot> findLatestForSources(UUID[] sourceIds);

    @Query("""
            SELECT DISTINCT ON (source_id) *
            FROM agentops_source_health_snapshots
            WHERE source_id = ANY(:sourceIds)
              AND (:periodStart IS NULL OR period_end >= :periodStart)
              AND (:periodEnd IS NULL OR period_start <= :periodEnd)
              AND (:environment IS NULL OR :environment = 'all' OR environment = :environment)
            ORDER BY source_id, period_end DESC, calculated_at DESC
            """)
    Flux<AgentOpsSourceHealthSnapshot> findLatestForSources(
            UUID[] sourceIds,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            String environment
    );

    @Query("""
            SELECT DISTINCT ON (source_id) *
            FROM agentops_source_health_snapshots
            WHERE source_id = ANY(:sourceIds)
              AND (:beforeTime IS NULL OR period_end < :beforeTime)
              AND (:environment IS NULL OR :environment = 'all' OR environment = :environment)
            ORDER BY source_id, period_end DESC, calculated_at DESC
            """)
    Flux<AgentOpsSourceHealthSnapshot> findPreviousForSources(
            UUID[] sourceIds,
            OffsetDateTime beforeTime,
            String environment
    );

    @Query("""
            SELECT *
            FROM agentops_source_health_snapshots
            WHERE source_id = ANY(:sourceIds)
              AND (:periodStart IS NULL OR period_end >= :periodStart)
              AND (:periodEnd IS NULL OR period_start <= :periodEnd)
              AND (:environment IS NULL OR :environment = 'all' OR environment = :environment)
            ORDER BY period_end DESC, calculated_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsSourceHealthSnapshot> findHistoryForSources(
            UUID[] sourceIds,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            String environment,
            int limit
    );
}
