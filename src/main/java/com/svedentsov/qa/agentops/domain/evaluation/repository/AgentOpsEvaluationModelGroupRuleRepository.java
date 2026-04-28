package com.svedentsov.qa.agentops.domain.evaluation.repository;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsEvaluationModelGroupRuleRepository extends ReactiveCrudRepository<AgentOpsEvaluationModelGroupRule, UUID> {

    Flux<AgentOpsEvaluationModelGroupRule> findByModelVersionIdAndIncludedTrueOrderBySortOrderAsc(UUID modelVersionId);

    Flux<AgentOpsEvaluationModelGroupRule> findByModelVersionIdOrderBySortOrderAsc(UUID modelVersionId);

    Mono<Integer> deleteByModelVersionId(UUID modelVersionId);
}
