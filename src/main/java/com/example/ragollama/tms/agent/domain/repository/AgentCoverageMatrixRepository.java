package com.example.ragollama.tms.agent.domain.repository;

import com.example.ragollama.tms.agent.domain.entity.AgentCoverageMatrix;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы с детальным покрытием агентов.
 */
public interface AgentCoverageMatrixRepository extends R2dbcRepository<AgentCoverageMatrix, UUID> {

    /**
     * Найти все активные записи для проекта.
     */
    Flux<AgentCoverageMatrix> findAllByProjectIdAndIsActiveTrue(UUID projectId);

    /**
     * Найти конкретную запись покрытия.
     */
    Mono<AgentCoverageMatrix> findByAgentNameAndProjectIdAndCoverageTypeAndCoverageKey(
            String agentName, UUID projectId, String coverageType, String coverageKey);

    /**
     * Деактивировать старые записи.
     */
    @Query("""
            UPDATE agent_coverage_detail
            SET is_active = false, updated_at = NOW()
            WHERE agent_name = :agentName AND project_id = :projectId AND coverage_type = :coverageType
            """)
    Mono<Integer> deactivateByAgentNameAndProjectIdAndCoverageType(
            @Param("agentName") String agentName,
            @Param("projectId") UUID projectId,
            @Param("coverageType") String coverageType);
}
