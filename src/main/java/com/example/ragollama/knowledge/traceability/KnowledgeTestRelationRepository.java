package com.example.ragollama.knowledge.traceability;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Repository для работы с связями между документами знаний и тест-кейсами
 */
@Repository
public interface KnowledgeTestRelationRepository extends ReactiveCrudRepository<KnowledgeTestRelation, UUID> {

    /**
     * Найти все связи для конкретного документа знаний
     */
    Flux<KnowledgeTestRelation> findByKnowledgePageId(UUID knowledgePageId);

    /**
     * Найти все связи для конкретного тест-кейса
     */
    Flux<KnowledgeTestRelation> findByTestCaseId(UUID testCaseId);

    /**
     * Найти конкретную связь
     */
    Mono<KnowledgeTestRelation> findByKnowledgePageIdAndTestCaseIdAndRelationType(
            UUID knowledgePageId, 
            UUID testCaseId, 
            String relationType
    );

    /**
     * Проверить существует ли связь
     */
    Mono<Boolean> existsByKnowledgePageIdAndTestCaseId(UUID knowledgePageId, UUID testCaseId);

    /**
     * Удалить связь между документом и тест-кейсом
     */
    Mono<Void> deleteByKnowledgePageIdAndTestCaseId(UUID knowledgePageId, UUID testCaseId);

    /**
     * Подсчитать количество связей для документа знаний
     */
    Mono<Long> countByKnowledgePageId(UUID knowledgePageId);

    /**
     * Найти связи, созданные AI
     */
    Flux<KnowledgeTestRelation> findByCreatedByAiTrue();

    /**
     * Найти все связи определенного типа
     */
    Flux<KnowledgeTestRelation> findByRelationType(String relationType);
}
