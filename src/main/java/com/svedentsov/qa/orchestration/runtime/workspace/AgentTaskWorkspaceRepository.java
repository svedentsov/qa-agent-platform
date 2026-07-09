package com.svedentsov.qa.orchestration.runtime.workspace;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Task Workspace Repository для контура рабочих областей agent runtime.
 */
public interface AgentTaskWorkspaceRepository extends ReactiveCrudRepository<AgentTaskWorkspace, UUID> {

    Flux<AgentTaskWorkspace> findByStatusOrderByUpdatedAtDesc(AgentTaskWorkspaceStatus status);

    Flux<AgentTaskWorkspace> findByRuntimeModeIdOrderByUpdatedAtDesc(String runtimeModeId);

    Flux<AgentTaskWorkspace> findByTaskBoardIdOrderByCreatedAtDesc(UUID taskBoardId);
}
