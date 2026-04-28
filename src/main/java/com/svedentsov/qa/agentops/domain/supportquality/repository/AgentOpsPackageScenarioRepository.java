package com.svedentsov.qa.agentops.domain.supportquality.repository;

import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsPackageScenarioRepository extends ReactiveCrudRepository<AgentOpsPackageScenario, UUID> {

    Flux<AgentOpsPackageScenario> findByPackageIdAndActiveTrueOrderBySortOrderAsc(UUID packageId);

    Mono<AgentOpsPackageScenario> findFirstByPackageIdAndActiveTrueOrderBySortOrderAsc(UUID packageId);
}
