package com.example.ragollama.tms.application.service;

import com.example.ragollama.tms.domain.integration.entity.DocumentRegistry;
import com.example.ragollama.tms.domain.integration.entity.DocumentRegistry.DocumentStatus;
import com.example.ragollama.tms.domain.integration.entity.DocumentRegistry.DocumentType;
import com.example.ragollama.tms.domain.integration.entity.DocumentRegistry.SourceSystem;
import com.example.ragollama.tms.domain.integration.repository.DocumentRegistryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Сервис для работы с реестром документов.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class DocumentRegistryService {

    private final DocumentRegistryRepository repository;

    // === CRUD операции ===

    /**
     * Создать новый документ в реестре
     */
    @Transactional
    public Mono<DocumentRegistry> createDocument(DocumentRegistry document) {
        return repository.save(document);
    }

    /**
     * Создать документ из внешнего источника
     */
    @Transactional
    public Mono<DocumentRegistry> createFromExternalSource(
            String externalId,
            DocumentType documentType,
            String title,
            String content,
            SourceSystem sourceSystem,
            String sourceUrl,
            String createdBy) {
        DocumentRegistry document = DocumentRegistry.builder()
                .externalId(externalId)
                .documentType(documentType)
                .title(title)
                .content(content)
                .sourceSystem(sourceSystem)
                .sourceUrl(sourceUrl)
                .createdBy(createdBy)
                .status(DocumentStatus.ACTIVE)
                .build();
        return repository.save(document);
    }

    /**
     * Обновить документ
     */
    @Transactional
    public Mono<DocumentRegistry> updateDocument(UUID id, DocumentRegistry updates) {
        return repository.findById(id)
                .map(existing -> {
                    if (updates.getTitle() != null) {
                        existing.setTitle(updates.getTitle());
                    }
                    if (updates.getContent() != null) {
                        existing.setContent(updates.getContent());
                    }
                    if (updates.getMetadata() != null) {
                        existing.setMetadata(updates.getMetadata());
                    }
                    if (updates.getTags() != null) {
                        existing.setTags(updates.getTags());
                    }
                    return existing;
                })
                .flatMap(repository::save);
    }

    /**
     * Удалить документ (архивировать)
     */
    @Transactional
    public Mono<Void> archiveDocument(UUID id) {
        return repository.archiveDocument(id).then();
    }

    // === Поиск ===

    /**
     * Получить документ по ID
     */
    public Mono<DocumentRegistry> getById(UUID id) {
        return repository.findById(id);
    }

    /**
     * Получить документ по внешнему ID
     */
    public Mono<DocumentRegistry> getByExternalId(String externalId, SourceSystem sourceSystem) {
        return repository.findByExternalIdAndSourceSystem(externalId, sourceSystem);
    }

    /**
     * Найти или создать документ для страницы базы знаний
     */
    @Transactional
    public Mono<DocumentRegistry> findOrCreateForKnowledgePage(
            UUID knowledgePageId,
            String title,
            String content,
            String createdBy) {
        return repository.findByExternalIdAndSourceSystem(
                        knowledgePageId.toString(),
                        SourceSystem.KNOWLEDGE_BASE
                )
                .switchIfEmpty(createFromExternalSource(
                        knowledgePageId.toString(),
                        DocumentType.REQUIREMENT,
                        title,
                        content,
                        SourceSystem.KNOWLEDGE_BASE,
                        null,
                        createdBy
                ));
    }

    /**
     * Получить все документы по типу
     */
    public Flux<DocumentRegistry> getByType(DocumentType documentType) {
        return repository.findByType(documentType);
    }

    /**
     * Получить все документы по системе-источнику
     */
    public Flux<DocumentRegistry> getBySourceSystem(SourceSystem sourceSystem) {
        return repository.findBySourceSystem(sourceSystem);
    }

    /**
     * Получить документы, импортированные в проект
     */
    public Flux<DocumentRegistry> getImportedByProject(UUID projectId) {
        return repository.findImportedByProject(projectId);
    }

    // === Поиск ===

    /**
     * Полнотекстовый поиск документов
     */
    public Flux<DocumentRegistry> searchDocuments(String query, int limit) {
        return repository.searchByText(query, limit);
    }

    /**
     * Поиск по названию
     */
    public Flux<DocumentRegistry> searchByTitle(String title, int limit) {
        return repository.findByTitleContaining(title, limit);
    }

    // === Версионирование ===

    /**
     * Создать новую версию документа
     */
    @Transactional
    public Mono<DocumentRegistry> createVersion(UUID parentId, String title, String content, String createdBy) {
        return repository.findById(parentId)
                .flatMap(parent -> {
                    // Находим последнюю версию
                    return repository.findLatestVersion(parentId)
                            .defaultIfEmpty(parent)
                            .flatMap(latest -> {
                                int newVersion = latest.getVersion() + 1;
                                DocumentRegistry newDoc = DocumentRegistry.builder()
                                        .externalId(parent.getExternalId())
                                        .documentType(parent.getDocumentType())
                                        .title(title != null ? title : parent.getTitle())
                                        .content(content != null ? content : parent.getContent())
                                        .sourceSystem(parent.getSourceSystem())
                                        .sourceUrl(parent.getSourceUrl())
                                        .parentId(parentId)
                                        .version(newVersion)
                                        .createdBy(createdBy)
                                        .status(DocumentStatus.ACTIVE)
                                        .build();
                                return repository.save(newDoc);
                            });
                });
    }

    /**
     * Получить историю версий документа
     */
    public Flux<DocumentRegistry> getVersionHistory(UUID documentId) {
        return repository.findVersions(documentId);
    }

    // === Статусы ===

    /**
     * Архивировать документ
     */
    @Transactional
    public Mono<Void> setArchived(UUID id) {
        return repository.archiveDocument(id).then();
    }

    /**
     * Пометить документ как устаревший
     */
    @Transactional
    public Mono<Void> setDeprecated(UUID id) {
        return repository.deprecateDocument(id).then();
    }

    // === Статистика ===

    /**
     * Подсчитать количество документов по типу
     */
    public Mono<Long> countByType(DocumentType documentType) {
        return repository.countByType(documentType);
    }

    /**
     * Подсчитать количество документов по системе-источнику
     */
    public Mono<Long> countBySourceSystem(SourceSystem sourceSystem) {
        return repository.countBySourceSystem(sourceSystem);
    }
}