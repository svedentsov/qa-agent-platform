package com.svedentsov.qa.orchestration.runtime.workspace;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Task Workspace Defect Repository для контура рабочих областей agent runtime.
 */
public interface AgentTaskWorkspaceDefectRepository extends ReactiveCrudRepository<AgentTaskWorkspaceDefect, UUID> {

    Flux<AgentTaskWorkspaceDefect> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);
}
