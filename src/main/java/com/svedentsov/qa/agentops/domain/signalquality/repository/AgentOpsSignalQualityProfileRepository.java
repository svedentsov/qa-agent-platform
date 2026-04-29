package com.svedentsov.qa.agentops.domain.signalquality.repository;

import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityProfile;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsSignalQualityProfileRepository extends ReactiveCrudRepository<AgentOpsSignalQualityProfile, UUID> {

    Flux<AgentOpsSignalQualityProfile> findAllByOrderByCodeAsc();

    Mono<AgentOpsSignalQualityProfile> findByCode(String code);
}
