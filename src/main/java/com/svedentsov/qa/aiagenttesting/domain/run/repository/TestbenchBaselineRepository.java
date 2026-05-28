package com.svedentsov.qa.aiagenttesting.domain.run.repository;

import com.svedentsov.qa.aiagenttesting.domain.run.entity.TestbenchBaseline;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestbenchBaselineRepository extends R2dbcRepository<TestbenchBaseline, UUID> {

    Mono<TestbenchBaseline> findByAgentNameAndScenarioIdAndStatus(String agentName, UUID scenarioId, String status);

    Flux<TestbenchBaseline> findByAgentNameOrderByApprovedAtDesc(String agentName);
}
