package com.svedentsov.qa.orchestration.doctor;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Health Signal Repository для контура диагностики Agent Doctor.
 */
public interface AgentHealthSignalRepository extends ReactiveCrudRepository<AgentHealthSignal, UUID> {
    Flux<AgentHealthSignal> findByScanIdOrderByObservedAtDesc(UUID scanId);
}
