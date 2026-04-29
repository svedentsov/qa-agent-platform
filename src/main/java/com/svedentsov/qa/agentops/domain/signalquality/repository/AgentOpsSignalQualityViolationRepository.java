package com.svedentsov.qa.agentops.domain.signalquality.repository;

import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityViolation;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsSignalQualityViolationRepository extends ReactiveCrudRepository<AgentOpsSignalQualityViolation, UUID> {

    Flux<AgentOpsSignalQualityViolation> findByCheckIdOrderByCreatedAtAsc(UUID checkId);

    Mono<Void> deleteByCheckId(UUID checkId);
}
