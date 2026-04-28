package com.svedentsov.qa.agentops.domain.supportquality.repository;

import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsScenarioPackageRepository extends ReactiveCrudRepository<AgentOpsScenarioPackage, UUID> {

    Flux<AgentOpsScenarioPackage> findByActiveTrueOrderBySortOrderAsc();

    Mono<AgentOpsScenarioPackage> findByCode(String code);
}
