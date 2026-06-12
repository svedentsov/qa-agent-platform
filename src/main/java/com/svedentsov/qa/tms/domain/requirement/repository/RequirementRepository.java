package com.svedentsov.qa.tms.domain.requirement.repository;

import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement.RequirementStatus;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы с требованиями.
 */
@Repository
public interface RequirementRepository extends ReactiveCrudRepository<Requirement, UUID> {

    /**
     * Находит все требования проекта.
     */
    Flux<Requirement> findByProjectIdOrderByCreatedAtDesc(UUID projectId);

    /**
     * Находит требования проекта по статусу.
     */
    Flux<Requirement> findByProjectIdAndStatusOrderByCreatedAtDesc(UUID projectId, RequirementStatus status);

    /**
     * Находит требования по источнику.
     */
    Flux<Requirement> findBySourceIdAndSourceType(UUID sourceId, String sourceType);

    /**
     * Подсчитывает требования проекта по статусу.
     */
    Mono<Long> countByProjectIdAndStatus(UUID projectId, RequirementStatus status);

    /**
     * Подсчитывает все требования проекта.
     */
    Mono<Long> countByProjectId(UUID projectId);

    /**
     * Находит требования без связей с тест-кейсами (непокрытые).
     */
    @Query("""
            SELECT r.* FROM requirements r
            WHERE r.project_id = :projectId
            AND r.status IN ('APPROVED', 'ACTIVE')
            AND r.id NOT IN (
                SELECT DISTINCT rtl.requirement_id 
                FROM requirement_test_case_links rtl 
                WHERE rtl.is_active = true
            )
            ORDER BY r.created_at DESC
            """)
    Flux<Requirement> findUncoveredRequirements(UUID projectId);

    /**
     * Находит требования со связями (покрытые).
     */
    @Query("""
            SELECT DISTINCT r.* FROM requirements r
            JOIN requirement_test_case_links rtl ON r.id = rtl.requirement_id
            WHERE r.project_id = :projectId
            AND r.status IN ('APPROVED', 'ACTIVE')
            AND rtl.is_active = true
            ORDER BY r.created_at DESC
            """)
    Flux<Requirement> findCoveredRequirements(UUID projectId);

    /**
     * Удаляет все требования проекта.
     */
    Mono<Void> deleteByProjectId(UUID projectId);
}
