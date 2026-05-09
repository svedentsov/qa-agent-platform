package com.svedentsov.qa.agentops.domain.signalusage.repository;

import com.svedentsov.qa.agentops.domain.signalusage.entity.AgentOpsSignalDomainUsageRule;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsSignalDomainUsageRuleRepository extends ReactiveCrudRepository<AgentOpsSignalDomainUsageRule, UUID> {

    Flux<AgentOpsSignalDomainUsageRule> findBySignalId(UUID signalId);

    @Query("""
            SELECT *
            FROM agentops_signal_domain_usage_rules
            WHERE signal_id = ANY(:signalIds)
            """)
    Flux<AgentOpsSignalDomainUsageRule> findBySignalIds(UUID[] signalIds);

    Mono<AgentOpsSignalDomainUsageRule> findBySignalIdAndDomainCode(UUID signalId, String domainCode);
}
