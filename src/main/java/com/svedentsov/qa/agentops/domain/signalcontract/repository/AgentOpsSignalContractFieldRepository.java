package com.svedentsov.qa.agentops.domain.signalcontract.repository;

import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractField;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsSignalContractFieldRepository extends ReactiveCrudRepository<AgentOpsSignalContractField, UUID> {

    Flux<AgentOpsSignalContractField> findByVersionIdOrderBySortOrderAsc(UUID versionId);

    @Query("""
            SELECT *
            FROM agentops_signal_contract_fields
            WHERE version_id = ANY(:versionIds)
            ORDER BY version_id, sort_order ASC
            """)
    Flux<AgentOpsSignalContractField> findByVersionIds(UUID[] versionIds);

    @Modifying
    @Query("""
            DELETE FROM agentops_signal_contract_fields
            WHERE version_id = :versionId
            """)
    Mono<Void> deleteByVersionId(UUID versionId);
}
