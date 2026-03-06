package com.example.ragollama.tms.application.service;

import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.model.Priority;
import com.example.ragollama.tms.domain.model.TestCaseStatus;
import com.example.ragollama.tms.domain.model.TestType;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Сервис для сохранения тест-кейсов.
 * <p>
 * Выделен из Skills для разделения ответственностей:
 * - Skills отвечают за генерацию данных
 * - PersistenceService отвечает за сохранение в БД
 * <p>
 * Используется:
 * - TestCaseDraftSkill для сохранения черновиков
 * - TestCaseGenerationSkill для сохранения полных тест-кейсов
 * - TestCaseDetailSkill для сохранения детализированных тест-кейсов
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCasePersistenceService {

    private final TestCaseRepository testCaseRepository;

    /**
     * Сохраняет черновики тест-кейсов по одному с логированием.
     *
     * @param draftItems список черновиков
     * @param projectId  ID проекта
     * @param sourceId   ID источника
     * @param createdBy  кто создал
     * @return список сохранённых тест-кейсов
     */
    public Mono<List<TestCase>> saveDrafts(
            List<DraftItem> draftItems,
            UUID projectId,
            UUID sourceId,
            String createdBy) {

        if (draftItems == null || draftItems.isEmpty()) {
            return Mono.just(List.of());
        }

        log.info("Начинаем сохранение {} черновиков тест-кейсов для source={}",
                draftItems.size(), sourceId);

        // Сохраняем по одному с логированием каждого
        return Flux.fromIterable(draftItems)
                .flatMap(item -> saveSingleDraft(item, projectId, sourceId, createdBy))
                .collectList()
                .doOnNext(saved -> log.info("Завершено сохранение {} черновиков тест-кейсов для source={}",
                        saved.size(), sourceId));
    }

    /**
     * Сохраняет один черновик тест-кейса.
     */
    private Mono<TestCase> saveSingleDraft(
            DraftItem item,
            UUID projectId,
            UUID sourceId,
            String createdBy) {

        OffsetDateTime now = OffsetDateTime.now();

        TestCase testCase = TestCase.builder()
                .projectId(projectId)
                .sourceId(sourceId)
                .title(item.title())
                .description(item.description())
                .type(parseTestType(item.type()))
                .priority(parsePriority(item.priority()))
                .status(TestCaseStatus.DRAFT)
                .stepsJson(Json.of("[]"))
                .expectedResult("")
                .createdBy(createdBy != null ? createdBy : "test-case-draft-skill")
                .createdAt(now)
                .updatedAt(now)
                .build();

        return testCaseRepository.save(testCase)
                .doOnSuccess(saved -> log.info("✓ Сохранён черновик: '{}' [{}]", saved.getTitle(), saved.getPriority()))
                .doOnError(e -> log.error("✗ Ошибка сохранения черновика '{}': {}", item.title(), e.getMessage()));
    }

    /**
     * Сохраняет полные тест-кейсы.
     *
     * @param testCases список тест-кейсов для сохранения
     * @return список сохранённых тест-кейсов
     */
    public Mono<List<TestCase>> saveTestCases(List<TestCase> testCases) {
        if (testCases == null || testCases.isEmpty()) {
            return Mono.just(List.of());
        }

        return testCaseRepository.saveAll(testCases)
                .collectList()
                .doOnNext(saved -> log.info("Сохранено {} тест-кейсов", saved.size()));
    }

    // ==================== Parsing Helpers ====================

    private Priority parsePriority(String priority) {
        if (priority == null) {
            return Priority.MEDIUM;
        }
        try {
            return Priority.valueOf(priority.toUpperCase());
        } catch (IllegalArgumentException e) {
            return Priority.MEDIUM;
        }
    }

    private TestType parseTestType(String type) {
        if (type == null) {
            return TestType.POSITIVE;
        }
        try {
            return TestType.valueOf(type.toUpperCase());
        } catch (IllegalArgumentException e) {
            return TestType.POSITIVE;
        }
    }

    // ==================== DTO ====================

    /**
     * Черновик тест-кейса для сохранения.
     */
    public record DraftItem(
            String id,
            String title,
            String description,
            String priority,
            String type
    ) {
        /**
         * Создаёт черновик с обязательными полями.
         */
        public static DraftItem of(String title, String description, String priority, String type) {
            return new DraftItem(null, title, description, priority, type);
        }

        /**
         * Создаёт черновик с ID.
         */
        public static DraftItem withId(String id, String title, String description, String priority, String type) {
            return new DraftItem(id, title, description, priority, type);
        }
    }
}