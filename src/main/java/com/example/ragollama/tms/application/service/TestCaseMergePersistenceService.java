package com.example.ragollama.tms.application.service;

import com.example.ragollama.tms.api.dto.MergeDtos.SourceStepDto;
import com.example.ragollama.tms.api.dto.MergeDtos.SourceTestCaseInfo;
import com.example.ragollama.tms.domain.integration.entity.TraceabilityLink;
import com.example.ragollama.tms.domain.integration.repository.TraceabilityLinkRepository;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.entity.TestCaseComment;
import com.example.ragollama.tms.domain.testcase.entity.TestCaseMergeRecord;
import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseCommentRepository;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Сервис для операций объединения тест-кейсов.
 * <p>
 * Отвечает за:
 * - Загрузку полных данных тест-кейсов для объединения
 * - Перенос связей (TraceabilityLink) на новый тест-кейс
 * - Перенос комментариев с пометкой источника
 * - Архивирование исходных тест-кейсов
 * - Создание записей истории объединений
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseMergePersistenceService {

    private final TestCaseRepository testCaseRepository;
    private final TraceabilityLinkRepository traceabilityLinkRepository;
    private final TestCaseCommentRepository commentRepository;
    private final R2dbcEntityTemplate entityTemplate;
    private final ObjectMapper objectMapper;

    // ==================== Data Loading ====================

    /**
     * Загружает полные данные тест-кейсов для объединения.
     */
    public Mono<MergeDataContext> loadMergeData(List<UUID> testCaseIds, UUID projectId) {
        return loadTestCases(testCaseIds)
                .flatMap(testCases -> {
                    if (testCases.isEmpty()) {
                        return Mono.just(MergeDataContext.empty(projectId));
                    }

                    List<UUID> loadedIds = testCases.stream()
                            .map(TestCase::getId)
                            .toList();

                    return loadTraceabilityLinks(loadedIds)
                            .collectList()
                            .flatMap(links ->
                                    loadComments(loadedIds)
                                            .collectList()
                                            .map(comments -> new MergeDataContext(
                                                    projectId,
                                                    testCases,
                                                    links,
                                                    comments
                                            ))
                            );
                })
                .doOnNext(ctx -> log.info("Загружены данные для объединения: {} тест-кейсов, {} связей, {} комментариев",
                        ctx.testCases().size(), ctx.traceabilityLinks().size(), ctx.comments().size()));
    }

    /**
     * Загружает тест-кейсы по ID.
     */
    private Mono<List<TestCase>> loadTestCases(List<UUID> ids) {
        return Flux.fromIterable(ids)
                .flatMap(id -> testCaseRepository.findById(id))
                .filter(Objects::nonNull)
                .collectList();
    }

    /**
     * Загружает связи для тест-кейсов.
     */
    private Flux<TraceabilityLink> loadTraceabilityLinks(List<UUID> testCaseIds) {
        return Flux.fromIterable(testCaseIds)
                .flatMap(id -> traceabilityLinkRepository.findOutgoingLinks(
                        TraceabilityLink.EntityType.TEST_CASE, id));
    }

    /**
     * Загружает комментарии для тест-кейсов.
     */
    private Flux<TestCaseComment> loadComments(List<UUID> testCaseIds) {
        return Flux.fromIterable(testCaseIds)
                .flatMap(id -> commentRepository.findActiveByTestCaseId(id));
    }

    // ==================== Merge Execution ====================

    /**
     * Создаёт объединённый тест-кейс.
     */
    @Transactional
    public Mono<TestCase> createMergedTestCase(
            MergedTestCaseData data,
            UUID projectId,
            String createdBy) {

        TestCase testCase = TestCase.builder()
                .id(UUID.randomUUID())
                .projectId(projectId)
                .title(data.title())
                .description(data.description())
                .type(data.type())
                .priority(data.priority())
                .status(TestCaseStatus.DRAFT)
                .preconditions(data.preconditions())
                .stepsJson(data.stepsJson())
                .expectedResult(data.expectedResult())
                .testDataJson(data.testDataJson())
                .automated(false)
                .createdBy(createdBy)
                .createdAt(OffsetDateTime.now())
                .build();

        return entityTemplate.insert(testCase)
                .doOnNext(tc -> log.info("Создан объединённый тест-кейс: {} ({})", tc.getTitle(), tc.getId()));
    }

    /**
     * Переносит связи с исходных тест-кейсов на объединённый.
     */
    @Transactional
    public Flux<TraceabilityLink> transferLinks(
            List<UUID> sourceTestCaseIds,
            UUID targetTestCaseId,
            String reason) {

        return Flux.fromIterable(sourceTestCaseIds)
                .flatMap(sourceId -> traceabilityLinkRepository
                        .findOutgoingLinks(TraceabilityLink.EntityType.TEST_CASE, sourceId)
                        .filter(TraceabilityLink::isActive)
                        .flatMap(link -> createTransferredLink(link, targetTestCaseId, reason))
                )
                .doOnNext(link -> log.debug("Перенесена связь {} на тест-кейс {}",
                        link.getId(), targetTestCaseId));
    }

    /**
     * Создаёт новую связь на основе существующей.
     * Использует атомарную операцию insertIgnoreConflict для избежания race condition.
     */
    private Mono<TraceabilityLink> createTransferredLink(
            TraceabilityLink original,
            UUID newSourceId,
            String reason) {

        // Используем атомарную вставку с проверкой существования
        return doCreateNewTransferredLink(original, newSourceId, reason);
    }

    /**
     * Создаёт новую связь в БД с использованием ON CONFLICT DO NOTHING.
     * Это атомарная операция, которая избегает race condition при параллельной вставке.
     */
    private Mono<TraceabilityLink> doCreateNewTransferredLink(
            TraceabilityLink original,
            UUID newSourceId,
            String reason) {
        try {
            UUID newId = UUID.randomUUID();
            OffsetDateTime now = OffsetDateTime.now();
            String contextJson = String.format("{\"transferReason\":\"%s\",\"originalLinkId\":\"%s\"}",
                    reason, original.getId());

            return traceabilityLinkRepository.insertIgnoreConflict(
                            newId,
                            TraceabilityLink.EntityType.TEST_CASE,
                            newSourceId,
                            original.getTargetEntityType(),
                            original.getTargetEntityId(),
                            original.getLinkType(),
                            original.getStrength(),
                            original.getConfidence(),
                            original.getIsManual(),
                            contextJson,
                            1,
                            now,
                            "merge-service",
                            now,
                            now
                    )
                    .flatMap(inserted -> {
                        if (inserted > 0) {
                            // Возвращаем созданную связь
                            TraceabilityLink newLink = TraceabilityLink.builder()
                                    .id(newId)
                                    .sourceEntityType(TraceabilityLink.EntityType.TEST_CASE)
                                    .sourceEntityId(newSourceId)
                                    .targetEntityType(original.getTargetEntityType())
                                    .targetEntityId(original.getTargetEntityId())
                                    .linkType(original.getLinkType())
                                    .strength(original.getStrength())
                                    .confidence(original.getConfidence())
                                    .isManual(original.getIsManual())
                                    .context(Json.of(contextJson))
                                    .validFrom(now)
                                    .createdBy("merge-service")
                                    .createdAt(now)
                                    .build();
                            return Mono.just(newLink);
                        } else {
                            log.debug("Связь уже существует (ON CONFLICT): тест-кейс {} -> {} {}, пропускаем",
                                    newSourceId, original.getTargetEntityType(), original.getTargetEntityId());
                            return Mono.empty();
                        }
                    });
        } catch (Exception e) {
            log.error("Ошибка при создании перенесённой связи: {}", e.getMessage());
            return Mono.empty();
        }
    }

    /**
     * Переносит комментарии с исходных тест-кейсов на объединённый.
     */
    @Transactional
    public Flux<TestCaseComment> transferComments(
            List<UUID> sourceTestCaseIds,
            UUID targetTestCaseId,
            Map<UUID, String> testCaseTitles) {

        return Flux.fromIterable(sourceTestCaseIds)
                .flatMap(sourceId -> commentRepository.findActiveByTestCaseId(sourceId)
                        .flatMap(comment -> createTransferredComment(comment, targetTestCaseId,
                                testCaseTitles.getOrDefault(sourceId, "Unknown")))
                )
                .doOnNext(comment -> log.debug("Перенесён комментарий {} на тест-кейс {}",
                        comment.getId(), targetTestCaseId));
    }

    /**
     * Создаёт новый комментарий на основе существующего с пометкой источника.
     */
    private Mono<TestCaseComment> createTransferredComment(
            TestCaseComment original,
            UUID newTestCaseId,
            String sourceTestCaseTitle) {

        String transferredPrefix = String.format("[Из тест-кейса \"%s\"] ", sourceTestCaseTitle);
        String newContent = transferredPrefix + original.getContent();

        TestCaseComment newComment = TestCaseComment.builder()
                .id(UUID.randomUUID())
                .testCaseId(newTestCaseId)
                .content(newContent)
                .commentType(original.getCommentType())
                .mentions(original.getMentions())
                .parentCommentId(original.getParentCommentId())
                .createdBy(original.getCreatedBy())
                .createdAt(OffsetDateTime.now())
                .build();

        return entityTemplate.insert(newComment);
    }

    /**
     * Архивирует исходные тест-кейсы.
     */
    @Transactional
    public Flux<TestCase> archiveTestCases(
            List<UUID> testCaseIds,
            String reason,
            UUID mergedIntoId) {

        return Flux.fromIterable(testCaseIds)
                .flatMap(id -> testCaseRepository.findById(id))
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.ARCHIVED);
                    String currentDesc = tc.getDescription() != null ? tc.getDescription() : "";
                    tc.setDescription(currentDesc + String.format(
                            "\n\n[АРХИВИРОВАНО: Объединён в тест-кейс %s. Причина: %s]",
                            mergedIntoId, reason));
                    tc.setUpdatedBy("merge-service");
                    tc.setUpdatedAt(OffsetDateTime.now());
                    return testCaseRepository.save(tc);
                })
                .doOnNext(tc -> log.info("Архивирован тест-кейс: {} ({})", tc.getTitle(), tc.getId()));
    }

    /**
     * Создаёт запись об объединении в истории.
     */
    @Transactional
    public Mono<TestCaseMergeRecord> createMergeRecord(
            UUID projectId,
            UUID mergedTestCaseId,
            List<UUID> sourceTestCaseIds,
            List<String> sourceTestCaseTitles,
            String mergeReason,
            String mergedBy) {

        TestCaseMergeRecord record = TestCaseMergeRecord.builder()
                .id(UUID.randomUUID())
                .projectId(projectId)
                .mergedTestCaseId(mergedTestCaseId)
                .sourceTestCaseIds(sourceTestCaseIds)
                .sourceTestCaseTitles(sourceTestCaseTitles)
                .mergeReason(mergeReason)
                .mergedBy(mergedBy)
                .mergedAt(OffsetDateTime.now())
                .canRollback(true)
                .build();

        return entityTemplate.insert(record)
                .doOnNext(r -> log.info("Создана запись об объединении: {}", r.getId()));
    }

    // ==================== History & Rollback ====================

    /**
     * Откатывает объединение тест-кейсов.
     * Восстанавливает исходные тест-кейсы и удаляет объединённый.
     *
     * @param mergeId      ID записи об объединении
     * @param rolledBackBy кто выполнил откат
     * @return список ID восстановленных тест-кейсов
     */
    @Transactional
    public Mono<List<UUID>> rollbackMerge(UUID mergeId, String rolledBackBy) {
        return getMergeRecord(mergeId)
                .flatMap(record -> {
                    if (!record.isRollbackAvailable()) {
                        return Mono.error(new IllegalStateException("Откат недоступен для данной записи"));
                    }

                    UUID mergedTcId = record.getMergedTestCaseId();
                    List<UUID> sourceIds = record.getSourceTestCaseIds();

                    log.info("Начало отката объединения {}: восстановление {} тест-кейсов, удаление {}",
                            mergeId, sourceIds.size(), mergedTcId);

                    // 1. Восстанавливаем исходные тест-кейсы
                    Mono<List<UUID>> restoreMono = restoreArchivedTestCases(sourceIds, rolledBackBy);

                    // 2. Удаляем объединённый тест-кейс
                    Mono<Void> deleteMergedMono = deleteMergedTestCase(mergedTcId);

                    // 3. Обновляем запись об объединении
                    Mono<Void> updateRecordMono = markMergeRecordAsRolledBack(mergeId, rolledBackBy);

                    return restoreMono
                            .flatMap(restored -> deleteMergedMono
                                    .then(updateRecordMono)
                                    .thenReturn(restored));
                })
                .doOnSuccess(restored -> log.info("Откат завершён: восстановлено {} тест-кейсов",
                        restored != null ? restored.size() : 0))
                .doOnError(e -> log.error("Ошибка при откате объединения: {}", e.getMessage()));
    }

    /**
     * Восстанавливает архивированные тест-кейсы.
     */
    private Mono<List<UUID>> restoreArchivedTestCases(List<UUID> testCaseIds, String restoredBy) {
        return Flux.fromIterable(testCaseIds)
                .flatMap(id -> testCaseRepository.findById(id))
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.DRAFT);
                    // Удаляем метку архивации из описания
                    String desc = tc.getDescription();
                    if (desc != null && desc.contains("[АРХИВИРОВАНО:")) {
                        int idx = desc.indexOf("\n\n[АРХИВИРОВАНО:");
                        if (idx > 0) {
                            tc.setDescription(desc.substring(0, idx));
                        }
                    }
                    tc.setUpdatedBy(restoredBy);
                    tc.setUpdatedAt(OffsetDateTime.now());
                    return testCaseRepository.save(tc);
                })
                .map(TestCase::getId)
                .collectList();
    }

    /**
     * Удаляет объединённый тест-кейс.
     */
    private Mono<Void> deleteMergedTestCase(UUID testCaseId) {
        return testCaseRepository.findById(testCaseId)
                .flatMap(tc -> {
                    // Деактивируем связанные связи (используем существующий метод)
                    Mono<Integer> deactivateLinks = traceabilityLinkRepository.deactivateAllOutgoingLinks(
                            TraceabilityLink.EntityType.TEST_CASE, testCaseId);

                    // Удаляем сам тест-кейс (комментарии удалятся каскадно или останутся в истории)
                    Mono<Void> deleteTc = testCaseRepository.delete(tc);

                    return deactivateLinks.then(deleteTc);
                })
                .doOnSuccess(v -> log.info("Удалён объединённый тест-кейс: {}", testCaseId));
    }

    /**
     * Помечает запись об объединении как откатанную.
     */
    private Mono<Void> markMergeRecordAsRolledBack(UUID mergeId, String rolledBackBy) {
        return entityTemplate.select(TestCaseMergeRecord.class)
                .matching(org.springframework.data.relational.core.query.Query.query(
                        org.springframework.data.relational.core.query.Criteria.where("id").is(mergeId)
                ))
                .one()
                .flatMap(record -> {
                    record.setCanRollback(false);
                    record.setRolledBackAt(OffsetDateTime.now());
                    record.setRolledBackBy(rolledBackBy);
                    return entityTemplate.update(record);
                })
                .then()
                .doOnSuccess(v -> log.info("Запись {} помечена как откатанная", mergeId));
    }

    /**
     * Получает историю объединений проекта.
     */
    public Flux<TestCaseMergeRecord> getMergeHistory(UUID projectId) {
        return entityTemplate.select(TestCaseMergeRecord.class)
                .matching(org.springframework.data.relational.core.query.Query.query(
                        org.springframework.data.relational.core.query.Criteria.where("project_id").is(projectId)
                ))
                .all()
                .sort(Comparator.comparing(TestCaseMergeRecord::getMergedAt).reversed());
    }

    /**
     * Получает запись об объединении по ID.
     */
    public Mono<TestCaseMergeRecord> getMergeRecord(UUID mergeId) {
        return entityTemplate.select(TestCaseMergeRecord.class)
                .matching(org.springframework.data.relational.core.query.Query.query(
                        org.springframework.data.relational.core.query.Criteria.where("id").is(mergeId)
                ))
                .one();
    }

    // ==================== Statistics ====================

    /**
     * Строит статистику исходных тест-кейсов.
     */
    public Mono<MergeSourceStatisticsData> buildStatistics(MergeDataContext context) {
        List<TestCase> testCases = context.testCases();
        List<TraceabilityLink> links = context.traceabilityLinks();
        List<TestCaseComment> comments = context.comments();

        int totalSteps = testCases.stream()
                .mapToInt(tc -> countSteps(tc))
                .sum();

        Map<UUID, Long> linksByTestCase = links.stream()
                .collect(Collectors.groupingBy(TraceabilityLink::getSourceEntityId, Collectors.counting()));

        Map<UUID, Long> commentsByTestCase = comments.stream()
                .collect(Collectors.groupingBy(TestCaseComment::getTestCaseId, Collectors.counting()));

        List<SourceTestCaseInfo> sourceInfos = testCases.stream()
                .map(tc -> new SourceTestCaseInfo(
                        tc.getId(),
                        tc.getTitle(),
                        tc.getType(),
                        tc.getPriority(),
                        tc.getDescription() != null ? tc.getDescription() : "",
                        tc.getPreconditions() != null ? tc.getPreconditions() : "",
                        tc.getExpectedResult() != null ? tc.getExpectedResult() : "",
                        extractSteps(tc),
                        tc.getTestDataJson() != null ? tc.getTestDataJson().asString() : null,
                        countSteps(tc),
                        linksByTestCase.getOrDefault(tc.getId(), 0L).intValue(),
                        commentsByTestCase.getOrDefault(tc.getId(), 0L).intValue()
                ))
                .toList();

        return Mono.just(new MergeSourceStatisticsData(
                testCases.size(),
                totalSteps,
                links.size(),
                comments.size(),
                sourceInfos
        ));
    }

    /**
     * Подсчитывает количество шагов в тест-кейсе.
     */
    private int countSteps(TestCase tc) {
        if (tc.getStepsJson() == null) return 0;
        try {
            String json = tc.getStepsJson().asString();
            if (json.startsWith("[")) {
                return objectMapper.readTree(json).size();
            }
        } catch (Exception e) {
            log.debug("Не удалось подсчитать шаги для тест-кейса {}", tc.getId());
        }
        return 0;
    }

    /**
     * Извлекает шаги из тест-кейса.
     */
    private List<SourceStepDto> extractSteps(TestCase tc) {
        if (tc.getStepsJson() == null) return List.of();
        try {
            String json = tc.getStepsJson().asString();
            if (json.startsWith("[")) {
                var array = objectMapper.readTree(json);
                List<SourceStepDto> steps = new ArrayList<>();
                for (int i = 0; i < array.size(); i++) {
                    var node = array.get(i);
                    steps.add(new SourceStepDto(
                            i + 1,
                            node.has("action") ? node.get("action").asText() : "",
                            node.has("expectedResult") ? node.get("expectedResult").asText() : null
                    ));
                }
                return steps;
            }
        } catch (Exception e) {
            log.debug("Не удалось извлечь шаги для тест-кейса {}", tc.getId());
        }
        return List.of();
    }

    // ==================== Data Contexts ====================

    /**
     * Контекст с данными для объединения.
     */
    public record MergeDataContext(
            UUID projectId,
            List<TestCase> testCases,
            List<TraceabilityLink> traceabilityLinks,
            List<TestCaseComment> comments
    ) {
        public static MergeDataContext empty(UUID projectId) {
            return new MergeDataContext(projectId, List.of(), List.of(), List.of());
        }

        public boolean isEmpty() {
            return testCases == null || testCases.isEmpty();
        }
    }

    /**
     * Данные для создания объединённого тест-кейса.
     */
    public record MergedTestCaseData(
            String title,
            String description,
            TestType type,
            Priority priority,
            String preconditions,
            Json stepsJson,
            String expectedResult,
            Json testDataJson
    ) {
    }

    /**
     * Статистика исходных тест-кейсов.
     */
    public record MergeSourceStatisticsData(
            int count,
            int totalSteps,
            int totalLinks,
            int totalComments,
            List<SourceTestCaseInfo> testCases
    ) {
    }
}
