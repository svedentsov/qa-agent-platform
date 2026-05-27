package com.svedentsov.qa.agentops.domain.scenariolibrary.repository;

import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioPackageReviewer;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsScenarioPackageReviewerRepository extends ReactiveCrudRepository<AgentOpsScenarioPackageReviewer, UUID> {

    Flux<AgentOpsScenarioPackageReviewer> findByPackageIdOrderByRequiredDescRoleCodeAsc(UUID packageId);

    Mono<AgentOpsScenarioPackageReviewer> findByPackageIdAndRoleCode(UUID packageId, String roleCode);
}
