package com.svedentsov.qa.agentops.domain.signalcontract.repository;

import com.svedentsov.qa.agentops.domain.signalcontract.entity.AgentOpsSignalContract;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsSignalContractRepository extends ReactiveCrudRepository<AgentOpsSignalContract, UUID> {

    Flux<AgentOpsSignalContract> findAllByOrderByCodeAsc();

    Mono<AgentOpsSignalContract> findByCode(String code);
}
