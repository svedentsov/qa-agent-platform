package com.svedentsov.qa.agentops.domain.scenariolibrary.repository;

import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageVersion;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsScenarioPackageVersionRepository extends ReactiveCrudRepository<AgentOpsScenarioPackageVersion, UUID> {

    Flux<AgentOpsScenarioPackageVersion> findByPackageIdOrderByCreatedAtDesc(UUID packageId);
}
