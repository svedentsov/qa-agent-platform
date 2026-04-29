package com.svedentsov.qa.agentops.domain.signalquality.repository;

import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRule;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsSignalQualityRuleRepository extends ReactiveCrudRepository<AgentOpsSignalQualityRule, UUID> {

    Flux<AgentOpsSignalQualityRule> findAllByOrderByCodeAsc();

    Flux<AgentOpsSignalQualityRule> findByEnabledTrueOrderByCodeAsc();

    Mono<AgentOpsSignalQualityRule> findByCode(String code);

    @Query("""
            SELECT *
            FROM agentops_signal_quality_rules
            WHERE code = ANY(:codes)
            ORDER BY code ASC
            """)
    Flux<AgentOpsSignalQualityRule> findByCodes(String[] codes);
}
