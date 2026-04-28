package com.svedentsov.qa.agentops.domain.rawsignal.repository;

import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsRawSignalRepository extends ReactiveCrudRepository<AgentOpsRawSignal, UUID> {

    Flux<AgentOpsRawSignal> findAllByOrderByCodeAsc();

    Mono<AgentOpsRawSignal> findByCode(String code);
}
