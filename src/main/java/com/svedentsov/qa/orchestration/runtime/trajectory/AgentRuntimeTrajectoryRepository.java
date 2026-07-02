package com.svedentsov.qa.orchestration.runtime.trajectory;

import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * R2DBC-репозиторий для сохраненных записей траектории, воспроизведения и оценки агентской среды.
 */
@Repository
public interface AgentRuntimeTrajectoryRepository extends ReactiveCrudRepository<AgentRuntimeTrajectory, UUID> {

    Mono<AgentRuntimeTrajectory> findByAssistantMessageId(UUID assistantMessageId);

    Flux<AgentRuntimeTrajectory> findBySessionIdOrderByCreatedAtDesc(UUID sessionId);

    @Modifying
    @Query("""
            DELETE FROM agent_runtime_trajectories
            WHERE created_at < :cutoff
            """)
    Mono<Integer> deleteByCreatedAtBefore(@Param("cutoff") Instant cutoff);
}
