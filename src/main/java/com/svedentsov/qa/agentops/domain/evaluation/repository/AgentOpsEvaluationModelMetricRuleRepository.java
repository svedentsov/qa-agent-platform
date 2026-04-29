package com.svedentsov.qa.agentops.domain.evaluation.repository;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsEvaluationModelMetricRuleRepository extends ReactiveCrudRepository<AgentOpsEvaluationModelMetricRule, UUID> {

    Flux<AgentOpsEvaluationModelMetricRule> findByModelVersionIdAndIncludedTrueOrderBySortOrderAsc(UUID modelVersionId);

    Flux<AgentOpsEvaluationModelMetricRule> findByModelVersionIdOrderBySortOrderAsc(UUID modelVersionId);

    Flux<AgentOpsEvaluationModelMetricRule> findByMetricId(UUID metricId);

    Mono<Integer> deleteByModelVersionId(UUID modelVersionId);
}
