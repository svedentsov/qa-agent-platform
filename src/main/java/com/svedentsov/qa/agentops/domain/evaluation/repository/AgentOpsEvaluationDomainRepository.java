package com.svedentsov.qa.agentops.domain.evaluation.repository;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationDomain;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsEvaluationDomainRepository extends ReactiveCrudRepository<AgentOpsEvaluationDomain, UUID> {

    @Query("""
            SELECT *
            FROM agentops_evaluation_domains
            WHERE status = 'active'
            ORDER BY sort_order ASC, name ASC
            """)
    Flux<AgentOpsEvaluationDomain> findActive();

    @Query("""
            SELECT *
            FROM agentops_evaluation_domains
            ORDER BY sort_order ASC, name ASC
            """)
    Flux<AgentOpsEvaluationDomain> findAllOrdered();

    Mono<AgentOpsEvaluationDomain> findByCode(String code);
}
