package com.example.ragollama.tms.agent.tools;

import com.example.ragollama.tms.domain.integration.entity.DocumentRegistry;
import com.example.ragollama.tms.domain.integration.entity.TraceabilityLink;
import com.example.ragollama.tms.domain.integration.repository.DocumentRegistryRepository;
import com.example.ragollama.tms.domain.integration.repository.TraceabilityLinkRepository;
import com.example.ragollama.web.domain.model.FileMetadata;
import com.example.ragollama.web.domain.repository.FileMetadataRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.file.Files;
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
                    log.warn("Не удалось загрузить некоторые файлы для тест-кейса {}{}: {}",
                            testCaseId, titleInfo, e.getMessage());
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
                .switchIfEmpty(Mono.fromRunnable(() ->
                        log.warn("Документ с ID {} не найден в document_registry", documentRegistryId)))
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
            // Для страниц базы знаний - используем сохранённый контент
            return Mono.just(createDocumentFromRegistry(doc));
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
                    .switchIfEmpty(Mono.fromRunnable(() ->
                            log.warn("Файл с ID {} не найден в file_metadata", fileId)))
                    .flatMap(this::readFileContent)
                    .map(content -> createDocument(doc, content));
        } catch (IllegalArgumentException e) {
            log.warn("Некорректный externalId для файла: {}", doc.getExternalId());
            return Mono.empty();
        }
    }

    /**
     * Читает содержимое файла с диска.
     */
    private Mono<String> readFileContent(FileMetadata file) {
        return Mono.fromCallable(() -> {
            try {
                return Files.readString(Path.of(file.getFilePath()));
            } catch (Exception e) {
                log.warn("Не удалось прочитать файл {}: {}", file.getFilePath(), e.getMessage());
                return null;
            }
        }).subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic());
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
        return new Document(content != null ? content : "", metadata);
    }
}
