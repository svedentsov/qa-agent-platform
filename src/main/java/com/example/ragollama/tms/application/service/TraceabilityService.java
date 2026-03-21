package com.example.ragollama.tms.application.service;

import com.example.ragollama.knowledge.repository.KnowledgePageRepository;
import com.example.ragollama.tms.domain.integration.entity.DocumentRegistry;
import com.example.ragollama.tms.domain.integration.entity.TraceabilityHistory;
import com.example.ragollama.tms.domain.integration.entity.TraceabilityLink;
import com.example.ragollama.tms.domain.integration.entity.TraceabilityLink.EntityType;
import com.example.ragollama.tms.domain.integration.entity.TraceabilityLink.LinkType;
import com.example.ragollama.tms.domain.integration.repository.DocumentRegistryRepository;
import com.example.ragollama.tms.domain.integration.repository.TraceabilityHistoryRepository;
import com.example.ragollama.tms.domain.integration.repository.TraceabilityLinkRepository;
import com.example.ragollama.web.domain.repository.FileMetadataRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для работы с отслеживанием связей между сущностями.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class TraceabilityService {

    private final TraceabilityLinkRepository linkRepository;
    private final DocumentRegistryRepository documentRepository;
    private final TraceabilityHistoryRepository historyRepository;
    private final FileMetadataRepository fileMetadataRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final ObjectMapper objectMapper;

    // === Создание связей ===

    /**
     * Создать новую связь между сущностями.
     * Идемпотентная операция: если связь уже существует, возвращает её.
     */
    @Transactional
    public Mono<TraceabilityLink> createLink(TraceabilityLink link) {
        return linkRepository.findActiveLink(
                link.getSourceEntityType(), link.getSourceEntityId(),
                link.getTargetEntityType(), link.getTargetEntityId(), link.getLinkType()
        ).flatMap(existingLink -> {
            log.debug("Link already exists between {}:{} and {}:{}",
                    link.getSourceEntityType(), link.getSourceEntityId(),
                    link.getTargetEntityType(), link.getTargetEntityId());
            return Mono.just(existingLink);
        }).switchIfEmpty(Mono.defer(() ->
                linkRepository.save(link)
                        .flatMap(saved -> recordHistory(saved, TraceabilityHistory.EventType.CREATED, null, null)
                                .thenReturn(saved))
        ));
    }

    /**
     * Создать связь между тест-кейсом и документом
     */
    @Transactional
    public Mono<TraceabilityLink> linkTestCaseToDocument(
            UUID testCaseId, UUID documentId, LinkType linkType, String createdBy) {
        TraceabilityLink link = TraceabilityLink.builder()
                .sourceEntityType(EntityType.TEST_CASE)
                .sourceEntityId(testCaseId)
                .targetEntityType(EntityType.DOCUMENT)
                .targetEntityId(documentId)
                .linkType(linkType)
                .isManual(true)
                .createdBy(createdBy)
                .validFrom(OffsetDateTime.now())
                .build();
        return createLink(link);
    }

    /**
     * Создать связь между тест-кейсом и страницей базы знаний
     */
    @Transactional
    public Mono<TraceabilityLink> linkTestCaseToKnowledgePage(
            UUID testCaseId, UUID knowledgePageId, LinkType linkType, String createdBy) {
        // Сначала находим или создаём документ в реестре
        return documentRepository.findByExternalIdAndSourceSystem(
                        knowledgePageId.toString(),
                        DocumentRegistry.SourceSystem.KNOWLEDGE_BASE
                )
                .flatMap(existingDoc -> {
                    // Если у документа "плохое" название (UUID), обновляем его
                    if (existingDoc.getTitle() != null &&
                            existingDoc.getTitle().matches("Knowledge Page: [0-9a-f-]{36}")) {
                        return updateDocumentTitleFromKnowledgePage(existingDoc, knowledgePageId);
                    }
                    return Mono.just(existingDoc);
                })
                .switchIfEmpty(createDocumentFromKnowledgePage(knowledgePageId, createdBy))
                .flatMap(document -> linkTestCaseToDocument(testCaseId, document.getId(), linkType, createdBy));
    }

    /**
     * Создать связь между тест-кейсом и загруженным файлом
     */
    @Transactional
    public Mono<TraceabilityLink> linkTestCaseToFile(
            UUID testCaseId, UUID fileId, LinkType linkType, String createdBy) {
        return documentRepository.findByExternalIdAndSourceSystem(
                        fileId.toString(),
                        DocumentRegistry.SourceSystem.FILE
                )
                .switchIfEmpty(createDocumentFromFile(fileId, createdBy))
                .flatMap(document -> linkTestCaseToDocument(testCaseId, document.getId(), linkType, createdBy));
    }

    /**
     * Массовое создание связей
     */
    @Transactional
    public Flux<TraceabilityLink> createLinksBatch(List<TraceabilityLink> links) {
        return Flux.fromIterable(links)
                .flatMap(this::createLink);
    }

    // === Поиск связей ===

    /**
     * Получить все исходящие связи для сущности
     */
    public Flux<TraceabilityLink> getOutgoingLinks(EntityType entityType, UUID entityId) {
        return linkRepository.findOutgoingLinks(entityType, entityId);
    }

    /**
     * Получить все входящие связи для сущности
     */
    public Flux<TraceabilityLink> getIncomingLinks(EntityType entityType, UUID entityId) {
        return linkRepository.findIncomingLinks(entityType, entityId);
    }

    /**
     * Получить все связи для сущности (входящие и исходящие)
     */
    public Flux<TraceabilityLink> getAllLinksForEntity(EntityType entityType, UUID entityId) {
        return linkRepository.findAllLinksForEntity(entityType, entityId);
    }

    /**
     * Получить связи для тест-кейса с информацией о документах
     */
    public Flux<TraceabilityLinkWithDocument> getTestCaseLinksWithDocuments(UUID testCaseId) {
        return linkRepository.findOutgoingLinks(EntityType.TEST_CASE, testCaseId)
                .flatMap(link -> {
                    if (link.getTargetEntityType() == EntityType.DOCUMENT) {
                        return documentRepository.findById(link.getTargetEntityId())
                                .map(doc -> new TraceabilityLinkWithDocument(link, doc))
                                .defaultIfEmpty(new TraceabilityLinkWithDocument(link, null));
                    }
                    return Mono.just(new TraceabilityLinkWithDocument(link, null));
                });
    }

    /**
     * Получить входящие связи для документа (какие тест-кейсы ссылаются)
     */
    public Flux<TraceabilityLinkWithTestCase> getDocumentIncomingLinks(UUID documentId) {
        return linkRepository.findIncomingLinks(EntityType.DOCUMENT, documentId)
                .flatMap(link -> {
                    if (link.getSourceEntityType() == EntityType.TEST_CASE) {
                        // Возвращаем только ID тест-кейса, название можно загрузить отдельно
                        return Mono.just(new TraceabilityLinkWithTestCase(link, link.getSourceEntityId(), null));
                    }
                    return Mono.empty();
                });
    }

    // === Удаление/деактивация связей ===

    /**
     * Деактивировать связь (мягкое удаление)
     */
    @Transactional
    public Mono<Void> deactivateLink(UUID linkId, String reason, String deactivatedBy) {
        return linkRepository.findById(linkId)
                .flatMap(link -> linkRepository.deactivateLink(linkId)
                        .flatMap(count -> {
                            if (count > 0) {
                                return recordHistory(link, TraceabilityHistory.EventType.DELETED, null,
                                        Map.of("reason", reason, "deactivatedBy", deactivatedBy));
                            }
                            return Mono.empty();
                        }))
                .then();
    }

    /**
     * Удалить все связи для сущности
     */
    @Transactional
    public Mono<Void> deactivateAllLinksForEntity(EntityType entityType, UUID entityId) {
        return linkRepository.deactivateAllOutgoingLinks(entityType, entityId)
                .then(linkRepository.deactivateAllIncomingLinks(entityType, entityId))
                .then();
    }

    // === История ===

    /**
     * Получить историю изменений для связи
     */
    public Flux<TraceabilityHistory> getLinkHistory(UUID linkId) {
        return historyRepository.findByLinkId(linkId);
    }

    /**
     * Получить последние изменения связей
     */
    public Flux<TraceabilityHistory> getRecentHistory(int limit) {
        return historyRepository.findRecent(limit);
    }

    // === Аналитика ===

    /**
     * Подсчитать количество связей для сущности
     */
    public Mono<LinkCount> countLinks(EntityType entityType, UUID entityId) {
        Mono<Long> outgoing = linkRepository.countOutgoingLinks(entityType, entityId);
        Mono<Long> incoming = linkRepository.countIncomingLinks(entityType, entityId);
        return Mono.zip(outgoing, incoming)
                .map(tuple -> new LinkCount(tuple.getT1(), tuple.getT2()));
    }

    /**
     * Получить связи для проекта
     */
    public Flux<TraceabilityLink> getProjectLinks(UUID projectId) {
        return linkRepository.findTestCaseLinksByProject(projectId);
    }

    // === Вспомогательные методы ===

    private Mono<DocumentRegistry> createDocumentFromKnowledgePage(UUID knowledgePageId, String createdBy) {
        // Получаем страницу из базы знаний, чтобы использовать её название
        return knowledgePageRepository.findById(knowledgePageId)
                .map(knowledgePage -> {
                    // Используем title, если он не пустой; иначе пытаемся извлечь из content
                    String title = knowledgePage.getTitle();
                    if (title == null || title.isBlank()) {
                        // Пытаемся извлечь заголовок из начала content (первая строка или первые 50 символов)
                        String content = knowledgePage.getContent();
                        if (content != null && !content.isBlank()) {
                            // Ищем первую непустую строку как заголовок
                            title = content.lines()
                                    .filter(line -> !line.isBlank())
                                    .findFirst()
                                    .map(line -> line.length() > 100 ? line.substring(0, 100) + "..." : line)
                                    .orElse("Knowledge Page: " + knowledgePageId);
                        } else {
                            title = "Knowledge Page: " + knowledgePageId;
                        }
                    }
                    final String finalTitle = title;
                    return DocumentRegistry.builder()
                            .externalId(knowledgePageId.toString())
                            .documentType(DocumentRegistry.DocumentType.REQUIREMENT)
                            .title(finalTitle)
                            .sourceSystem(DocumentRegistry.SourceSystem.KNOWLEDGE_BASE)
                            .createdBy(createdBy)
                            .build();
                })
                .defaultIfEmpty(DocumentRegistry.builder()
                        .externalId(knowledgePageId.toString())
                        .documentType(DocumentRegistry.DocumentType.REQUIREMENT)
                        .title("Knowledge Page: " + knowledgePageId)
                        .sourceSystem(DocumentRegistry.SourceSystem.KNOWLEDGE_BASE)
                        .createdBy(createdBy)
                        .build())
                .flatMap(documentRepository::save);
    }

    private Mono<DocumentRegistry> createDocumentFromFile(UUID fileId, String createdBy) {
        return fileMetadataRepository.findById(fileId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("File not found: " + fileId)))
                .map(file -> DocumentRegistry.builder()
                        .externalId(fileId.toString())
                        .documentType(DocumentRegistry.DocumentType.FILE)
                        .title(file.getFileName())
                        .sourceSystem(DocumentRegistry.SourceSystem.FILE)
                        .createdBy(createdBy)
                        .build())
                .flatMap(documentRepository::save);
    }

    /**
     * Обновить название документа из страницы базы знаний
     */
    private Mono<DocumentRegistry> updateDocumentTitleFromKnowledgePage(
            DocumentRegistry existingDoc, UUID knowledgePageId) {
        return knowledgePageRepository.findById(knowledgePageId)
                .flatMap(knowledgePage -> {
                    String title = knowledgePage.getTitle();
                    if (title == null || title.isBlank()) {
                        String content = knowledgePage.getContent();
                        if (content != null && !content.isBlank()) {
                            title = content.lines()
                                    .filter(line -> !line.isBlank())
                                    .findFirst()
                                    .map(line -> line.length() > 100 ? line.substring(0, 100) + "..." : line)
                                    .orElse(null);
                        }
                    }
                    if (title != null && !title.isBlank()) {
                        existingDoc.setTitle(title);
                        return documentRepository.updateTitle(existingDoc.getId(), title)
                                .thenReturn(existingDoc);
                    }
                    return Mono.just(existingDoc);
                })
                .switchIfEmpty(Mono.just(existingDoc))
                .onErrorResume(e -> {
                    log.warn("Failed to update document title for knowledge page {}: {}", knowledgePageId, e.getMessage());
                    return Mono.just(existingDoc);
                });
    }

    private Mono<TraceabilityHistory> recordHistory(
            TraceabilityLink link,
            TraceabilityHistory.EventType eventType,
            Object oldValues,
            Object newValues) {
        try {
            TraceabilityHistory history = TraceabilityHistory.builder()
                    .linkId(link.getId())
                    .eventType(eventType)
                    .oldValues(oldValues != null ? Json.of(objectMapper.writeValueAsString(oldValues)) : null)
                    .newValues(newValues != null ? Json.of(objectMapper.writeValueAsString(newValues)) : null)
                    .changeSource(TraceabilityHistory.ChangeSource.MANUAL)
                    .changedBy(link.getCreatedBy())
                    .build();
            return historyRepository.save(history);
        } catch (Exception e) {
            log.error("Failed to record traceability history", e);
            return Mono.empty();
        }
    }

    // === DTO классы ===

    /**
     * Связь с информацией о документе
     */
    public record TraceabilityLinkWithDocument(TraceabilityLink link, DocumentRegistry document) {
    }

    /**
     * Связь с информацией о тест-кейсе
     */
    public record TraceabilityLinkWithTestCase(TraceabilityLink link, UUID testCaseId, String testCaseTitle) {
    }

    /**
     * Количество связей
     */
    public record LinkCount(long outgoing, long incoming) {
        public long total() {
            return outgoing + incoming;
        }
    }
}
