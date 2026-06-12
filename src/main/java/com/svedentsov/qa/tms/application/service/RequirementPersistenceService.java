package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.tms.agent.support.RequirementParsingUtil;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.tms.domain.requirement.repository.RequirementRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Сервис для сохранения требований.
 * <p>
 * Выделен из RequirementExtractionSkill для разделения ответственностей:
 * - Skill отвечает за генерацию данных через LLM
 * - PersistenceService отвечает за сохранение в БД
 * <p>
 * Аналогичен TestCasePersistenceService для тест-кейсов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RequirementPersistenceService {

    private final RequirementRepository requirementRepository;
    private final TraceabilityService traceabilityService;

    /**
     * Сохраняет требования по одному с логированием.
     *
     * @param items     список требований
     * @param projectId ID проекта
     * @param sourceId  ID источника
     * @param sourceType тип источника
     * @param sourceReference ссылка на источник
     * @param createdBy кто создал
     * @return список сохранённых требований
     */
    public Mono<List<Requirement>> saveRequirements(
            List<RequirementItem> items,
            UUID projectId,
            UUID sourceId,
            Requirement.SourceType sourceType,
            String sourceReference,
            String createdBy) {

        if (items == null || items.isEmpty()) {
            return Mono.just(List.of());
        }

        log.info("Начинаем сохранение {} требований для source={}", items.size(), sourceId);

        return Flux.fromIterable(items)
                .flatMap(item -> saveSingleRequirement(item, projectId, sourceId, sourceType, sourceReference, createdBy))
                .collectList()
                .doOnNext(saved -> log.info("Завершено сохранение {} требований для source={}",
                        saved.size(), sourceId));
    }

    /**
     * Сохраняет требования с информацией о токенах.
     *
     * @param items         список требований
     * @param projectId     ID проекта
     * @param sourceId      ID источника
     * @param sourceType    тип источника
     * @param sourceReference ссылка на источник
     * @param createdBy     кто создал
     * @param inputTokens   количество входных токенов
     * @param outputTokens  количество выходных токенов
     * @return список сохранённых требований
     */
    public Mono<List<Requirement>> saveRequirementsWithTokens(
            List<RequirementItem> items,
            UUID projectId,
            UUID sourceId,
            Requirement.SourceType sourceType,
            String sourceReference,
            String createdBy,
            long inputTokens,
            long outputTokens) {

        return saveRequirementsWithTokensAndDuration(items, projectId, sourceId, sourceType, sourceReference,
                createdBy, inputTokens, outputTokens, 0L);
    }

    /**
     * Сохраняет требования с информацией о токенах и времени генерации.
     *
     * @param items               список требований
     * @param projectId           ID проекта
     * @param sourceId            ID источника
     * @param sourceType          тип источника
     * @param sourceReference     ссылка на источник
     * @param createdBy           кто создал
     * @param inputTokens         количество входных токенов
     * @param outputTokens        количество выходных токенов
     * @param generationDurationMs время генерации в миллисекундах
     * @return список сохранённых требований
     */
    public Mono<List<Requirement>> saveRequirementsWithTokensAndDuration(
            List<RequirementItem> items,
            UUID projectId,
            UUID sourceId,
            Requirement.SourceType sourceType,
            String sourceReference,
            String createdBy,
            long inputTokens,
            long outputTokens,
            long generationDurationMs) {

        if (items == null || items.isEmpty()) {
            return Mono.just(List.of());
        }

        log.info("Начинаем сохранение {} требований для source={} (tokens: {}/{}, duration: {}ms)",
                items.size(), sourceId, inputTokens, outputTokens, generationDurationMs);

        // Распределяем токены и время поровну между всеми требованиями
        long tokensPerItem = items.size() > 0 ? inputTokens / items.size() : 0;
        long outputTokensPerItem = items.size() > 0 ? outputTokens / items.size() : 0;
        long durationPerItem = items.size() > 0 ? generationDurationMs / items.size() : 0;

        return Flux.fromIterable(items)
                .flatMap(item -> saveSingleRequirementWithTokensAndDuration(item, projectId, sourceId,
                        sourceType, sourceReference, createdBy, tokensPerItem, outputTokensPerItem, durationPerItem))
                .collectList()
                .doOnNext(saved -> log.info("Завершено сохранение {} требований для source={}",
                        saved.size(), sourceId));
    }

    /**
     * Сохраняет требования с дедупликацией по title.
     *
     * @param items           список требований
     * @param projectId       ID проекта
     * @param sourceId        ID источника
     * @param sourceType      тип источника
     * @param sourceReference ссылка на источник
     * @param createdBy       кто создал
     * @param inputTokens     количество входных токенов
     * @param outputTokens    количество выходных токенов
     * @param generationDurationMs время генерации
     * @param seenTitles      множество уже виденных заголовков (для дедупликации)
     * @return список сохранённых требований
     */
    public Mono<List<Requirement>> saveRequirementsWithDeduplication(
            List<RequirementItem> items,
            UUID projectId,
            UUID sourceId,
            Requirement.SourceType sourceType,
            String sourceReference,
            String createdBy,
            long inputTokens,
            long outputTokens,
            long generationDurationMs,
            Set<String> seenTitles) {

        if (items == null || items.isEmpty()) {
            return Mono.just(List.of());
        }

        // Фильтруем дубликаты
        List<RequirementItem> uniqueItems = items.stream()
                .filter(item -> {
                    String titleLower = item.title().toLowerCase().trim();
                    if (seenTitles.contains(titleLower)) {
                        log.debug("Дубликат требования пропущен: '{}'", item.title());
                        return false;
                    }
                    seenTitles.add(titleLower);
                    return true;
                })
                .toList();

        log.info("После дедупликации: {} из {} требований", uniqueItems.size(), items.size());

        return saveRequirementsWithTokensAndDuration(uniqueItems, projectId, sourceId, sourceType,
                sourceReference, createdBy, inputTokens, outputTokens, generationDurationMs);
    }

    // ==================== Private Methods ====================

    private Mono<Requirement> saveSingleRequirement(
            RequirementItem item,
            UUID projectId,
            UUID sourceId,
            Requirement.SourceType sourceType,
            String sourceReference,
            String createdBy) {

        return saveSingleRequirementWithTokensAndDuration(item, projectId, sourceId, sourceType,
                sourceReference, createdBy, 0L, 0L, 0L);
    }

    private Mono<Requirement> saveSingleRequirementWithTokensAndDuration(
            RequirementItem item,
            UUID projectId,
            UUID sourceId,
            Requirement.SourceType sourceType,
            String sourceReference,
            String createdBy,
            long inputTokens,
            long outputTokens,
            long generationDurationMs) {

        OffsetDateTime now = OffsetDateTime.now();

        Requirement requirement = Requirement.builder()
                .projectId(projectId)
                .sourceId(sourceId)
                .sourceType(sourceType)
                .sourceReference(sourceReference)
                .title(item.title())
                .description(item.description() != null ? item.description() : "")
                .type(RequirementParsingUtil.parseType(item.type()))
                .priority(RequirementParsingUtil.parsePriority(item.priority()))
                .confidence(RequirementParsingUtil.parseConfidence(item.confidence()))
                .status(Requirement.RequirementStatus.DRAFT)
                .inputTokens(inputTokens)
                .outputTokens(outputTokens)
                .generationDurationMs(generationDurationMs)
                .createdBy(createdBy != null ? createdBy : "requirement-extraction-skill")
                .createdAt(now)
                .updatedAt(now)
                .build();

        return requirementRepository.save(requirement)
                .flatMap(saved -> linkRequirementToSourceDocument(saved, sourceType, sourceId, sourceReference, createdBy)
                        .thenReturn(saved))
                .doOnNext(saved ->
                        log.info("✓ Сохранено требование: '{}' [{}] (tokens: {}/{}, duration: {}ms)",
                                saved.getTitle(), saved.getType(), inputTokens, outputTokens, generationDurationMs))
                .doOnError(e ->
                        log.error("✗ Ошибка сохранения требования '{}': {}", item.title(), e.getMessage()));
    }

    private Mono<Void> linkRequirementToSourceDocument(
            Requirement requirement,
            Requirement.SourceType sourceType,
            UUID sourceId,
            String sourceReference,
            String createdBy) {
        if (sourceType == null || sourceId == null) {
            return Mono.empty();
        }
        return traceabilityService.ensureDocumentForRequirementSource(sourceType, sourceId, sourceReference, createdBy)
                .flatMap(document -> traceabilityService.linkRequirementToDocument(requirement.getId(), document.getId(), createdBy))
                .then()
                .onErrorResume(e -> {
                    log.warn("Не удалось создать связь requirement->document для requirement {}: {}",
                            requirement.getId(), e.getMessage());
                    return Mono.empty();
                });
    }

    // ==================== DTO ====================

    /**
     * Данные требования для сохранения.
     */
    public record RequirementItem(
            String title,
            String description,
            String type,
            String priority,
            Object confidence,
            String sourceSnippet
    ) {
        /**
         * Создаёт требование с обязательными полями.
         */
        public static RequirementItem of(String title, String description, String type, String priority) {
            return new RequirementItem(title, description, type, priority, 0.7f, null);
        }

        /**
         * Создаёт требование с confidence.
         */
        public static RequirementItem withConfidence(String title, String description, String type,
                                                      String priority, float confidence) {
            return new RequirementItem(title, description, type, priority, confidence, null);
        }

        /**
         * Создаёт полное требование.
         */
        public static RequirementItem full(String title, String description, String type,
                                            String priority, float confidence, String sourceSnippet) {
            return new RequirementItem(title, description, type, priority, confidence, sourceSnippet);
        }
    }
}
