package com.svedentsov.qa.agentops.domain.alerting.repository;

import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsEscalationChain;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsEscalationChainRepository extends ReactiveCrudRepository<AgentOpsEscalationChain, UUID> {

    Flux<AgentOpsEscalationChain> findByActiveTrueOrderByPrimaryDescUpdatedAtDescNameAsc();

    @Query("""
            SELECT *
            FROM agentops_escalation_chains
            WHERE is_active = TRUE
              AND (:projectId IS NULL OR project_id IS NULL OR project_id = :projectId)
              AND (:modelVersionId IS NULL OR model_version_id IS NULL OR model_version_id = :modelVersionId)
            ORDER BY
              is_primary DESC,
              CASE WHEN :modelVersionId IS NOT NULL AND model_version_id = :modelVersionId THEN 0 ELSE 1 END,
              CASE WHEN :projectId IS NOT NULL AND project_id = :projectId THEN 0 ELSE 1 END,
              updated_at DESC,
              name ASC
            """)
    Flux<AgentOpsEscalationChain> findActiveForScope(UUID projectId, UUID modelVersionId);

    Mono<AgentOpsEscalationChain> findByCode(String code);

    @Modifying
    @Query("""
            UPDATE agentops_escalation_chains
            SET is_primary = FALSE,
                updated_at = NOW()
            WHERE is_primary = TRUE
            """)
    Mono<Void> clearPrimary();

    @Modifying
    @Query("""
            UPDATE agentops_escalation_chains
            SET is_primary = FALSE,
                updated_at = NOW()
            WHERE is_primary = TRUE
              AND (:projectId IS NULL OR project_id IS NULL OR project_id = :projectId)
              AND (:modelVersionId IS NULL OR model_version_id IS NULL OR model_version_id = :modelVersionId)
            """)
    Mono<Void> clearPrimaryForScope(UUID projectId, UUID modelVersionId);

    @Modifying
    @Query("""
            UPDATE agentops_escalation_chains
            SET is_primary = FALSE,
                updated_at = NOW()
            WHERE is_primary = TRUE
              AND id <> :chainId
            """)
    Mono<Void> clearPrimaryExcept(UUID chainId);

    @Modifying
    @Query("""
            UPDATE agentops_escalation_chains
            SET is_primary = FALSE,
                updated_at = NOW()
            WHERE is_primary = TRUE
              AND id <> :chainId
              AND (:projectId IS NULL OR project_id IS NULL OR project_id = :projectId)
              AND (:modelVersionId IS NULL OR model_version_id IS NULL OR model_version_id = :modelVersionId)
            """)
    Mono<Void> clearPrimaryExceptForScope(UUID chainId, UUID projectId, UUID modelVersionId);

    @Query("""
            SELECT *
            FROM agentops_escalation_chains
            WHERE is_primary = TRUE
            ORDER BY updated_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsEscalationChain> findPrimary();
}
