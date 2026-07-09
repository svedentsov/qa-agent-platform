package com.svedentsov.qa.orchestration.skillcurator;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * R2DBC-репозиторий кандидатов навыков Curator.
 */
public interface AgentSkillCandidateRepository extends ReactiveCrudRepository<AgentSkillCandidateEntity, UUID> {

    Flux<AgentSkillCandidateEntity> findByStatusOrderByCreatedAtDesc(String status);

    Flux<AgentSkillCandidateEntity> findAllByOrderByCreatedAtDesc();

    Mono<AgentSkillCandidateEntity> findFirstBySourceTrajectoryIdOrderByCreatedAtDesc(UUID trajectoryId);

    @Query("""
            SELECT status, COUNT(*) AS count
            FROM agent_skill_candidates
            GROUP BY status
            """)
    Flux<StatusCountRow> countByStatus();
}
