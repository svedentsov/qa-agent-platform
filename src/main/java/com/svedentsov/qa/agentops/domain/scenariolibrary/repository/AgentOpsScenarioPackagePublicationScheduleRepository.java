package com.svedentsov.qa.agentops.domain.scenariolibrary.repository;

import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackagePublicationSchedule;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsScenarioPackagePublicationScheduleRepository extends ReactiveCrudRepository<AgentOpsScenarioPackagePublicationSchedule, UUID> {

    Flux<AgentOpsScenarioPackagePublicationSchedule> findByPackageIdOrderByCreatedAtDesc(UUID packageId);

    Mono<AgentOpsScenarioPackagePublicationSchedule> findByPackageIdAndIdempotencyKey(UUID packageId, String idempotencyKey);
}
