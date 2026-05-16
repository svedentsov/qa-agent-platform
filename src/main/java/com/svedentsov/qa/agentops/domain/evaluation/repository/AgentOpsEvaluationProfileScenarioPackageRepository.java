package com.svedentsov.qa.agentops.domain.evaluation.repository;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationProfileScenarioPackage;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsEvaluationProfileScenarioPackageRepository extends ReactiveCrudRepository<AgentOpsEvaluationProfileScenarioPackage, UUID> {

    Flux<AgentOpsEvaluationProfileScenarioPackage> findByModelVersionIdOrderBySortOrderAsc(UUID modelVersionId);

    Mono<Integer> deleteByModelVersionId(UUID modelVersionId);
}
