package com.svedentsov.qa.orchestration.runtime.workspace;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Task Workspace Event Repository для контура рабочих областей agent runtime.
 */
public interface AgentTaskWorkspaceEventRepository extends ReactiveCrudRepository<AgentTaskWorkspaceEvent, UUID> {

    Flux<AgentTaskWorkspaceEvent> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);
}
