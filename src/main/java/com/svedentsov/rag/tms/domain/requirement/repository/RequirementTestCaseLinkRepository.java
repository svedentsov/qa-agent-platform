package com.svedentsov.rag.tms.domain.requirement.repository;

import com.svedentsov.rag.tms.domain.requirement.entity.RequirementTestCaseLink;
import com.svedentsov.rag.tms.domain.requirement.entity.RequirementTestCaseLink.LinkType;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Репозиторий для работы со связями требований и тест-кейсов.
 */
@Repository
public interface RequirementTestCaseLinkRepository extends ReactiveCrudRepository<RequirementTestCaseLink, UUID> {

    /**
     * Находит все связи для требования.
     */
    Flux<RequirementTestCaseLink> findByRequirementIdAndIsActiveTrueOrderByCreatedAtDesc(UUID requirementId);

    /**
     * Находит все связи для тест-кейса.
     */
    Flux<RequirementTestCaseLink> findByTestCaseIdAndIsActiveTrueOrderByCreatedAtDesc(UUID testCaseId);

    /**
     * Находит связь между конкретным требованием и тест-кейсом.
     */
    Mono<RequirementTestCaseLink> findByRequirementIdAndTestCaseIdAndIsActiveTrue(UUID requirementId, UUID testCaseId);

    /**
     * Проверяет существование связи.
     */
    Mono<Boolean> existsByRequirementIdAndTestCaseIdAndIsActiveTrue(UUID requirementId, UUID testCaseId);

    /**
     * Подсчитывает связи для требования.
     */
    Mono<Long> countByRequirementIdAndIsActiveTrue(UUID requirementId);

    /**
     * Подсчитывает связи для тест-кейса.
     */
    Mono<Long> countByTestCaseIdAndIsActiveTrue(UUID testCaseId);

    /**
     * Подсчитывает полные покрытия для требования.
     */
    Mono<Long> countByRequirementIdAndLinkTypeAndIsActiveTrue(UUID requirementId, LinkType linkType);

    /**
     * Находит все связи для проекта (через требования проекта).
     */
    @Query("""
            SELECT rtl.* FROM requirement_test_case_links rtl
            JOIN requirements r ON rtl.requirement_id = r.id
            WHERE r.project_id = :projectId
            AND rtl.is_active = true
            ORDER BY rtl.created_at DESC
            """)
    Flux<RequirementTestCaseLink> findByProjectId(UUID projectId);

    /**
     * Деактивирует все связи для требования.
     */
    @Query("""
            UPDATE requirement_test_case_links
            SET is_active = false, updated_at = NOW()
            WHERE requirement_id = :requirementId AND is_active = true
            """)
    Mono<Integer> deactivateByRequirementId(UUID requirementId);

    /**
     * Деактивирует все связи для тест-кейса.
     */
    @Query("""
            UPDATE requirement_test_case_links
            SET is_active = false, updated_at = NOW()
            WHERE test_case_id = :testCaseId AND is_active = true
            """)
    Mono<Integer> deactivateByTestCaseId(UUID testCaseId);

    /**
     * Удаляет связи с низкой уверенностью для требования.
     */
    @Query("""
            UPDATE requirement_test_case_links
            SET is_active = false, updated_at = NOW()
            WHERE requirement_id = :requirementId
            AND confidence < :threshold
            AND is_active = true
            """)
    Mono<Integer> deactivateLowConfidenceLinks(UUID requirementId, Float threshold);
}
