package com.svedentsov.qa.orchestration.runtime.taskboard;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.time.Instant;
import java.util.UUID;

/**
 * R2DBC-репозиторий для временных блокировок агентских задач.
 */
public interface AgentTaskLeaseRepository extends ReactiveCrudRepository<AgentTaskLease, UUID> {

    Flux<AgentTaskLease> findByExpiresAtBefore(Instant expiresAt);
}
