package com.svedentsov.qa.agentops.domain.sourcehealth.repository;

import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalQualityEvent;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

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
}
