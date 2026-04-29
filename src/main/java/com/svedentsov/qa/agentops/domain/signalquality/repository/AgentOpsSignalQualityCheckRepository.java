package com.svedentsov.qa.agentops.domain.signalquality.repository;

import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityCheck;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsSignalQualityCheckRepository extends ReactiveCrudRepository<AgentOpsSignalQualityCheck, UUID> {

    @Query("""
            SELECT *
            FROM agentops_signal_quality_checks
            WHERE run_id = :runId
            ORDER BY completed_at DESC NULLS LAST, started_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsSignalQualityCheck> findLatestByRunId(UUID runId);

    @Query("""
            SELECT *
            FROM agentops_signal_quality_checks
            ORDER BY completed_at DESC NULLS LAST, started_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsSignalQualityCheck> findRecent(int limit);
}
