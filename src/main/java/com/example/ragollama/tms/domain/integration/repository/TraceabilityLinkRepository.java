package com.example.ragollama.tms.domain.integration.repository;

import com.example.ragollama.tms.domain.integration.entity.TraceabilityLink;
import com.example.ragollama.tms.domain.integration.entity.TraceabilityLink.EntityType;
import com.example.ragollama.tms.domain.integration.entity.TraceabilityLink.LinkType;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Repository для работы со связями отслеживания.
 */
@Repository
public interface TraceabilityLinkRepository extends R2dbcRepository<TraceabilityLink, UUID> {

    // === Поиск исходящих связей (от сущности) ===

    /**
     * Найти все активные исходящие связи для сущности
     */
    @Query("""
            SELECT * FROM traceability_links 
            WHERE source_entity_type = :entityType 
              AND source_entity_id = :entityId 
              AND valid_to IS NULL
            ORDER BY strength DESC, created_at DESC
            """)
    Flux<TraceabilityLink> findOutgoingLinks(EntityType entityType, UUID entityId);

    /**
     * Найти исходящие связи по типу
     */
    @Query("""
            SELECT * FROM traceability_links 
            WHERE source_entity_type = :entityType 
              AND source_entity_id = :entityId 
              AND link_type = :linkType
              AND valid_to IS NULL
            ORDER BY strength DESC, created_at DESC
            """)
    Flux<TraceabilityLink> findOutgoingLinksByType(EntityType entityType, UUID entityId, LinkType linkType);

    // === Поиск входящих связей (к сущности) ===

    /**
     * Найти все активные входящие связи для сущности
     */
    @Query("""
            SELECT * FROM traceability_links 
            WHERE target_entity_type = :entityType 
              AND target_entity_id = :entityId 
              AND valid_to IS NULL
            ORDER BY strength DESC, created_at DESC
            """)
    Flux<TraceabilityLink> findIncomingLinks(EntityType entityType, UUID entityId);

    /**
     * Найти входящие связи по типу
     */
    @Query("""
            SELECT * FROM traceability_links 
            WHERE target_entity_type = :entityType 
              AND target_entity_id = :entityId 
              AND link_type = :linkType
              AND valid_to IS NULL
            ORDER BY strength DESC, created_at DESC
            """)
    Flux<TraceabilityLink> findIncomingLinksByType(EntityType entityType, UUID entityId, LinkType linkType);

    // === Поиск всех связей для сущности ===

    /**
     * Найти все активные связи (входящие и исходящие) для сущности
     */
    @Query("""
            SELECT * FROM traceability_links 
            WHERE (source_entity_type = :entityType AND source_entity_id = :entityId)
               OR (target_entity_type = :entityType AND target_entity_id = :entityId)
              AND valid_to IS NULL
            ORDER BY created_at DESC
            """)
    Flux<TraceabilityLink> findAllLinksForEntity(EntityType entityType, UUID entityId);

    // === Поиск по типу связи ===

    /**
     * Найти все активные связи определённого типа
     */
    @Query("""
            SELECT * FROM traceability_links 
            WHERE link_type = :linkType 
              AND valid_to IS NULL
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<TraceabilityLink> findByLinkType(LinkType linkType, int limit);

    // === Проверка существования связи ===

    /**
     * Проверить существование активной связи между сущностями
     */
    @Query("""
            SELECT COUNT(*) > 0 FROM traceability_links 
            WHERE source_entity_type = :sourceType 
              AND source_entity_id = :sourceId
              AND target_entity_type = :targetType 
              AND target_entity_id = :targetId
              AND link_type = :linkType
              AND valid_to IS NULL
            """)
    Mono<Boolean> existsActiveLink(EntityType sourceType, UUID sourceId,
                                   EntityType targetType, UUID targetId, LinkType linkType);

    /**
     * Найти активную связь между сущностями
     */
    @Query("""
            SELECT * FROM traceability_links 
            WHERE source_entity_type = :sourceType 
              AND source_entity_id = :sourceId
              AND target_entity_type = :targetType 
              AND target_entity_id = :targetId
              AND link_type = :linkType
              AND valid_to IS NULL
            LIMIT 1
            """)
    Mono<TraceabilityLink> findActiveLink(EntityType sourceType, UUID sourceId,
                                          EntityType targetType, UUID targetId, LinkType linkType);

    // === Подсчёт связей ===

    /**
     * Подсчитать количество исходящих связей для сущности
     */
    @Query("""
            SELECT COUNT(*) FROM traceability_links 
            WHERE source_entity_type = :entityType 
              AND source_entity_id = :entityId 
              AND valid_to IS NULL
            """)
    Mono<Long> countOutgoingLinks(EntityType entityType, UUID entityId);

    /**
     * Подсчитать количество входящих связей для сущности
     */
    @Query("""
            SELECT COUNT(*) FROM traceability_links 
            WHERE target_entity_type = :entityType 
              AND target_entity_id = :entityId 
              AND valid_to IS NULL
            """)
    Mono<Long> countIncomingLinks(EntityType entityType, UUID entityId);

    // === Деактивация связей ===

    /**
     * Деактивировать связь (установить valid_to)
     */
    @Query("""
            UPDATE traceability_links 
            SET valid_to = NOW(), updated_at = NOW()
            WHERE id = :id AND valid_to IS NULL
            """)
    Mono<Integer> deactivateLink(UUID id);

    /**
     * Деактивировать все исходящие связи для сущности
     */
    @Query("""
            UPDATE traceability_links 
            SET valid_to = NOW(), updated_at = NOW()
            WHERE source_entity_type = :entityType 
              AND source_entity_id = :entityId 
              AND valid_to IS NULL
            """)
    Mono<Integer> deactivateAllOutgoingLinks(EntityType entityType, UUID entityId);

    /**
     * Деактивировать все входящие связи для сущности
     */
    @Query("""
            UPDATE traceability_links 
            SET valid_to = NOW(), updated_at = NOW()
            WHERE target_entity_type = :entityType 
              AND target_entity_id = :entityId 
              AND valid_to IS NULL
            """)
    Mono<Integer> deactivateAllIncomingLinks(EntityType entityType, UUID entityId);

    // === Поиск для графового представления ===

    /**
     * Найти все связи в пределах проекта (через test_cases)
     */
    @Query("""
            SELECT tl.* FROM traceability_links tl
            JOIN test_cases tc ON tl.source_entity_id = tc.id
            WHERE tc.project_id = :projectId
              AND tl.source_entity_type = 'TEST_CASE'
              AND tl.valid_to IS NULL
            ORDER BY tl.created_at DESC
            """)
    Flux<TraceabilityLink> findTestCaseLinksByProject(UUID projectId);

    // === Исторические связи ===

    /**
     * Найти историю связей для сущности (включая деактивированные)
     */
    @Query("""
            SELECT * FROM traceability_links 
            WHERE source_entity_id = :entityId OR target_entity_id = :entityId
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<TraceabilityLink> findLinkHistory(UUID entityId, int limit);

    // === Вставка с обработкой конфликтов ===

    /**
     * Вставить связь, игнорируя конфликт уникальности.
     * Использует INSERT ... SELECT ... WHERE NOT EXISTS паттерн, так как partial unique index
     * не поддерживается в ON CONFLICT.
     * Возвращает количество вставленных строк (1 - вставлено, 0 - уже существует).
     */
    @Query("""
            INSERT INTO traceability_links 
            (id, source_entity_type, source_entity_id, target_entity_type, target_entity_id, 
             link_type, strength, confidence, is_manual, context, version, valid_from, 
             created_by, created_at, updated_at)
            SELECT :id, :sourceEntityType, :sourceEntityId, :targetEntityType, :targetEntityId,
                   :linkType, :strength, :confidence, :isManual, :context::jsonb, :version, :validFrom,
                   :createdBy, :createdAt, :updatedAt
            WHERE NOT EXISTS (
                SELECT 1 FROM traceability_links
                WHERE source_entity_type = :sourceEntityType
                  AND source_entity_id = :sourceEntityId
                  AND target_entity_type = :targetEntityType
                  AND target_entity_id = :targetEntityId
                  AND link_type = :linkType
                  AND valid_to IS NULL
            )
            """)
    Mono<Integer> insertIgnoreConflict(UUID id, EntityType sourceEntityType, UUID sourceEntityId,
                                       EntityType targetEntityType, UUID targetEntityId,
                                       LinkType linkType, Float strength, Float confidence,
                                       Boolean isManual, String context, Integer version,
                                       OffsetDateTime validFrom, String createdBy,
                                       OffsetDateTime createdAt, OffsetDateTime updatedAt);
}
