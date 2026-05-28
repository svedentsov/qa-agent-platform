package com.svedentsov.qa.aiagenttesting.domain.catalog.repository;

import com.svedentsov.qa.aiagenttesting.domain.catalog.entity.TestbenchScenarioPackage;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestbenchScenarioPackageRepository extends R2dbcRepository<TestbenchScenarioPackage, UUID> {

    Mono<TestbenchScenarioPackage> findByCode(String code);

    Flux<TestbenchScenarioPackage> findByStatusOrderByTitleAsc(String status);
}
