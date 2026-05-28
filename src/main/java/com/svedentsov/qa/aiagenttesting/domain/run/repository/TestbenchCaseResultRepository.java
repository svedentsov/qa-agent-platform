package com.svedentsov.qa.aiagenttesting.domain.run.repository;

import com.svedentsov.qa.aiagenttesting.domain.run.entity.TestbenchCaseResult;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface TestbenchCaseResultRepository extends R2dbcRepository<TestbenchCaseResult, UUID> {

    Flux<TestbenchCaseResult> findByRunIdOrderBySortOrderAscCaseKeyAsc(UUID runId);
}
