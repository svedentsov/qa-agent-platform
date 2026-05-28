package com.svedentsov.qa.aiagenttesting.domain.run.repository;

import com.svedentsov.qa.aiagenttesting.domain.run.entity.TestbenchQualityCheck;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface TestbenchQualityCheckRepository extends R2dbcRepository<TestbenchQualityCheck, UUID> {

    Flux<TestbenchQualityCheck> findByRunIdOrderBySortOrderAsc(UUID runId);
}
