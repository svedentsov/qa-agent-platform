package com.svedentsov.qa.agentops.domain.metrics.repository;

import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsDashboardSnapshot;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public interface AgentOpsDashboardSnapshotRepository extends ReactiveCrudRepository<AgentOpsDashboardSnapshot, UUID> {

    @Query("""
            INSERT INTO agentops_dashboard_snapshots 
                (id, dashboard_type, period_start, period_end, project_id, granularity, payload_json, generated_at, expires_at)
            VALUES (cast(:id as uuid), :dashboardType, :periodStart, :periodEnd, cast(:projectId as uuid), :granularity, cast(:payloadJson as jsonb), :generatedAt, :expiresAt)
            """)
    Mono<Void> insertSnapshot(
            UUID id,
            String dashboardType,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            UUID projectId,
            String granularity,
            String payloadJson,
            OffsetDateTime generatedAt,
            OffsetDateTime expiresAt
    );

    @Query("""
            SELECT *
            FROM agentops_dashboard_snapshots s
            WHERE s.dashboard_type = :dashboardType
              AND s.period_start = :periodStart
              AND s.period_end = :periodEnd
              AND s.granularity = :granularity
              AND ((:projectId IS NULL AND s.project_id IS NULL) OR s.project_id = :projectId)
              AND (s.expires_at IS NULL OR s.expires_at > NOW())
            ORDER BY s.generated_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsDashboardSnapshot> findActualSnapshot(
            String dashboardType,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            String granularity,
            UUID projectId
    );

    @Modifying
    @Query("""
            DELETE FROM agentops_dashboard_snapshots
            WHERE expires_at IS NOT NULL AND expires_at < :now
            """)
    Mono<Integer> deleteExpired(OffsetDateTime now);
}
