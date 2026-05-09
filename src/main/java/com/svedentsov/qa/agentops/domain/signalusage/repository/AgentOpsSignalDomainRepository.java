package com.svedentsov.qa.agentops.domain.signalusage.repository;

import com.svedentsov.qa.agentops.domain.signalusage.entity.AgentOpsSignalDomain;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsSignalDomainRepository extends ReactiveCrudRepository<AgentOpsSignalDomain, UUID> {

    Flux<AgentOpsSignalDomain> findByActiveTrueOrderBySortOrderAscCodeAsc();

    Mono<AgentOpsSignalDomain> findByCode(String code);
}
