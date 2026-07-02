package com.svedentsov.qa.orchestration.runtime.taskboard;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.data.r2dbc.repository.Query;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * R2DBC-репозиторий для очереди задач внутри доски задач агентской среды.
 */
public interface AgentTaskRepository extends ReactiveCrudRepository<AgentTask, UUID> {

    Flux<AgentTask> findByBoardIdOrderByCreatedAtAsc(UUID boardId);

    @Query("""
            SELECT *
            FROM agent_runtime_tasks
            WHERE board_id = :boardId AND status = :status
            ORDER BY created_at ASC
            LIMIT 1
            """)
    Mono<AgentTask> findFirstByBoardIdAndStatusOrderByCreatedAtAsc(UUID boardId, String status);
}
