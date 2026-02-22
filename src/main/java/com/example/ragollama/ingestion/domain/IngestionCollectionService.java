package com.example.ragollama.ingestion.domain;

import com.example.ragollama.knowledge.domain.KnowledgePage;
import com.example.ragollama.knowledge.dto.AddItemToCollectionRequest;
import com.example.ragollama.knowledge.service.KnowledgeCollectionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Сервис для интеграции управления источниками с коллекциями базы знаний.
 * Позволяет автоматически привязывать обработанные документы к коллекциям.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IngestionCollectionService {

    private final KnowledgeCollectionService collectionService;

    /**
     * Добавить страницу базы знаний в коллекцию.
     * Используется после обработки DocumentJob.
     *
     * @param collectionId ID коллекции
     * @param pageId       ID страницы
     * @return Mono<Void>
     */
    public Mono<Void> addPageToCollection(UUID collectionId, UUID pageId) {
        AddItemToCollectionRequest request = new AddItemToCollectionRequest();
        request.setItemId(pageId);
        request.setItemType(AddItemToCollectionRequest.ItemType.PAGE);

        return collectionService.addItemToCollection(collectionId, request)
                .doOnSuccess(v -> log.info("Page {} added to collection {}", pageId, collectionId))
                .doOnError(e -> log.error("Failed to add page {} to collection {}: {}",
                        pageId, collectionId, e.getMessage()));
    }

    /**
     * Добавить страницу в коллекцию на основе метаданных DocumentJob.
     * Извлекает targetCollectionId из метаданных job.
     *
     * @param job    DocumentJob с метаданными
     * @param pageId ID созданной страницы
     * @return Mono<Void>
     */
    public Mono<Void> addPageToCollectionFromJob(com.example.ragollama.ingestion.domain.model.DocumentJob job, UUID pageId) {
        if (job.getMetadata() == null) {
            return Mono.empty();
        }

        Object collectionIdObj = job.getMetadata().get("targetCollectionId");
        if (collectionIdObj == null) {
            return Mono.empty();
        }

        try {
            UUID collectionId = UUID.fromString(collectionIdObj.toString());
            return addPageToCollection(collectionId, pageId);
        } catch (IllegalArgumentException e) {
            log.warn("Invalid targetCollectionId in job metadata: {}", collectionIdObj);
            return Mono.empty();
        }
    }

    /**
     * Проверить, указана ли целевая коллекция в метаданных job.
     *
     * @param job DocumentJob
     * @return true если коллекция указана
     */
    public boolean hasTargetCollection(com.example.ragollama.ingestion.domain.model.DocumentJob job) {
        if (job.getMetadata() == null) {
            return false;
        }
        return job.getMetadata().containsKey("targetCollectionId");
    }

    /**
     * Получить ID целевой коллекции из метаданных job.
     *
     * @param job DocumentJob
     * @return UUID коллекции или null
     */
    public UUID getTargetCollectionId(com.example.ragollama.ingestion.domain.model.DocumentJob job) {
        if (job.getMetadata() == null) {
            return null;
        }

        Object collectionIdObj = job.getMetadata().get("targetCollectionId");
        if (collectionIdObj == null) {
            return null;
        }

        try {
            return UUID.fromString(collectionIdObj.toString());
        } catch (IllegalArgumentException e) {
            log.warn("Invalid targetCollectionId in job metadata: {}", collectionIdObj);
            return null;
        }
    }
}
