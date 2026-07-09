package com.svedentsov.qa.orchestration.runtime.workspace;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Task Workspace Check Repository для контура рабочих областей agent runtime.
 */
public interface AgentTaskWorkspaceCheckRepository extends ReactiveCrudRepository<AgentTaskWorkspaceCheck, UUID> {

    Flux<AgentTaskWorkspaceCheck> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);
}
