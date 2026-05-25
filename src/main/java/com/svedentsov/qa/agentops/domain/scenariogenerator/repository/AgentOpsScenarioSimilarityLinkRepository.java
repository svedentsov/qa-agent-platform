package com.svedentsov.qa.agentops.domain.scenariogenerator.repository;

import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsScenarioSimilarityLink;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsScenarioSimilarityLinkRepository extends ReactiveCrudRepository<AgentOpsScenarioSimilarityLink, UUID> {

    Flux<AgentOpsScenarioSimilarityLink> findByScenarioId(UUID scenarioId);
}
