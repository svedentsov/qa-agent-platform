package com.svedentsov.qa.tms.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.tms.domain.integration.entity.DocumentRegistry;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import com.svedentsov.qa.tms.agent.skills.DocumentLinkConfidenceSkill;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityHistory;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink.EntityType;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink.LinkType;
import com.svedentsov.qa.tms.domain.integration.repository.DocumentRegistryRepository;
import com.svedentsov.qa.tms.domain.integration.repository.TraceabilityHistoryRepository;
import com.svedentsov.qa.tms.domain.integration.repository.TraceabilityLinkRepository;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.HashMap;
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
    private final TestCaseRepository testCaseRepository;
    private final DocumentLinkConfidenceSkill confidenceSkill;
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
        return Mono.zip(
                        requireTestCase(testCaseId),
                        documentRepository.findById(documentId)
                                .switchIfEmpty(Mono.error(new NotFoundException(
                                        "Документ отслеживания не найден: " + documentId))))
                .flatMap(ignored -> {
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
                });
    }

    /**
     * Создать связь между тест-кейсом и страницей базы знаний
     */
    @Transactional
    public Mono<TraceabilityLink> linkTestCaseToKnowledgePage(
            UUID testCaseId, UUID knowledgePageId, LinkType linkType, String createdBy) {
        return Mono.zip(requireTestCase(testCaseId), requireKnowledgePage(knowledgePageId))
                .flatMap(tuple -> documentRepository.findByExternalIdAndSourceSystem(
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
                        .switchIfEmpty(Mono.defer(() -> createDocumentFromKnowledgePage(
                                tuple.getT2(), knowledgePageId, createdBy)))
                        .flatMap(document -> linkTestCaseToDocument(
                                testCaseId, document.getId(), linkType, createdBy)));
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
     * Найти или создать документ в реестре по source requirement'а.
     */
    public Mono<DocumentRegistry> ensureDocumentForRequirementSource(
            Requirement.SourceType sourceType,
            UUID sourceId,
            String sourceReference,
            String createdBy) {
        if (sourceType == null || sourceId == null) {
            return Mono.empty();
        }
        return switch (sourceType) {
            case FILE -> documentRepository.findByExternalIdAndSourceSystem(
                            sourceId.toString(),
                            DocumentRegistry.SourceSystem.FILE
                    )
                    .switchIfEmpty(createDocumentFromFile(sourceId, createdBy));
            case KNOWLEDGE_BASE -> documentRepository.findByExternalIdAndSourceSystem(
                            sourceId.toString(),
                            DocumentRegistry.SourceSystem.KNOWLEDGE_BASE
                    )
                    .switchIfEmpty(createDocumentFromKnowledgePage(sourceId, createdBy));
            case MANUAL -> documentRepository.findByExternalIdAndSourceSystem(
                            sourceId.toString(),
                            DocumentRegistry.SourceSystem.MANUAL
                    )
                    .switchIfEmpty(createManualDocument(sourceId, sourceReference, createdBy));
        };
    }

    /**
     * Создать связь requirement -> document.
     */
    @Transactional
    public Mono<TraceabilityLink> linkRequirementToDocument(UUID requirementId, UUID documentId, String createdBy) {
        TraceabilityLink link = TraceabilityLink.builder()
                .sourceEntityType(EntityType.REQUIREMENT)
                .sourceEntityId(requirementId)
                .targetEntityType(EntityType.DOCUMENT)
                .targetEntityId(documentId)
                .linkType(LinkType.DERIVED_FROM)
                .isManual(false)
                .createdBy(createdBy)
                .validFrom(OffsetDateTime.now())
                .build();
        return createLink(link);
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
     * Получить связи requirement -> document с информацией о документах.
     */
    public Flux<TraceabilityLinkWithDocument> getRequirementLinksWithDocuments(UUID requirementId) {
        return linkRepository.findOutgoingLinks(EntityType.REQUIREMENT, requirementId)
                .flatMap(link -> {
                    if (link.getTargetEntityType() == EntityType.DOCUMENT) {
                        return documentRepository.findById(link.getTargetEntityId())
                                .map(doc -> new TraceabilityLinkWithDocument(link, doc))
                                .defaultIfEmpty(new TraceabilityLinkWithDocument(link, null));
                    }
                    return Mono.empty();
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

    /**
     * Получить входящие TMS-связи для страницы Knowledge по её публичному ID.
     * Источником истины остаётся универсальная таблица traceability_links.
     */
    public Flux<TraceabilityLinkWithTestCase> getKnowledgePageIncomingLinks(UUID knowledgePageId) {
        return requireKnowledgePage(knowledgePageId)
                .then(documentRepository.findByExternalIdAndSourceSystem(
                        knowledgePageId.toString(),
                        DocumentRegistry.SourceSystem.KNOWLEDGE_BASE))
                .flatMapMany(document -> getDocumentIncomingLinks(document.getId()));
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
        return requireKnowledgePage(knowledgePageId)
                .flatMap(knowledgePage -> createDocumentFromKnowledgePage(
                        knowledgePage, knowledgePageId, createdBy));
    }

    private Mono<DocumentRegistry> createDocumentFromKnowledgePage(
            KnowledgePage knowledgePage,
            UUID knowledgePageId,
            String createdBy) {
        // Используем title, если он не пустой; иначе пытаемся извлечь из content
        String title = knowledgePage.getTitle();
        if (title == null || title.isBlank()) {
            String content = knowledgePage.getContent();
            if (content != null && !content.isBlank()) {
                title = content.lines()
                        .filter(line -> !line.isBlank())
                        .findFirst()
                        .map(line -> line.length() > 100 ? line.substring(0, 100) + "..." : line)
                        .orElse("Knowledge Page: " + knowledgePageId);
            } else {
                title = "Knowledge Page: " + knowledgePageId;
            }
        }
        return documentRepository.save(DocumentRegistry.builder()
                .externalId(knowledgePageId.toString())
                .documentType(DocumentRegistry.DocumentType.REQUIREMENT)
                .title(title)
                .sourceSystem(DocumentRegistry.SourceSystem.KNOWLEDGE_BASE)
                .createdBy(createdBy)
                .build());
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

    private Mono<DocumentRegistry> createManualDocument(UUID sourceId, String sourceReference, String createdBy) {
        String title = sourceReference != null && !sourceReference.isBlank()
                ? sourceReference
                : "Manual source: " + sourceId;
        return documentRepository.save(DocumentRegistry.builder()
                .externalId(sourceId.toString())
                .documentType(DocumentRegistry.DocumentType.REQUIREMENT)
                .title(title)
                .sourceSystem(DocumentRegistry.SourceSystem.MANUAL)
                .createdBy(createdBy)
                .build());
    }

    private Mono<com.svedentsov.qa.tms.domain.testcase.entity.TestCase> requireTestCase(UUID testCaseId) {
        return testCaseRepository.findById(testCaseId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        "Тест-кейс не найден: " + testCaseId)));
    }

    private Mono<KnowledgePage> requireKnowledgePage(UUID knowledgePageId) {
        return knowledgePageRepository.findById(knowledgePageId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        "Страница базы знаний не найдена: " + knowledgePageId)));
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

    // === Оценка уверенности связи ===

    /**
     * Оценить уверенность связи между тест-кейсом и документом с помощью LLM.
     * Анализирует содержимое документа и тест-кейса для определения силы связи.
     * После оценки сохраняет результат в БД.
     */
    @Transactional
    public Mono<LinkConfidenceResult> evaluateLinkConfidence(UUID linkId) {
        return linkRepository.findById(linkId)
                .flatMap(link -> {
                    if (link.getSourceEntityType() != EntityType.TEST_CASE) {
                        return Mono.just(new LinkConfidenceResult(
                                linkId, 0.5f, "RELATED", 
                                "Оценка доступна только для связей тест-кейсов", null
                        ));
                    }
                    
                    // Используем LLM для оценки связи
                    DocumentLinkConfidenceSkill.Context context = new DocumentLinkConfidenceSkill.Context(
                            link.getSourceEntityId(),
                            link.getTargetEntityId()
                    );
                    
                    return confidenceSkill.execute(context, Map.of())
                            .flatMap(result -> {
                                if (!result.isSuccess()) {
                                    log.warn("LLM оценка не удалась: {}", result.getErrorMessage());
                                    // Fallback на простой расчёт
                                    return fallbackEvaluation(link);
                                }
                                
                                Map<String, Object> resultData = result.getData();
                                float confidence = ((Number) resultData.getOrDefault("confidence", 0.5f)).floatValue();
                                String linkType = (String) resultData.getOrDefault("linkType", "RELATED");
                                String reason = (String) resultData.getOrDefault("reason", "LLM оценка");
                                String evidence = (String) resultData.get("evidence");
                                
                                // Сохраняем уверенность и context в БД
                                link.setConfidence(confidence);
                                try {
                                    link.setContext(Json.of(objectMapper.writeValueAsString(Map.of(
                                            "suggestedLinkType", linkType,
                                            "reason", reason != null ? reason : "",
                                            "evidence", evidence != null ? evidence : ""
                                    ))));
                                } catch (Exception e) {
                                    log.warn("Не удалось сериализовать context: {}", e.getMessage());
                                }
                                return linkRepository.save(link)
                                        .map(saved -> new LinkConfidenceResult(
                                                linkId, confidence, linkType, reason, evidence
                                        ));
                            })
                            .onErrorResume(e -> {
                                log.error("Ошибка LLM оценки: {}", e.getMessage());
                                return fallbackEvaluation(link);
                            });
                })
                .switchIfEmpty(Mono.just(new LinkConfidenceResult(
                        linkId, 0.0f, "NONE",
                        "Связь не найдена", null
                )));
    }
    
    /**
     * Fallback оценка на основе ключевых слов при ошибке LLM.
     */
    private Mono<LinkConfidenceResult> fallbackEvaluation(TraceabilityLink link) {
        return Mono.zip(
                        getDocumentContentForLink(link.getTargetEntityId()),
                        getTestCaseContent(link.getSourceEntityId())
                )
                .map(tuple -> {
                    String docContent = tuple.getT1();
                    String tcContent = tuple.getT2();
                    
                    float confidence = calculateConfidence(tcContent, docContent);
                    String suggestedType = suggestLinkType(tcContent, docContent);
                    String evidence = generateEvidence(tcContent, docContent);
                    
                    return new LinkConfidenceResult(
                            link.getId(), confidence, suggestedType,
                            "Оценка на основе ключевых слов (fallback)", evidence
                    );
                })
                .defaultIfEmpty(new LinkConfidenceResult(
                        link.getId(), 0.5f, "RELATED",
                        "Не удалось получить содержимое", null
                ));
    }

    /**
     * Обновить уверенность связи
     */
    @Transactional
    public Mono<TraceabilityLink> updateLinkConfidence(UUID linkId, Float confidence, String reason) {
        if (confidence == null) {
            return Mono.error(new IllegalArgumentException("Confidence is required"));
        }

        return linkRepository.findById(linkId)
                .flatMap(link -> {
                    Float oldConfidence = link.getConfidence();
                    link.setConfidence(confidence);

                    Map<String, Object> oldValues = new HashMap<>();
                    oldValues.put("oldConfidence", oldConfidence);

                    Map<String, Object> newValues = new HashMap<>();
                    newValues.put("newConfidence", confidence);
                    if (reason != null) {
                        newValues.put("reason", reason);
                    }

                    return linkRepository.save(link)
                            .flatMap(saved -> recordHistory(saved, TraceabilityHistory.EventType.UPDATED,
                                    oldValues,
                                    newValues)
                                    .thenReturn(saved));
                });
    }

    private Mono<String> getDocumentContentForLink(UUID documentId) {
        return documentRepository.findById(documentId)
                .flatMap(doc -> {
                    if (doc.getSourceSystem() == DocumentRegistry.SourceSystem.KNOWLEDGE_BASE) {
                        try {
                            UUID knowledgePageId = UUID.fromString(doc.getExternalId());
                            return knowledgePageRepository.findById(knowledgePageId)
                                    .map(kp -> kp.getContent() != null ? kp.getContent() : "")
                                    .defaultIfEmpty("");
                        } catch (IllegalArgumentException e) {
                            return Mono.just("");
                        }
                    }
                    return Mono.just("");
                });
    }

    /**
     * Получить содержимое тест-кейса для анализа связи.
     * Объединяет title, description, preconditions, expectedResult и steps.
     */
    private Mono<String> getTestCaseContent(UUID testCaseId) {
        return testCaseRepository.findById(testCaseId)
                .map(tc -> {
                    StringBuilder content = new StringBuilder();
                    
                    if (tc.getTitle() != null && !tc.getTitle().isBlank()) {
                        content.append(tc.getTitle()).append(" ");
                    }
                    if (tc.getDescription() != null && !tc.getDescription().isBlank()) {
                        content.append(tc.getDescription()).append(" ");
                    }
                    if (tc.getPreconditions() != null && !tc.getPreconditions().isBlank()) {
                        content.append(tc.getPreconditions()).append(" ");
                    }
                    if (tc.getExpectedResult() != null && !tc.getExpectedResult().isBlank()) {
                        content.append(tc.getExpectedResult()).append(" ");
                    }
                    
                    // Извлекаем шаги из JSON
                    if (tc.getStepsJson() != null) {
                        try {
                            String stepsJson = tc.getStepsJson().asString();
                            if (stepsJson != null && !stepsJson.isBlank()) {
                                // Простое извлечение текста шагов без полного парсинга
                                // Ищем поле "action" в JSON
                                java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("\"action\"\\s*:\\s*\"([^\"]+)\"");
                                java.util.regex.Matcher matcher = pattern.matcher(stepsJson);
                                while (matcher.find()) {
                                    content.append(matcher.group(1)).append(" ");
                                }
                            }
                        } catch (Exception e) {
                            log.debug("Не удалось извлечь шаги из тест-кейса {}: {}", testCaseId, e.getMessage());
                        }
                    }
                    
                    return content.toString().trim();
                })
                .defaultIfEmpty("");
    }

    private float calculateConfidence(String testCaseContent, String docContent) {
        // Простой расчёт на основе перекрытия ключевых слов
        if (testCaseContent == null || docContent == null || testCaseContent.isEmpty() || docContent.isEmpty()) {
            return 0.5f;
        }
        
        String[] tcWords = testCaseContent.toLowerCase().split("\\s+");
        String docLower = docContent.toLowerCase();
        
        int matches = 0;
        for (String word : tcWords) {
            if (word.length() > 3 && docLower.contains(word)) {
                matches++;
            }
        }
        
        float confidence = Math.min(1.0f, (float) matches / Math.max(1, tcWords.length) * 2);
        return Math.max(0.3f, confidence);
    }

    private String suggestLinkType(String testCaseContent, String docContent) {
        float confidence = calculateConfidence(testCaseContent, docContent);
        if (confidence >= 0.8f) return "COVERS";
        if (confidence >= 0.6f) return "PARTIALLY_COVERS";
        return "RELATED";
    }

    private String generateEvidence(String testCaseContent, String docContent) {
        // Извлекаем релевантные фрагменты
        if (docContent == null || docContent.isEmpty()) return null;
        
        String[] sentences = docContent.split("[.!?]\\s+");
        StringBuilder evidence = new StringBuilder();
        
        for (String sentence : sentences) {
            if (evidence.length() > 200) break;
            if (testCaseContent != null) {
                String[] tcWords = testCaseContent.toLowerCase().split("\\s+");
                for (String word : tcWords) {
                    if (word.length() > 4 && sentence.toLowerCase().contains(word)) {
                        evidence.append(sentence).append(". ");
                        break;
                    }
                }
            }
        }
        
        return evidence.length() > 0 ? evidence.toString().trim() : null;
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

    /**
     * Результат оценки уверенности связи
     */
    public record LinkConfidenceResult(
            UUID linkId,
            Float confidence,
            String suggestedLinkType,
            String reason,
            String evidence
    ) {}
}

