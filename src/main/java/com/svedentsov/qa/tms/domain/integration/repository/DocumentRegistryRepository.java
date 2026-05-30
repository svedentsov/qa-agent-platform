package com.svedentsov.qa.tms.domain.integration.repository;

import com.svedentsov.qa.tms.domain.integration.entity.DocumentRegistry;
import com.svedentsov.qa.tms.domain.integration.entity.DocumentRegistry.DocumentStatus;
import com.svedentsov.qa.tms.domain.integration.entity.DocumentRegistry.DocumentType;
import com.svedentsov.qa.tms.domain.integration.entity.DocumentRegistry.SourceSystem;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Repository для работы с реестром документов.
 */
@Repository
public interface DocumentRegistryRepository extends R2dbcRepository<DocumentRegistry, UUID> {

    // === Поиск по внешнему ID ===

    /**
     * Найти документ по внешнему ID и системе-источнику
     */
    @Query("""
            SELECT * FROM document_registry 
            WHERE external_id = :externalId 
              AND source_system = :sourceSystem
            LIMIT 1
            """)
    Mono<DocumentRegistry> findByExternalIdAndSourceSystem(String externalId, SourceSystem sourceSystem);

    /**
     * Найти документ по внешнему ID
     */
    @Query("SELECT * FROM document_registry WHERE external_id = :externalId")
    Flux<DocumentRegistry> findByExternalId(String externalId);

    // === Поиск по типу ===

    /**
     * Найти все документы определённого типа
     */
    @Query("""
            SELECT * FROM document_registry 
            WHERE document_type = :documentType 
              AND status = 'ACTIVE'
            ORDER BY created_at DESC
            """)
    Flux<DocumentRegistry> findByType(DocumentType documentType);

    /**
     * Найти документы по типу и системе-источнику
     */
    @Query("""
            SELECT * FROM document_registry 
            WHERE document_type = :documentType 
              AND source_system = :sourceSystem
              AND status = 'ACTIVE'
            ORDER BY created_at DESC
            """)
    Flux<DocumentRegistry> findByTypeAndSourceSystem(DocumentType documentType, SourceSystem sourceSystem);

    // === Поиск по системе-источнику ===

    /**
     * Найти все документы из определённой системы
     */
    @Query("""
            SELECT * FROM document_registry 
            WHERE source_system = :sourceSystem 
              AND status = 'ACTIVE'
            ORDER BY created_at DESC
            """)
    Flux<DocumentRegistry> findBySourceSystem(SourceSystem sourceSystem);

    // === Поиск по статусу ===

    /**
     * Найти все документы с определённым статусом
     */
    @Query("""
            SELECT * FROM document_registry 
            WHERE status = :status
            ORDER BY created_at DESC
            """)
    Flux<DocumentRegistry> findByStatus(DocumentStatus status);

    // === Поиск по родительскому документу (версионирование) ===

    /**
     * Найти все версии документа
     */
    @Query("""
            SELECT * FROM document_registry 
            WHERE parent_id = :parentId
            ORDER BY version DESC
            """)
    Flux<DocumentRegistry> findVersions(UUID parentId);

    /**
     * Найти последнюю версию документа
     */
    @Query("""
            SELECT * FROM document_registry 
            WHERE parent_id = :parentId
            ORDER BY version DESC
            LIMIT 1
            """)
    Mono<DocumentRegistry> findLatestVersion(UUID parentId);

    // === Полнотекстовый поиск ===

    /**
     * Полнотекстовый поиск по названию и содержимому
     */
    @Query("""
            SELECT * FROM document_registry 
            WHERE to_tsvector('russian', title, coalesce(content, '')) @@ to_tsquery('russian', :query)
              AND status = 'ACTIVE'
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<DocumentRegistry> searchByText(String query, int limit);

    /**
     * Поиск по названию (ILIKE)
     */
    @Query("""
            SELECT * FROM document_registry 
            WHERE title ILIKE '%' || :title || '%'
              AND status = 'ACTIVE'
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<DocumentRegistry> findByTitleContaining(String title, int limit);

    // === Подсчёт ===

    /**
     * Подсчитать количество документов по типу
     */
    @Query("SELECT COUNT(*) FROM document_registry WHERE document_type = :documentType AND status = 'ACTIVE'")
    Mono<Long> countByType(DocumentType documentType);

    /**
     * Подсчитать количество документов по системе-источнику
     */
    @Query("SELECT COUNT(*) FROM document_registry WHERE source_system = :sourceSystem AND status = 'ACTIVE'")
    Mono<Long> countBySourceSystem(SourceSystem sourceSystem);

    // === Обновление статуса ===

    /**
     * Архивировать документ
     */
    @Query("UPDATE document_registry SET status = 'ARCHIVED', updated_at = NOW() WHERE id = :id")
    Mono<Integer> archiveDocument(UUID id);

    /**
     * Обновить название документа
     */
    @Query("UPDATE document_registry SET title = :title, updated_at = NOW() WHERE id = :id")
    Mono<Integer> updateTitle(UUID id, String title);

    /**
     * Пометить документ как устаревший
     */
    @Query("UPDATE document_registry SET status = 'DEPRECATED', updated_at = NOW() WHERE id = :id")
    Mono<Integer> deprecateDocument(UUID id);

    // === Связь с Knowledge Pages ===

    /**
     * Найти документ, связанный со страницей базы знаний
     */
    @Query("""
            SELECT dr.* FROM document_registry dr
            JOIN knowledge_pages kp ON kp.document_registry_id = dr.id
            WHERE kp.id = :knowledgePageId
            """)
    Mono<DocumentRegistry> findByKnowledgePageId(UUID knowledgePageId);

    // === Связь с Test Case Sources ===

    /**
     * Найти документы, импортированные как источники тест-кейсов
     */
    @Query("""
            SELECT DISTINCT dr.* FROM document_registry dr
            JOIN test_case_sources tcs ON tcs.knowledge_page_id::text = dr.external_id
            WHERE tcs.project_id = :projectId
              AND dr.source_system = 'KNOWLEDGE_BASE'
              AND dr.status = 'ACTIVE'
            ORDER BY dr.created_at DESC
            """)
    Flux<DocumentRegistry> findImportedByProject(UUID projectId);

    /**
     * Find all active documents for fallback candidate loading.
     */
    @Query("""
            SELECT * FROM document_registry
            WHERE status = 'ACTIVE'
            ORDER BY created_at DESC
            """)
    Flux<DocumentRegistry> findAllActive();
}
