package com.svedentsov.qa.agentops.domain.signalcontract.repository;

import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractVersion;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsSignalContractVersionRepository extends ReactiveCrudRepository<AgentOpsSignalContractVersion, UUID> {

    Flux<AgentOpsSignalContractVersion> findByContractIdOrderByVersionOrderAsc(UUID contractId);

    Flux<AgentOpsSignalContractVersion> findByContractIdOrderByVersionOrderDesc(UUID contractId);

    Mono<AgentOpsSignalContractVersion> findByContractIdAndVersion(UUID contractId, String version);

    @Query("""
            SELECT *
            FROM agentops_signal_contract_versions
            WHERE contract_id = :contractId
              AND lifecycle_status = 'current'
            ORDER BY version_order DESC, updated_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsSignalContractVersion> findCurrentByContractId(UUID contractId);

    @Query("""
            SELECT *
            FROM agentops_signal_contract_versions
            WHERE id = ANY(:versionIds)
            """)
    Flux<AgentOpsSignalContractVersion> findByIds(UUID[] versionIds);
}
