package com.svedentsov.qa.agentops.domain.scenariolibrary.repository;

import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageRollbackTest;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsScenarioPackageRollbackTestRepository extends ReactiveCrudRepository<AgentOpsScenarioPackageRollbackTest, UUID> {

    Flux<AgentOpsScenarioPackageRollbackTest> findByPackageIdOrderByCreatedAtDesc(UUID packageId);
}
