package com.svedentsov.qa.agentops.domain.scenariolibrary.repository;

import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageApprovalEvent;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsScenarioPackageApprovalEventRepository extends ReactiveCrudRepository<AgentOpsScenarioPackageApprovalEvent, UUID> {

    Flux<AgentOpsScenarioPackageApprovalEvent> findByPackageIdOrderByCreatedAtDesc(UUID packageId);
}
