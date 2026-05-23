package com.svedentsov.qa.agentops.domain.metricnote.repository;

import com.svedentsov.qa.agentops.domain.metricnote.entity.AgentOpsMetricNote;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsMetricNoteRepository extends ReactiveCrudRepository<AgentOpsMetricNote, UUID> {

    @Query("""
            SELECT *
            FROM agentops_metric_notes
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:metricCode IS NULL OR metric_code = :metricCode)
              AND (:runId IS NULL OR run_id = :runId)
              AND (:status IS NULL OR status = :status)
            ORDER BY updated_at DESC, created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsMetricNote> findNotes(UUID projectId, String metricCode, UUID runId, String status, int limit);
}
