package com.svedentsov.qa.agentops.domain.signalcontract.repository;

import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContractConsumer;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsSignalContractConsumerRepository extends ReactiveCrudRepository<AgentOpsSignalContractConsumer, UUID> {

    Flux<AgentOpsSignalContractConsumer> findByContractIdOrderByConsumerTypeAscConsumerCodeAsc(UUID contractId);

    Flux<AgentOpsSignalContractConsumer> findByVersionIdOrderByConsumerTypeAscConsumerCodeAsc(UUID versionId);

    @Query("""
            SELECT *
            FROM agentops_signal_contract_consumers
            WHERE contract_id = ANY(:contractIds)
            ORDER BY contract_id, consumer_type, consumer_code
            """)
    Flux<AgentOpsSignalContractConsumer> findByContractIds(UUID[] contractIds);

    @Modifying
    @Query("""
            DELETE FROM agentops_signal_contract_consumers
            WHERE version_id = :versionId
            """)
    Mono<Void> deleteByVersionId(UUID versionId);
}
