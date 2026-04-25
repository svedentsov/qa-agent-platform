package com.svedentsov.qa.agentops.domain.sourcehealth.repository;

import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSourceHealthSnapshot;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsSourceHealthSnapshotRepository extends ReactiveCrudRepository<AgentOpsSourceHealthSnapshot, UUID> {

    @Query("""
            SELECT DISTINCT ON (source_id) *
            FROM agentops_source_health_snapshots
            WHERE source_id = ANY(:sourceIds)
            ORDER BY source_id, period_end DESC, calculated_at DESC
            """)
    Flux<AgentOpsSourceHealthSnapshot> findLatestForSources(UUID[] sourceIds);
}
