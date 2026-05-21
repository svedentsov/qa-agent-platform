package com.svedentsov.qa.agentops.domain.signalcontract.repository;

import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractValidationRun;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsSignalContractValidationRunRepository extends ReactiveCrudRepository<AgentOpsSignalContractValidationRun, UUID> {

    @Query("""
            SELECT *
            FROM agentops_signal_contract_validation_runs
            WHERE version_id = :versionId
            ORDER BY completed_at DESC NULLS LAST, started_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsSignalContractValidationRun> findLatestByVersionId(UUID versionId);

    Flux<AgentOpsSignalContractValidationRun> findByVersionIdOrderByCompletedAtDesc(UUID versionId);
}
