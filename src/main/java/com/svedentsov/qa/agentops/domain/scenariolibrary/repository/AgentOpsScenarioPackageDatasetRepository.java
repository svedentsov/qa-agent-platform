package com.svedentsov.qa.agentops.domain.scenariolibrary.repository;

import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageDataset;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsScenarioPackageDatasetRepository extends ReactiveCrudRepository<AgentOpsScenarioPackageDataset, UUID> {

    Flux<AgentOpsScenarioPackageDataset> findByPackageIdOrderByRoleAscCodeAsc(UUID packageId);
}
