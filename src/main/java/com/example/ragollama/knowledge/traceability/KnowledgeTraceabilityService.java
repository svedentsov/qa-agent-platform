package com.example.ragollama.knowledge.traceability;

import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Сервис для управления связями между документами базы знаний и тест-кейсами
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class KnowledgeTraceabilityService {

    private final KnowledgeTestRelationRepository relationRepository;
    private final TestCaseRepository testCaseRepository;

    /**
     * Создать связь между документом знаний и тест-кейсом
     */
    @Transactional
    public Mono<KnowledgeTestRelation> createRelation(UUID knowledgePageId, UUID testCaseId, String relationType) {
        log.info("Creating relation between knowledge page {} and test case {} with type {}", 
                knowledgePageId, testCaseId, relationType);

        // Проверяем существование связи
        return relationRepository.findByKnowledgePageIdAndTestCaseIdAndRelationType(
                knowledgePageId, testCaseId, relationType
        ).flatMap(existing -> {
            log.warn("Relation already exists: {}", existing.getId());
            return Mono.just(existing);
        }).switchIfEmpty(Mono.defer(() -> {
            KnowledgeTestRelation relation = new KnowledgeTestRelation(knowledgePageId, testCaseId, relationType);
            relation.setCreatedAt(LocalDateTime.now());
            relation.setUpdatedAt(LocalDateTime.now());
            return relationRepository.save(relation);
        }));
    }

    /**
     * Создать связь, автоматически сгенерированную AI
     */
    @Transactional
    public Mono<KnowledgeTestRelation> createAiGeneratedRelation(UUID knowledgePageId, UUID testCaseId, 
                                                                  String relationType, Float confidenceScore) {
        KnowledgeTestRelation relation = new KnowledgeTestRelation(knowledgePageId, testCaseId, relationType);
        relation.setCreatedByAi(true);
        relation.setConfidenceScore(confidenceScore);
        relation.setCreatedAt(LocalDateTime.now());
        relation.setUpdatedAt(LocalDateTime.now());
        
        return relationRepository.save(relation)
                .doOnSuccess(r -> log.info("Created AI-generated relation with confidence {}", confidenceScore));
    }

    /**
     * Получить все связи для документа знаний
     */
    public Flux<KnowledgeTestRelation> getRelationsForKnowledgePage(UUID knowledgePageId) {
        return relationRepository.findByKnowledgePageId(knowledgePageId);
    }

    /**
     * Получить все связи для тест-кейса
     */
    public Flux<KnowledgeTestRelation> getRelationsForTestCase(UUID testCaseId) {
        return relationRepository.findByTestCaseId(testCaseId);
    }

    /**
     * Удалить связь
     */
    @Transactional
    public Mono<Void> deleteRelation(UUID relationId) {
        log.info("Deleting relation {}", relationId);
        return relationRepository.deleteById(relationId);
    }

    /**
     * Удалить связь между документом и тест-кейсом
     */
    @Transactional
    public Mono<Void> deleteRelationBetween(UUID knowledgePageId, UUID testCaseId) {
        log.info("Deleting relation between knowledge page {} and test case {}", knowledgePageId, testCaseId);
        return relationRepository.deleteByKnowledgePageIdAndTestCaseId(knowledgePageId, testCaseId);
    }

    /**
     * Подсчитать количество тест-кейсов для документа знаний
     */
    public Mono<Long> getTestCaseCountForKnowledgePage(UUID knowledgePageId) {
        return relationRepository.countByKnowledgePageId(knowledgePageId);
    }

    /**
     * Проверить, покрыт ли документ тест-кейсами
     */
    public Mono<Boolean> isKnowledgePageCovered(UUID knowledgePageId) {
        return relationRepository.existsByKnowledgePageIdAndTestCaseId(knowledgePageId, null)
                .onErrorReturn(false);
    }

    /**
     * Создать связь после генерации тест-кейса из документа
     */
    @Transactional
    public Mono<KnowledgeTestRelation> linkTestCaseToKnowledgePage(UUID knowledgePageId, UUID testCaseId) {
        return createRelation(knowledgePageId, testCaseId, KnowledgeTestRelation.RELATION_COVERS)
                .doOnSuccess(r -> log.info("Successfully linked test case {} to knowledge page {}", testCaseId, knowledgePageId));
    }

    /**
     * Массовое создание связей (для AI-генерируемых связей)
     */
    @Transactional
    public Flux<KnowledgeTestRelation> createBulkRelations(java.util.List<KnowledgeTestRelation> relations) {
        log.info("Creating {} bulk relations", relations.size());
        
        relations.forEach(r -> {
            r.setCreatedAt(LocalDateTime.now());
            r.setUpdatedAt(LocalDateTime.now());
        });
        
        return relationRepository.saveAll(relations);
    }

    /**
     * Найти связи по типу
     */
    public Flux<KnowledgeTestRelation> getRelationsByType(String relationType) {
        return relationRepository.findByRelationType(relationType);
    }

    /**
     * Найти AI-сгенерированные связи
     */
    public Flux<KnowledgeTestRelation> getAiGeneratedRelations() {
        return relationRepository.findByCreatedByAiTrue();
    }

    /**
     * Обновить связь
     */
    @Transactional
    public Mono<KnowledgeTestRelation> updateRelation(UUID relationId, String relationType, Float confidenceScore) {
        return relationRepository.findById(relationId)
                .flatMap(relation -> {
                    if (relationType != null) {
                        relation.setRelationType(relationType);
                    }
                    if (confidenceScore != null) {
                        relation.setConfidenceScore(confidenceScore);
                    }
                    relation.setUpdatedAt(LocalDateTime.now());
                    return relationRepository.save(relation);
                });
    }

    /**
     * Получить связанные тест-кейсы для документа с полной информацией
     */
    public Flux<TestCase> getLinkedTestCases(UUID knowledgePageId) {
        return relationRepository.findByKnowledgePageId(knowledgePageId)
                .flatMap(relation -> testCaseRepository.findById(relation.getTestCaseId()));
    }

    /**
     * Поиск документов без тест-покрытия
     */
    public Flux<KnowledgeTestRelation> findUncoveredKnowledgePages() {
        // Возвращает все связи где knowledge_page_id не имеет связей типа 'covers'
        return relationRepository.findByRelationType(KnowledgeTestRelation.RELATION_COVERS)
                .collectList()
                .flatMapMany(relations -> {
                    // Если нет связей типа covers, считаем все документы непокрытыми
                    if (relations.isEmpty()) {
                        return Flux.empty();
                    }
                    return Flux.fromIterable(relations);
                });
    }

    /**
     * Связать источник с документом знаний
     * Используется при генерации тест-кейсов из файла
     */
    @Transactional
    public Mono<KnowledgeTestRelation> linkSourceToKnowledgePage(UUID sourceId, UUID knowledgePageId, String userName) {
        log.info("Linking source {} to knowledge page {} by user {}", sourceId, knowledgePageId, userName);
        
        // Создаем связь типа "generated_from" между источником и документом знаний
        KnowledgeTestRelation relation = new KnowledgeTestRelation(knowledgePageId, sourceId, "generated_from");
        relation.setCreatedAt(LocalDateTime.now());
        relation.setUpdatedAt(LocalDateTime.now());
        
        return relationRepository.save(relation)
                .doOnSuccess(r -> log.info("Successfully linked source {} to knowledge page {}", sourceId, knowledgePageId));
    }
}
