package com.svedentsov.qa.aiagenttesting.domain.catalog.repository;

import com.svedentsov.qa.aiagenttesting.domain.catalog.entity.TestbenchScenario;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface TestbenchScenarioRepository extends R2dbcRepository<TestbenchScenario, UUID> {

    Flux<TestbenchScenario> findByPackageIdAndStatusOrderByCodeAsc(UUID packageId, String status);

    Flux<TestbenchScenario> findByAgentNameAndStatusOrderByCodeAsc(String agentName, String status);

    Flux<TestbenchScenario> findByPackageIdAndAgentNameAndStatusOrderByCodeAsc(UUID packageId, String agentName, String status);
}
