package com.svedentsov.qa.agentops.domain.alerting.repository;

import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsEscalationStep;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsEscalationStepRepository extends ReactiveCrudRepository<AgentOpsEscalationStep, UUID> {

    Flux<AgentOpsEscalationStep> findByChainIdOrderBySortOrderAscStepNumberAsc(UUID chainId);

    @Query("""
            SELECT *
            FROM agentops_escalation_steps
            WHERE chain_id = ANY(:chainIds)
            ORDER BY sort_order ASC, step_number ASC
            """)
    Flux<AgentOpsEscalationStep> findByChainIds(UUID[] chainIds);
}
