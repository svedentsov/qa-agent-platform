package com.svedentsov.qa.agentops.domain.signalquality.repository;

import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRuleGroup;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsSignalQualityRuleGroupRepository extends ReactiveCrudRepository<AgentOpsSignalQualityRuleGroup, UUID> {

    Flux<AgentOpsSignalQualityRuleGroup> findAllByOrderBySortOrderAsc();
}
