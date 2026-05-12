package com.svedentsov.qa.agentops.domain.evaluation.repository;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationRuleEnvironmentOverride;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsEvaluationRuleEnvironmentOverrideRepository extends ReactiveCrudRepository<AgentOpsEvaluationRuleEnvironmentOverride, UUID> {

    Flux<AgentOpsEvaluationRuleEnvironmentOverride> findByModelVersionIdOrderByEnvironmentAscRuleKindAsc(UUID modelVersionId);

    @Query("""
            SELECT DISTINCT environment
            FROM agentops_evaluation_rule_environment_overrides
            WHERE environment IS NOT NULL
              AND TRIM(environment) <> ''
            ORDER BY environment ASC
            """)
    Flux<String> findDistinctEnvironments();

    @Query("""
            SELECT *
            FROM agentops_evaluation_rule_environment_overrides
            WHERE model_version_id = :modelVersionId
              AND LOWER(environment) = LOWER(:environment)
            ORDER BY rule_kind ASC
            """)
    Flux<AgentOpsEvaluationRuleEnvironmentOverride> findByModelVersionIdAndEnvironment(UUID modelVersionId, String environment);

    @Query("""
            SELECT *
            FROM agentops_evaluation_rule_environment_overrides
            WHERE rule_id = :ruleId
              AND LOWER(rule_kind) = LOWER(:ruleKind)
              AND LOWER(environment) = LOWER(:environment)
            LIMIT 1
            """)
    Mono<AgentOpsEvaluationRuleEnvironmentOverride> findByRuleAndEnvironment(UUID ruleId, String ruleKind, String environment);
}
