package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.knowledge.domain.KnowledgeCollection;
import com.svedentsov.qa.knowledge.domain.KnowledgeFileCollection;
import com.svedentsov.qa.knowledge.domain.KnowledgeIntegrationCollection;
import com.svedentsov.qa.knowledge.domain.KnowledgePageCollection;
import com.svedentsov.qa.knowledge.dto.AddItemToCollectionRequest;
import com.svedentsov.qa.knowledge.dto.CreateCollectionRequest;
import com.svedentsov.qa.knowledge.dto.KnowledgeCollectionDto;
import com.svedentsov.qa.knowledge.repository.KnowledgeCollectionRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgeFileCollectionRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgeIntegrationCollectionRepository;
import com.svedentsov.qa.knowledge.repository.KnowledgePageCollectionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class KnowledgeCollectionService {

    private final KnowledgeCollectionRepository collectionRepository;
    private final KnowledgePageCollectionRepository pageCollectionRepository;
    private final KnowledgeFileCollectionRepository fileCollectionRepository;
    private final KnowledgeIntegrationCollectionRepository integrationCollectionRepository;

    public Flux<KnowledgeCollectionDto> getAllCollections() {
        return collectionRepository.findAllByOrderByNameAsc()
                .flatMap(this::enrichWithStats);
    }

    public Flux<KnowledgeCollectionDto> getActiveCollections() {
        return collectionRepository.findByStatusOrderByNameAsc("ACTIVE")
                .flatMap(this::enrichWithStats);
    }

    public Mono<KnowledgeCollectionDto> getCollection(UUID id) {
        return collectionRepository.findById(id)
                .flatMap(this::enrichWithStats);
    }

    @Transactional
    public Mono<KnowledgeCollectionDto> createCollection(CreateCollectionRequest request) {
        return getCurrentUsername()
                .flatMap(username -> {
                    KnowledgeCollection collection = KnowledgeCollection.builder()
                            .name(request.getName())
                            .description(request.getDescription())
                            .status("ACTIVE")
                            .createdBy(username)
                            .createdAt(OffsetDateTime.now())
                            .updatedAt(OffsetDateTime.now())
                            .build();
                    return collectionRepository.save(collection);
                })
                .flatMap(this::enrichWithStats);
    }

    /**
     * Создаёт коллекцию с автогенерированным названием вида "Новая коллекция N".
     * Номер N выбирается как минимальный свободный номер.
     */
    @Transactional
    public Mono<KnowledgeCollectionDto> createCollectionWithAutoName() {
        return getCurrentUsername()
                .flatMap(username ->
                        collectionRepository.findAllByOrderByNameAsc()
                                .map(KnowledgeCollection::getName)
                                .collectList()
                                .flatMap(existingNamesList -> {
                                    java.util.Set<String> existingNames = new java.util.HashSet<>(existingNamesList);
                                    // Находим минимальный свободный номер
                                    int index = 1;
                                    while (existingNames.contains("Новая коллекция " + index)) {
                                        index++;
                                    }
                                    String autoName = "Новая коллекция " + index;

                                    KnowledgeCollection collection = KnowledgeCollection.builder()
                                            .name(autoName)
                                            .status("ACTIVE")
                                            .createdBy(username)
                                            .createdAt(OffsetDateTime.now())
                                            .updatedAt(OffsetDateTime.now())
                                            .build();
                                    return collectionRepository.save(collection);
                                })
                )
                .flatMap(this::enrichWithStats);
    }

    @Transactional
    public Mono<KnowledgeCollectionDto> updateCollection(UUID id, CreateCollectionRequest request) {
        return collectionRepository.findById(id)
                .flatMap(collection -> {
                    collection.setName(request.getName());
                    collection.setDescription(request.getDescription());
                    collection.setUpdatedAt(OffsetDateTime.now());
                    return collectionRepository.save(collection);
                })
                .flatMap(this::enrichWithStats);
    }

    @Transactional
    public Mono<Void> deleteCollection(UUID id) {
        return pageCollectionRepository.deleteByCollectionId(id)
                .then(fileCollectionRepository.deleteByCollectionId(id))
                .then(integrationCollectionRepository.deleteByCollectionId(id))
                .then(collectionRepository.deleteById(id));
    }

    @Transactional
    public Mono<KnowledgeCollectionDto> archiveCollection(UUID id) {
        return collectionRepository.findById(id)
                .flatMap(collection -> {
                    collection.setStatus("ARCHIVED");
                    collection.setUpdatedAt(OffsetDateTime.now());
                    return collectionRepository.save(collection);
                })
                .flatMap(this::enrichWithStats);
    }

    @Transactional
    public Mono<KnowledgeCollectionDto> unarchiveCollection(UUID id) {
        return collectionRepository.findById(id)
                .flatMap(collection -> {
                    collection.setStatus("ACTIVE");
                    collection.setUpdatedAt(OffsetDateTime.now());
                    return collectionRepository.save(collection);
                })
                .flatMap(this::enrichWithStats);
    }

    @Transactional
    public Mono<Void> addItemToCollection(UUID collectionId, AddItemToCollectionRequest request) {
        return switch (request.getItemType()) {
            case PAGE -> pageCollectionRepository.findByPageIdAndCollectionId(request.getItemId(), collectionId)
                    .switchIfEmpty(Mono.defer(() -> {
                        KnowledgePageCollection link = KnowledgePageCollection.builder()
                                .id(UUID.randomUUID())
                                .pageId(request.getItemId())
                                .collectionId(collectionId)
                                .build();
                        return pageCollectionRepository.save(link);
                    }))
                    .then();
            case FILE -> fileCollectionRepository.findByFileIdAndCollectionId(request.getItemId(), collectionId)
                    .switchIfEmpty(Mono.defer(() -> {
                        KnowledgeFileCollection link = KnowledgeFileCollection.builder()
                                .id(UUID.randomUUID())
                                .fileId(request.getItemId())
                                .collectionId(collectionId)
                                .build();
                        return fileCollectionRepository.save(link);
                    }))
                    .then();
            case INTEGRATION_SOURCE -> {
                KnowledgeIntegrationCollection link = KnowledgeIntegrationCollection.builder()
                        .id(UUID.randomUUID())
                        .integrationId(request.getItemId())
                        .collectionId(collectionId)
                        .sourceIdentifier(request.getSourceIdentifier())
                        .externalUrl(request.getExternalUrl())
                        .syncStatus(KnowledgeIntegrationCollection.SyncStatus.PENDING)
                        .build();
                yield integrationCollectionRepository.save(link).then();
            }
        };
    }

    @Transactional
    public Mono<Void> removeItemFromCollection(UUID collectionId, UUID itemId, AddItemToCollectionRequest.ItemType itemType) {
        return switch (itemType) {
            case PAGE -> pageCollectionRepository.deleteByPageIdAndCollectionId(itemId, collectionId);
            case FILE -> fileCollectionRepository.deleteByFileIdAndCollectionId(itemId, collectionId);
            case INTEGRATION_SOURCE -> integrationCollectionRepository.deleteByIntegrationIdAndSourceIdentifier(
                    itemId, collectionId.toString()); // Используем collectionId как строковый идентификатор
        };
    }

    public Flux<UUID> getPageIdsByCollection(UUID collectionId) {
        return pageCollectionRepository.findByCollectionId(collectionId)
                .map(KnowledgePageCollection::getPageId);
    }

    public Flux<UUID> getFileIdsByCollection(UUID collectionId) {
        return fileCollectionRepository.findByCollectionId(collectionId)
                .map(KnowledgeFileCollection::getFileId);
    }

    public Mono<Boolean> isItemInCollection(UUID collectionId, UUID itemId, AddItemToCollectionRequest.ItemType itemType) {
        return switch (itemType) {
            case PAGE -> pageCollectionRepository.findByPageIdAndCollectionId(itemId, collectionId)
                    .map(existing -> true)
                    .defaultIfEmpty(false);
            case FILE -> fileCollectionRepository.findByFileIdAndCollectionId(itemId, collectionId)
                    .map(existing -> true)
                    .defaultIfEmpty(false);
            case INTEGRATION_SOURCE -> integrationCollectionRepository
                    .existsByIntegrationIdAndSourceIdentifier(itemId, collectionId.toString());
        };
    }

    private Mono<KnowledgeCollectionDto> enrichWithStats(KnowledgeCollection collection) {
        Mono<Long> pageCount = collectionRepository.countPagesByCollectionId(collection.getId());
        Mono<Long> fileCount = collectionRepository.countFilesByCollectionId(collection.getId());

        return Mono.zip(pageCount, fileCount)
                .map(tuple -> {
                    long totalItems = tuple.getT1() + tuple.getT2();
                    return KnowledgeCollectionDto.builder()
                            .id(collection.getId())
                            .name(collection.getName())
                            .description(collection.getDescription())
                            .status(collection.getStatus())
                            .createdBy(collection.getCreatedBy())
                            .createdAt(collection.getCreatedAt())
                            .updatedAt(collection.getUpdatedAt())
                            .totalItems(totalItems)
                            .indexedCount(0L) // TODO: implement indexed count
                            .build();
                });
    }

    private Mono<String> getCurrentUsername() {
        return Mono.just("system");
    }
}
