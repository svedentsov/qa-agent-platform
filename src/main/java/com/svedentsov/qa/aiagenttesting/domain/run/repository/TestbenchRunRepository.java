package com.svedentsov.qa.aiagenttesting.domain.run.repository;

import com.svedentsov.qa.aiagenttesting.domain.run.entity.TestbenchRun;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface TestbenchRunRepository extends R2dbcRepository<TestbenchRun, UUID> {

    Flux<TestbenchRun> findByAgentNameOrderByStartedAtDesc(String agentName);

    Flux<TestbenchRun> findByRunSetIdOrderByStartedAtDesc(UUID runSetId);

    Flux<TestbenchRun> findByStatusOrderByStartedAtDesc(String status);
}
