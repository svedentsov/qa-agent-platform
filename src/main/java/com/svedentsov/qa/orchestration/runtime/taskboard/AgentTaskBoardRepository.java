package com.svedentsov.qa.orchestration.runtime.taskboard;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * R2DBC-репозиторий для устойчивых контейнеров доски задач.
 */
public interface AgentTaskBoardRepository extends ReactiveCrudRepository<AgentTaskBoard, UUID> {

    Flux<AgentTaskBoard> findByTenantIdAndProjectIdOrderByCreatedAtDesc(String tenantId, UUID projectId);
}
