package com.svedentsov.qa.agentops.domain.sourcehealth.repository;

import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalQualityEvent;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface AgentOpsSignalQualityEventRepository extends ReactiveCrudRepository<AgentOpsSignalQualityEvent, UUID> {

    @Query("""
            SELECT *
            FROM agentops_signal_quality_events
            WHERE (:sourceId IS NULL OR source_id = :sourceId)
              AND (:openOnly = FALSE OR resolved_at IS NULL)
            ORDER BY detected_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsSignalQualityEvent> findEvents(UUID sourceId, boolean openOnly, int limit);

    @Query("""
            SELECT *
            FROM agentops_signal_quality_events
            WHERE (:sourceId IS NULL OR source_id = :sourceId)
              AND (:openOnly = FALSE OR resolved_at IS NULL)
              AND (:periodStart IS NULL OR detected_at >= :periodStart OR resolved_at >= :periodStart)
              AND (:periodEnd IS NULL OR detected_at <= :periodEnd)
              AND (:environment IS NULL OR :environment = 'all' OR environment = :environment)
            ORDER BY detected_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsSignalQualityEvent> findEvents(
            UUID sourceId,
            boolean openOnly,
            int limit,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            String environment
    );
}
