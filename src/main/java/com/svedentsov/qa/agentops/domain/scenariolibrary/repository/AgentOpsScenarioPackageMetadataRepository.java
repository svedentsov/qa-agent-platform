package com.svedentsov.qa.agentops.domain.scenariolibrary.repository;

import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageMetadata;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsScenarioPackageMetadataRepository extends ReactiveCrudRepository<AgentOpsScenarioPackageMetadata, UUID> {

    Mono<AgentOpsScenarioPackageMetadata> findByPackageId(UUID packageId);
}
