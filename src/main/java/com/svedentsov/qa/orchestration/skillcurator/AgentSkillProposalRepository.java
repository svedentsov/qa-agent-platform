package com.svedentsov.qa.orchestration.skillcurator;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * R2DBC-репозиторий proposal inbox для Curator.
 */
public interface AgentSkillProposalRepository extends ReactiveCrudRepository<AgentSkillProposalEntity, UUID> {

    Flux<AgentSkillProposalEntity> findByStatusOrderByCreatedAtDesc(String status);

    Flux<AgentSkillProposalEntity> findAllByOrderByCreatedAtDesc();

    Flux<AgentSkillProposalEntity> findByCandidateIdOrderByCreatedAtDesc(UUID candidateId);

    @Query("""
            SELECT *
            FROM agent_skill_proposals
            WHERE (:status IS NULL OR status = :status)
              AND (:action IS NULL OR action = :action)
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<AgentSkillProposalEntity> search(
            @Param("status") String status,
            @Param("action") String action,
            @Param("limit") int limit
    );

    @Query("""
            SELECT COUNT(*)
            FROM agent_skill_proposals
            WHERE target_skill_id = :targetSkillId
              AND status IN ('DRAFT', 'READY_FOR_REVIEW', 'CHANGES_REQUESTED', 'APPROVED')
            """)
    Mono<Long> countOpenForTarget(@Param("targetSkillId") UUID targetSkillId);

    @Query("""
            SELECT status, COUNT(*) AS count
            FROM agent_skill_proposals
            GROUP BY status
            """)
    Flux<StatusCountRow> countByStatus();

    @Query("""
            SELECT COUNT(*)
            FROM agent_skill_proposals
            WHERE duplicates_json NOT LIKE '%"level":"NONE"%'
            """)
    Mono<Long> countDuplicateRisk();
}
