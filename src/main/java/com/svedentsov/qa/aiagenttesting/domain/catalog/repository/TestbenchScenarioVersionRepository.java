package com.svedentsov.qa.aiagenttesting.domain.catalog.repository;

import com.svedentsov.qa.aiagenttesting.domain.catalog.entity.TestbenchScenarioVersion;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestbenchScenarioVersionRepository extends R2dbcRepository<TestbenchScenarioVersion, UUID> {

    Flux<TestbenchScenarioVersion> findByScenarioIdOrderByActiveDescVersionDesc(UUID scenarioId);

    Mono<TestbenchScenarioVersion> findFirstByScenarioIdAndActiveTrue(UUID scenarioId);
}
