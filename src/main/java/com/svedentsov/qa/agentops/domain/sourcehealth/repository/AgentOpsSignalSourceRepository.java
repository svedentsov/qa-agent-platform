package com.svedentsov.qa.agentops.domain.sourcehealth.repository;

import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalSource;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsSignalSourceRepository extends ReactiveCrudRepository<AgentOpsSignalSource, UUID> {

    Flux<AgentOpsSignalSource> findByActiveTrueOrderByCodeAsc();
}
