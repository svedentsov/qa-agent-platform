package com.example.ragollama.integrations.service;

import com.example.ragollama.integrations.domain.IntegrationConfig;
import com.example.ragollama.integrations.domain.IntegrationRepository;
import com.example.ragollama.integrations.domain.IntegrationSyncState;
import com.example.ragollama.integrations.domain.IntegrationSyncStateRepository;
import com.example.ragollama.knowledge.domain.KnowledgeCollection;
import com.example.ragollama.knowledge.domain.KnowledgeIntegrationCollection;
import com.example.ragollama.knowledge.domain.KnowledgePage;
import com.example.ragollama.knowledge.repository.KnowledgeCollectionRepository;
import com.example.ragollama.knowledge.repository.KnowledgeIntegrationCollectionRepository;
import com.example.ragollama.knowledge.repository.KnowledgePageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сервис для управления интеграцией внешних источников с коллекциями базы знаний.
 * Отвечает за синхронизацию, отслеживание состояния и управление связями.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationCollectionService {

    private final IntegrationRepository integrationRepository;
    private final KnowledgeCollectionRepository collectionRepository;
    private final KnowledgeIntegrationCollectionRepository integrationCollectionRepository;
    private final KnowledgePageRepository pageRepository;
    private final IntegrationSyncStateRepository syncStateRepository;

    /**
     * Привязать интеграцию к коллекции.
     * При синхронизации данные из интеграции будут автоматически попадать в эту коллекцию.
     */
    @Transactional
    public Mono<IntegrationConfig> linkIntegrationToCollection(UUID integrationId, UUID collectionId) {
        return Mono.zip(
                        integrationRepository.findById(integrationId)
                                .switchIfEmpty(Mono.error(new IllegalArgumentException("Integration not found: " + integrationId))),
                        collectionRepository.findById(collectionId)
                                .switchIfEmpty(Mono.error(new IllegalArgumentException("Collection not found: " + collectionId)))
                )
                .flatMap(tuple -> {
                    IntegrationConfig integration = tuple.getT1();
                    integration.setTargetCollectionId(collectionId);
                    return integrationRepository.save(integration);
                })
                .doOnSuccess(result -> log.info("Linked integration {} to collection {}", integrationId, collectionId));
    }

    /**
     * Отвязать интеграцию от коллекции.
     */
    @Transactional
    public Mono<IntegrationConfig> unlinkIntegrationFromCollection(UUID integrationId) {
        return integrationRepository.findById(integrationId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Integration not found: " + integrationId)))
                .flatMap(integration -> {
                    UUID previousCollectionId = integration.getTargetCollectionId();
                    integration.setTargetCollectionId(null);
                    return integrationRepository.save(integration)
                            .doOnSuccess(result -> log.info("Unlinked integration {} from collection {}",
                                    integrationId, previousCollectionId));
                });
    }

    /**
     * Получить целевую коллекцию для интеграции.
     */
    @Transactional(readOnly = true)
    public Mono<KnowledgeCollection> getTargetCollection(UUID integrationId) {
        return integrationRepository.findById(integrationId)
                .flatMap(integration -> {
                    if (integration.getTargetCollectionId() == null) {
                        return Mono.empty();
                    }
                    return collectionRepository.findById(integration.getTargetCollectionId());
                });
    }

    /**
     * Получить все интеграции, привязанные к коллекции.
     */
    @Transactional(readOnly = true)
    public Flux<IntegrationConfig> getIntegrationsByCollection(UUID collectionId) {
        return integrationRepository.findByTargetCollectionId(collectionId);
    }

    /**
     * Получить все интеграционные источники для коллекции.
     */
    @Transactional(readOnly = true)
    public Flux<KnowledgeIntegrationCollection> getIntegrationSourcesByCollection(UUID collectionId) {
        return integrationCollectionRepository.findByCollectionId(collectionId);
    }

    /**
     * Создать или обновить связь интеграционного источника с коллекцией.
     * Используется при синхронизации данных из внешних систем.
     */
    @Transactional
    public Mono<KnowledgeIntegrationCollection> upsertIntegrationSource(
            UUID integrationId,
            UUID collectionId,
            String sourceIdentifier,
            String externalUrl) {

        return integrationCollectionRepository
                .findByIntegrationIdAndSourceIdentifier(integrationId, sourceIdentifier)
                .flatMap(existing -> {
                    // Обновляем существующую запись
                    existing.setExternalUrl(externalUrl);
                    existing.markAsSyncing();
                    return integrationCollectionRepository.save(existing);
                })
                .switchIfEmpty(Mono.defer(() -> {
                    // Создаем новую запись
                    KnowledgeIntegrationCollection newLink = KnowledgeIntegrationCollection.builder()
                            .integrationId(integrationId)
                            .collectionId(collectionId)
                            .sourceIdentifier(sourceIdentifier)
                            .externalUrl(externalUrl)
                            .syncStatus(KnowledgeIntegrationCollection.SyncStatus.SYNCING)
                            .build();
                    return integrationCollectionRepository.save(newLink);
                }));
    }

    /**
     * Отметить синхронизацию как успешную.
     */
    @Transactional
    public Mono<KnowledgeIntegrationCollection> markAsSynced(UUID linkId) {
        return integrationCollectionRepository.findById(linkId)
                .flatMap(link -> {
                    link.markAsSynced();
                    return integrationCollectionRepository.save(link);
                });
    }

    /**
     * Отметить синхронизацию как failed.
     */
    @Transactional
    public Mono<KnowledgeIntegrationCollection> markAsFailed(UUID linkId, String error) {
        return integrationCollectionRepository.findById(linkId)
                .flatMap(link -> {
                    link.markAsFailed(error);
                    return integrationCollectionRepository.save(link);
                });
    }

    /**
     * Сохранить состояние синхронизации сущности.
     */
    @Transactional
    public Mono<IntegrationSyncState> saveSyncState(
            UUID integrationId,
            String entityType,
            String entityId,
            String entityHash,
            UUID localPageId,
            IntegrationSyncState.SyncAction action) {

        return syncStateRepository
                .findByIntegrationIdAndEntityTypeAndEntityId(integrationId, entityType, entityId)
                .flatMap(existing -> {
                    existing.updateSyncState(entityHash, localPageId, action);
                    return syncStateRepository.save(existing);
                })
                .switchIfEmpty(Mono.defer(() -> {
                    IntegrationSyncState newState = IntegrationSyncState.builder()
                            .integrationId(integrationId)
                            .entityType(entityType)
                            .entityId(entityId)
                            .entityHash(entityHash)
                            .localPageId(localPageId)
                            .syncAction(action)
                            .lastSyncedAt(OffsetDateTime.now())
                            .build();
                    return syncStateRepository.save(newState);
                }));
    }

    /**
     * Получить состояние синхронизации сущности.
     */
    @Transactional(readOnly = true)
    public Mono<IntegrationSyncState> getSyncState(UUID integrationId, String entityType, String entityId) {
        return syncStateRepository.findByIntegrationIdAndEntityTypeAndEntityId(integrationId, entityType, entityId);
    }

    /**
     * Проверить, изменился ли контент сущности.
     */
    @Transactional(readOnly = true)
    public Mono<Boolean> hasContentChanged(UUID integrationId, String entityType, String entityId, String newHash) {
        return getSyncState(integrationId, entityType, entityId)
                .map(state -> state.hasContentChanged(newHash))
                .defaultIfEmpty(true); // Если состояния нет - считаем, что изменился
    }

    /**
     * Получить локальную страницу, связанную с внешней сущностью.
     */
    @Transactional(readOnly = true)
    public Mono<KnowledgePage> getLocalPageForEntity(UUID integrationId, String entityType, String entityId) {
        return syncStateRepository
                .findByIntegrationIdAndEntityTypeAndEntityId(integrationId, entityType, entityId)
                .flatMap(state -> {
                    if (state.getLocalPageId() == null) {
                        return Mono.empty();
                    }
                    return pageRepository.findById(state.getLocalPageId());
                });
    }

    /**
     * Удалить источник интеграции из коллекции.
     */
    @Transactional
    public Mono<Void> removeIntegrationSource(UUID integrationId, String sourceIdentifier) {
        return integrationCollectionRepository
                .deleteByIntegrationIdAndSourceIdentifier(integrationId, sourceIdentifier)
                .doOnSuccess(v -> log.info("Removed integration source {} from integration {}",
                        sourceIdentifier, integrationId));
    }

    /**
     * Получить статистику по интеграции в коллекции.
     */
    @Transactional(readOnly = true)
    public Mono<IntegrationStats> getIntegrationStats(UUID collectionId) {
        return integrationCollectionRepository.findByCollectionId(collectionId)
                .collectList()
                .map(links -> {
                    long total = links.size();
                    long synced = links.stream()
                            .filter(l -> l.getSyncStatus() == KnowledgeIntegrationCollection.SyncStatus.SYNCED)
                            .count();
                    long failed = links.stream()
                            .filter(l -> l.getSyncStatus() == KnowledgeIntegrationCollection.SyncStatus.FAILED)
                            .count();
                    long pending = links.stream()
                            .filter(l -> l.getSyncStatus() == KnowledgeIntegrationCollection.SyncStatus.PENDING)
                            .count();

                    return new IntegrationStats(total, synced, failed, pending);
                });
    }

    /**
     * DTO для статистики интеграции.
     */
    public record IntegrationStats(
            long total,
            long synced,
            long failed,
            long pending
    ) {
    }
}
