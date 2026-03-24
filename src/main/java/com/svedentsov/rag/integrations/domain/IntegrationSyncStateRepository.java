package com.svedentsov.rag.integrations.domain;

import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface IntegrationSyncStateRepository extends ReactiveCrudRepository<IntegrationSyncState, UUID> {

    /**
     * Найти все состояния для указанной интеграции
     */
    Flux<IntegrationSyncState> findByIntegrationId(UUID integrationId);

    /**
     * Найти состояние по интеграции, типу и ID сущности
     */
    Mono<IntegrationSyncState> findByIntegrationIdAndEntityTypeAndEntityId(
            UUID integrationId, String entityType, String entityId);

    /**
     * Найти все состояния для указанной локальной страницы
     */
    Flux<IntegrationSyncState> findByLocalPageId(UUID localPageId);

    /**
     * Удалить состояние по интеграции, типу и ID сущности
     */
    Mono<Void> deleteByIntegrationIdAndEntityTypeAndEntityId(
            UUID integrationId, String entityType, String entityId);

    /**
     * Удалить все состояния для указанной интеграции
     */
    Mono<Void> deleteByIntegrationId(UUID integrationId);

    /**
     * Удалить все состояния для указанной локальной страницы
     */
    Mono<Void> deleteByLocalPageId(UUID localPageId);

    /**
     * Найти состояния старше указанной даты (для очистки)
     */
    Flux<IntegrationSyncState> findByLastSyncedAtBefore(OffsetDateTime threshold);

    /**
     * Найти состояния с действием DELETE (для очистки)
     */
    Flux<IntegrationSyncState> findBySyncAction(IntegrationSyncState.SyncAction action);

    /**
     * Обновить действие синхронизации
     */
    @Modifying
    @Query("UPDATE integration_sync_states SET sync_action = :action, updated_at = NOW() WHERE id = :id")
    Mono<Integer> updateSyncAction(@Param("id") UUID id, @Param("action") String action);

    /**
     * Найти все ID сущностей для интеграции
     */
    @Query("SELECT entity_id FROM integration_sync_states WHERE integration_id = :integrationId AND entity_type = :entityType")
    Flux<String> findEntityIdsByIntegrationIdAndEntityType(
            @Param("integrationId") UUID integrationId, @Param("entityType") String entityType);

    /**
     * Найти локальные страницы, которые больше не существуют во внешней системе
     */
    @Query("""
            SELECT local_page_id FROM integration_sync_states
            WHERE integration_id = :integrationId
            AND entity_type = :entityType
            AND entity_id NOT IN (:remoteEntityIds)
            AND local_page_id IS NOT NULL
            """)
    Flux<UUID> findOrphanedLocalPages(
            @Param("integrationId") UUID integrationId,
            @Param("entityType") String entityType,
            @Param("remoteEntityIds") List<String> remoteEntityIds);
}
