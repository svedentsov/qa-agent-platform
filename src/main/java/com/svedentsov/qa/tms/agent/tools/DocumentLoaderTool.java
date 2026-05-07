package com.svedentsov.qa.tms.agent.tools;

import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.tms.domain.integration.entity.DocumentRegistry;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink;
import com.svedentsov.qa.tms.domain.integration.repository.DocumentRegistryRepository;
import com.svedentsov.qa.tms.domain.integration.repository.TraceabilityLinkRepository;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tool для загрузки документов, связанных с тест-кейсами.
 * <p>
 * Выделен из TestCaseEnrichmentSkill для:
 * - Переиспользования в других Skills/агентах
 * - Упрощения тестирования
 * - Разделения ответственностей
 * <p>
 * Загружает документы через цепочку:
 * TestCase → TraceabilityLink → DocumentRegistry → FileMetadata/Content
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentLoaderTool implements AgentTool<UUID, List<Document>> {

    public static final String NAME = "document-loader";

    private final TraceabilityLinkRepository traceabilityLinkRepository;
    private final DocumentRegistryRepository documentRegistryRepository;
    private final FileMetadataRepository fileMetadataRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final ContentExtractionService contentExtractionService;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Загружает документы, связанные с тест-кейсом через TraceabilityLink";
    }

    /**
     * Загружает все документы, связанные с указанным тест-кейсом.
     *
     * @param testCaseId ID тест-кейса
     * @return Mono со списком документов
     */
    @Override
    public Mono<List<Document>> execute(UUID testCaseId) {
        return loadLinkedDocuments(testCaseId, null).collectList();
    }

    /**
     * Загружает все документы, связанные с указанным тест-кейсом.
     *
     * @param testCaseId    ID тест-кейса
     * @param testCaseTitle название тест-кейса (для логирования, может быть null)
     * @return Mono со списком документов
     */
    public Mono<List<Document>> execute(UUID testCaseId, String testCaseTitle) {
        return loadLinkedDocuments(testCaseId, testCaseTitle).collectList();
    }

    /**
     * Загружает все документы, связанные с тест-кейсом через TraceabilityLink.
     *
     * @param testCaseId ID тест-кейса
     * @return Flux с документами
     */
    public Flux<Document> loadLinkedDocuments(UUID testCaseId) {
        return loadLinkedDocuments(testCaseId, null);
    }

    /**
     * Загружает все документы, связанные с тест-кейсом через TraceabilityLink.
     *
     * @param testCaseId    ID тест-кейса
     * @param testCaseTitle название тест-кейса (для логирования, может быть null)
     * @return Flux с документами
     */
    public Flux<Document> loadLinkedDocuments(UUID testCaseId, String testCaseTitle) {
        String titleInfo = testCaseTitle != null ? " ('" + testCaseTitle + "')" : "";
        log.debug("Загрузка документов для тест-кейса: {}{}", testCaseId, titleInfo);

        return traceabilityLinkRepository
                .findOutgoingLinks(TraceabilityLink.EntityType.TEST_CASE, testCaseId)
                .filter(link -> link.getTargetEntityType() == TraceabilityLink.EntityType.DOCUMENT)
                .flatMap(link -> loadDocumentContent(link.getTargetEntityId()))
                .doOnNext(doc -> log.debug("Загружен документ: {}{}", doc.getMetadata().get("file_name"), titleInfo))
                .onErrorResume(e -> {
                    log.warn("Не удалось загрузить некоторые файлы для тест-кейса {}{}: {}", testCaseId, titleInfo, e.getMessage());
                    return Flux.empty();
                });
    }

    /**
     * Загружает содержимое документа по ID из DocumentRegistry.
     *
     * @param documentRegistryId ID записи в DocumentRegistry
     * @return Mono с Document
     */
    public Mono<Document> loadDocumentContent(UUID documentRegistryId) {
        return documentRegistryRepository.findById(documentRegistryId)
                .switchIfEmpty(Mono.defer(() -> {
                    log.warn("Документ с ID {} не найден в document_registry", documentRegistryId);
                    return Mono.empty();
                }))
                .flatMap(this::resolveDocumentContent);
    }

    /**
     * Загружает документы по списку ID.
     *
     * @param documentIds список ID документов
     * @return Flux с документами
     */
    public Flux<Document> loadDocumentsByIds(Iterable<UUID> documentIds) {
        return Flux.fromIterable(documentIds)
                .flatMap(this::loadDocumentContent);
    }

    // ==================== Internal Methods ====================

    /**
     * Разрешает контент документа в зависимости от источника.
     */
    private Mono<Document> resolveDocumentContent(DocumentRegistry doc) {
        if (doc.getSourceSystem() == DocumentRegistry.SourceSystem.FILE) {
            // Для загруженных файлов - читаем содержимое через FileMetadata
            return loadFileContent(doc);
        } else if (doc.getSourceSystem() == DocumentRegistry.SourceSystem.KNOWLEDGE_BASE) {
            return loadKnowledgePageContent(doc);
        } else {
            // Для других источников - используем сохранённый контент если есть
            if (doc.getContent() != null && !doc.getContent().isBlank()) {
                return Mono.just(createDocumentFromRegistry(doc));
            }
            log.debug("Документ {} не имеет контента", doc.getId());
            return Mono.empty();
        }
    }

    /**
     * Загружает содержимое файла через FileMetadata.
     */
    private Mono<Document> loadFileContent(DocumentRegistry doc) {
        try {
            UUID fileId = UUID.fromString(doc.getExternalId());
            return fileMetadataRepository.findById(fileId)
                    .switchIfEmpty(Mono.defer(() -> {
                        log.warn("Файл с ID {} не найден в file_metadata", fileId);
                        return Mono.empty();
                    }))
                    .flatMap(file -> loadExtractedFileContent(fileId, file))
                    .map(content -> createDocument(doc, content));
        } catch (IllegalArgumentException e) {
            log.warn("Некорректный externalId для файла: {}", doc.getExternalId());
            return Mono.empty();
        }
    }

    /**
     * Загружает уже извлечённый текст файла или извлекает его из оригинального файла.
     */
    private Mono<String> loadExtractedFileContent(UUID fileId, FileMetadata file) {
        return knowledgePageRepository.findBySourceFileId(fileId)
                .map(KnowledgePage::getContent)
                .filter(this::hasText)
                .switchIfEmpty(extractFileContent(file));
    }

    private Mono<String> extractFileContent(FileMetadata file) {
        return Mono.fromCallable(() -> contentExtractionService.extractContent(
                        Path.of(file.getFilePath()),
                        file.getMimeType()
                ))
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> {
                    log.warn("Не удалось извлечь содержимое файла {}: {}", file.getFilePath(), e.getMessage());
                    return Mono.just("");
                });
    }

    private Mono<Document> loadKnowledgePageContent(DocumentRegistry doc) {
        try {
            UUID knowledgePageId = UUID.fromString(doc.getExternalId());
            return knowledgePageRepository.findById(knowledgePageId)
                    .map(KnowledgePage::getContent)
                    .filter(this::hasText)
                    .switchIfEmpty(Mono.justOrEmpty(doc.getContent()).filter(this::hasText))
                    .defaultIfEmpty("")
                    .map(content -> createDocument(doc, content));
        } catch (IllegalArgumentException e) {
            log.warn("Некорректный externalId для страницы базы знаний: {}", doc.getExternalId());
            return Mono.just(createDocumentFromRegistry(doc));
        }
    }

    /**
     * Создаёт Document из DocumentRegistry с сохранённым контентом.
     */
    private Document createDocumentFromRegistry(DocumentRegistry doc) {
        return createDocument(doc, doc.getContent());
    }

    /**
     * Создаёт Document с метаданными.
     */
    private Document createDocument(DocumentRegistry doc, String content) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("source", doc.getTitle());
        metadata.put("file_name", doc.getTitle());
        metadata.put("document_id", doc.getId().toString());
        metadata.put("external_id", doc.getExternalId());
        metadata.put("source_system", doc.getSourceSystem().name());
        metadata.put("document_type", doc.getDocumentType().name());
        metadata.put("chunkId", "doc-" + doc.getId());
        metadata.put("doc_type", "linked_document");
        metadata.put("content_length", content != null ? content.length() : 0);
        return new Document(content != null ? content : "", metadata);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
