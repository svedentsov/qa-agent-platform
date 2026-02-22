package com.example.ragollama.knowledge.repository;

import com.example.ragollama.knowledge.domain.KnowledgeIntegrationCollection;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface KnowledgeIntegrationCollectionRepository extends ReactiveCrudRepository<KnowledgeIntegrationCollection, UUID> {

    /**
     * Найти все связи для указанной коллекции
     */
    Flux<KnowledgeIntegrationCollection> findByCollectionId(UUID collectionId);

    /**
     * Найти все связи для указанной интеграции
     */
    Flux<KnowledgeIntegrationCollection> findByIntegrationId(UUID integrationId);

    /**
     * Найти связь по интеграции и идентификатору источника
     */
    Mono<KnowledgeIntegrationCollection> findByIntegrationIdAndSourceIdentifier(UUID integrationId, String sourceIdentifier);

    /**
     * Удалить связь по ID интеграции и идентификатору источника
     */
    Mono<Void> deleteByIntegrationIdAndSourceIdentifier(UUID integrationId, String sourceIdentifier);

    /**
     * Удалить все связи для указанной коллекции
     */
    Mono<Void> deleteByCollectionId(UUID collectionId);

    /**
     * Удалить все связи для указанной интеграции
     */
    Mono<Void> deleteByIntegrationId(UUID integrationId);

    /**
     * Проверить существование связи
     */
    Mono<Boolean> existsByIntegrationIdAndSourceIdentifier(UUID integrationId, String sourceIdentifier);

    /**
     * Найти по статусу синхронизации
     */
    Flux<KnowledgeIntegrationCollection> findBySyncStatus(KnowledgeIntegrationCollection.SyncStatus status);

    /**
     * Найти связи по коллекции и статусу
     */
    Flux<KnowledgeIntegrationCollection> findByCollectionIdAndSyncStatus(UUID collectionId, KnowledgeIntegrationCollection.SyncStatus status);
}
