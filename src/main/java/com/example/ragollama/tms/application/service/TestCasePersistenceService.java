package com.example.ragollama.tms.application.service;

import com.example.ragollama.tms.api.dto.TestCaseStep;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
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
    private final ObjectMapper objectMapper;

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
     * Сохраняет черновики тест-кейсов с информацией о токенах.
     *
     * @param draftItems   список черновиков
     * @param projectId    ID проекта
     * @param sourceId     ID источника
     * @param createdBy    кто создал
     * @param inputTokens  количество входных токенов
     * @param outputTokens количество выходных токенов
     * @return список сохранённых тест-кейсов
     */
    public Mono<List<TestCase>> saveDraftsWithTokens(
            List<DraftItem> draftItems,
            UUID projectId,
            UUID sourceId,
            String createdBy,
            long inputTokens,
            long outputTokens) {

        if (draftItems == null || draftItems.isEmpty()) {
            return Mono.just(List.of());
        }

        log.info("Начинаем сохранение {} черновиков тест-кейсов для source={} (tokens: {}/{})",
                draftItems.size(), sourceId, inputTokens, outputTokens);

        // Распределяем токены поровну между всеми тест-кейсами
        long tokensPerItem = draftItems.size() > 0 ? inputTokens / draftItems.size() : 0;
        long outputTokensPerItem = draftItems.size() > 0 ? outputTokens / draftItems.size() : 0;

        return Flux.fromIterable(draftItems)
                .flatMap(item -> saveSingleDraftWithTokens(item, projectId, sourceId, createdBy,
                        tokensPerItem, outputTokensPerItem))
                .collectList()
                .doOnNext(saved -> log.info("Завершено сохранение {} черновиков тест-кейсов для source={}",
                        saved.size(), sourceId));
    }

    /**
     * Сохраняет один черновик тест-кейса с информацией о токенах.
     */
    private Mono<TestCase> saveSingleDraftWithTokens(
            DraftItem item,
            UUID projectId,
            UUID sourceId,
            String createdBy,
            long inputTokens,
            long outputTokens) {

        return saveSingleDraftWithTokensAndDuration(item, projectId, sourceId, createdBy,
                inputTokens, outputTokens, 0L);
    }

    /**
     * Сохраняет один черновик тест-кейса с информацией о токенах и времени генерации.
     */
    private Mono<TestCase> saveSingleDraftWithTokensAndDuration(
            DraftItem item,
            UUID projectId,
            UUID sourceId,
            String createdBy,
            long inputTokens,
            long outputTokens,
            long generationDurationMs) {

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
                .inputTokens(inputTokens)
                .outputTokens(outputTokens)
                .generationDurationMs(generationDurationMs)
                .createdBy(createdBy != null ? createdBy : "test-case-draft-skill")
                .createdAt(now)
                .updatedAt(now)
                .build();

        return testCaseRepository.save(testCase)
                .doOnSuccess(saved -> log.info("✓ Сохранён черновик: '{}' [{}] (tokens: {}/{}, duration: {}ms)",
                        saved.getTitle(), saved.getPriority(), inputTokens, outputTokens, generationDurationMs))
                .doOnError(e -> log.error("✗ Ошибка сохранения черновика '{}': {}", item.title(), e.getMessage()));
    }

    /**
     * Сохраняет черновики тест-кейсов с информацией о токенах и времени генерации.
     *
     * @param draftItems           список черновиков
     * @param projectId            ID проекта
     * @param sourceId             ID источника
     * @param createdBy            кто создал
     * @param inputTokens          количество входных токенов
     * @param outputTokens         количество выходных токенов
     * @param generationDurationMs время генерации в миллисекундах
     * @return список сохранённых тест-кейсов
     */
    public Mono<List<TestCase>> saveDraftsWithTokensAndDuration(
            List<DraftItem> draftItems,
            UUID projectId,
            UUID sourceId,
            String createdBy,
            long inputTokens,
            long outputTokens,
            long generationDurationMs) {

        if (draftItems == null || draftItems.isEmpty()) {
            return Mono.just(List.of());
        }

        log.info("Начинаем сохранение {} черновиков тест-кейсов для source={} (tokens: {}/{}, duration: {}ms)",
                draftItems.size(), sourceId, inputTokens, outputTokens, generationDurationMs);

        // Распределяем токены и время поровну между всеми тест-кейсами
        long tokensPerItem = draftItems.size() > 0 ? inputTokens / draftItems.size() : 0;
        long outputTokensPerItem = draftItems.size() > 0 ? outputTokens / draftItems.size() : 0;
        long durationPerItem = draftItems.size() > 0 ? generationDurationMs / draftItems.size() : 0;

        return Flux.fromIterable(draftItems)
                .flatMap(item -> saveSingleDraftWithTokensAndDuration(item, projectId, sourceId, createdBy,
                        tokensPerItem, outputTokensPerItem, durationPerItem))
                .collectList()
                .doOnNext(saved -> log.info("Завершено сохранение {} черновиков тест-кейсов для source={}",
                        saved.size(), sourceId));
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

    // ==================== Detail & Enrichment Methods ====================

    /**
     * Сохраняет детальный тест-кейс из данных LLM.
     * <p>
     * Используется TestCaseDetailSkill для сохранения
     * детализированных тест-кейсов из черновиков.
     *
     * @param data      данные тест-кейса от LLM
     * @param projectId ID проекта
     * @param sourceId  ID источника
     * @param draftId   ID черновика
     * @param createdBy кто создал
     * @return сохранённый тест-кейс
     */
    public Mono<TestCase> saveDetailedTestCase(
            DetailedTestCaseData data,
            UUID projectId,
            UUID sourceId,
            UUID draftId,
            String createdBy) {

        return saveDetailedTestCase(data, projectId, sourceId, draftId, createdBy, 0L, 0L);
    }

    /**
     * Сохраняет детальный тест-кейс из данных LLM с информацией о токенах.
     * <p>
     * Используется TestCaseDetailSkill для сохранения
     * детализированных тест-кейсов из черновиков.
     *
     * @param data         данные тест-кейса от LLM
     * @param projectId    ID проекта
     * @param sourceId     ID источника
     * @param draftId      ID черновика
     * @param createdBy    кто создал
     * @param inputTokens  количество входных токенов
     * @param outputTokens количество выходных токенов
     * @return сохранённый тест-кейс
     */
    public Mono<TestCase> saveDetailedTestCase(
            DetailedTestCaseData data,
            UUID projectId,
            UUID sourceId,
            UUID draftId,
            String createdBy,
            long inputTokens,
            long outputTokens) {

        return saveDetailedTestCase(data, projectId, sourceId, draftId, createdBy, inputTokens, outputTokens, 0L);
    }

    /**
     * Сохраняет детальный тест-кейс из данных LLM с информацией о токенах и времени генерации.
     * <p>
     * Используется TestCaseDetailSkill для сохранения
     * детализированных тест-кейсов из черновиков.
     *
     * @param data                 данные тест-кейса от LLM
     * @param projectId            ID проекта
     * @param sourceId             ID источника
     * @param draftId              ID черновика
     * @param createdBy            кто создал
     * @param inputTokens          количество входных токенов
     * @param outputTokens         количество выходных токенов
     * @param generationDurationMs время генерации в миллисекундах
     * @return сохранённый тест-кейс
     */
    public Mono<TestCase> saveDetailedTestCase(
            DetailedTestCaseData data,
            UUID projectId,
            UUID sourceId,
            UUID draftId,
            String createdBy,
            long inputTokens,
            long outputTokens,
            long generationDurationMs) {

        OffsetDateTime now = OffsetDateTime.now();

        try {
            String stepsJson = objectMapper.writeValueAsString(data.steps());
            String testDataJson = objectMapper.writeValueAsString(data.testData());

            TestCase testCase = TestCase.builder()
                    .projectId(projectId)
                    .sourceId(sourceId)
                    .checklistDraftId(draftId)
                    .title(data.title())
                    .description(data.description())
                    .type(data.type())
                    .priority(data.priority())
                    .status(TestCaseStatus.DRAFT)
                    .preconditions(data.preconditions())
                    .stepsJson(Json.of(stepsJson))
                    .expectedResult(data.expectedResult())
                    .testDataJson(Json.of(testDataJson))
                    .automated(false)
                    .inputTokens(inputTokens)
                    .outputTokens(outputTokens)
                    .generationDurationMs(generationDurationMs)
                    .progress(100) // Детализированный тест-кейс полностью готов
                    .createdBy(createdBy != null ? createdBy : "test-case-detail-skill")
                    .createdAt(now)
                    .updatedAt(now)
                    .build();

            return testCaseRepository.save(testCase)
                    .doOnSuccess(saved -> log.info("✓ Сохранён детальный тест-кейс: '{}' [{}] (tokens: {}/{}, duration: {}ms)",
                            saved.getTitle(), saved.getType(), inputTokens, outputTokens, generationDurationMs))
                    .doOnError(e -> log.error("✗ Ошибка сохранения тест-кейса '{}': {}",
                            data.title(), e.getMessage()));

        } catch (JsonProcessingException e) {
            log.error("Ошибка сериализации JSON: {}", e.getMessage());
            return Mono.error(new RuntimeException("Ошибка сериализации JSON", e));
        }
    }

    /**
     * Обновляет существующий тест-кейс данными обогащения.
     * <p>
     * Используется TestCaseEnrichmentSkill для обновления
     * тест-кейсов детальными шагами.
     *
     * @param testCaseId ID тест-кейса
     * @param data       данные обогащения
     * @return обновлённый тест-кейс
     */
    public Mono<TestCase> updateTestCase(
            UUID testCaseId,
            EnrichedTestCaseData data) {

        return updateTestCaseWithTokens(testCaseId, data, 0L, 0L);
    }

    /**
     * Обновляет существующий тест-кейс данными обогащения с информацией о токенах.
     * <p>
     * Используется TestCaseEnrichmentSkill для обновления
     * тест-кейсов детальными шагами.
     *
     * @param testCaseId   ID тест-кейса
     * @param data         данные обогащения
     * @param inputTokens  количество входных токенов
     * @param outputTokens количество выходных токенов
     * @return обновлённый тест-кейс
     */
    public Mono<TestCase> updateTestCaseWithTokens(
            UUID testCaseId,
            EnrichedTestCaseData data,
            long inputTokens,
            long outputTokens) {

        return updateTestCaseWithTokensAndDuration(testCaseId, data, inputTokens, outputTokens, 0L);
    }

    /**
     * Обновляет существующий тест-кейс данными обогащения с информацией о токенах и времени генерации.
     * <p>
     * Используется TestCaseEnrichmentSkill для обновления
     * тест-кейсов детальными шагами.
     *
     * @param testCaseId           ID тест-кейса
     * @param data                 данные обогащения
     * @param inputTokens          количество входных токенов
     * @param outputTokens         количество выходных токенов
     * @param generationDurationMs время генерации в миллисекундах
     * @return обновлённый тест-кейс
     */
    public Mono<TestCase> updateTestCaseWithTokensAndDuration(
            UUID testCaseId,
            EnrichedTestCaseData data,
            long inputTokens,
            long outputTokens,
            long generationDurationMs) {

        return testCaseRepository.findById(testCaseId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Test case not found: " + testCaseId)))
                .map(testCase -> {
                    // Обновляем только пустые поля (сохраняем существующие значения)
                    if (testCase.getDescription() == null || testCase.getDescription().isBlank()) {
                        testCase.setDescription(data.description());
                    }
                    if (testCase.getPreconditions() == null || testCase.getPreconditions().isBlank()) {
                        testCase.setPreconditions(data.preconditions());
                    }
                    if (testCase.getExpectedResult() == null || testCase.getExpectedResult().isBlank()) {
                        testCase.setExpectedResult(data.expectedResult());
                    }

                    // Шаги обновляем всегда (основная цель обогащения)
                    if (data.steps() != null && !data.steps().isEmpty()) {
                        try {
                            String stepsJson = objectMapper.writeValueAsString(data.steps());
                            testCase.setStepsJson(Json.of(stepsJson));
                        } catch (JsonProcessingException e) {
                            log.warn("Ошибка сериализации шагов: {}", e.getMessage());
                        }
                    }

                    // Добавляем токены к существующим
                    if (inputTokens > 0 || outputTokens > 0) {
                        testCase.setInputTokens(testCase.getInputTokens() + inputTokens);
                        testCase.setOutputTokens(testCase.getOutputTokens() + outputTokens);
                    }

                    // Добавляем время генерации к существующему
                    if (generationDurationMs > 0) {
                        testCase.setGenerationDurationMs(
                                (testCase.getGenerationDurationMs() != null ? testCase.getGenerationDurationMs() : 0L)
                                        + generationDurationMs);
                    }

                    // Устанавливаем прогресс = 100% при завершении обогащения
                    testCase.setProgress(100);

                    testCase.setUpdatedAt(OffsetDateTime.now());
                    return testCase;
                })
                .flatMap(testCaseRepository::save)
                .doOnSuccess(saved -> log.info("✓ Обновлён тест-кейс: '{}' (tokens: {}/{}, duration: {}ms, progress: 100%)",
                        saved.getTitle(), inputTokens, outputTokens, generationDurationMs))
                .doOnError(e -> log.error("✗ Ошибка обновления тест-кейса {}: {}", testCaseId, e.getMessage()));
    }

    /**
     * Сбрасывает прогресс детализации для указанных тест-кейсов.
     * Используется перед началом обогащения.
     *
     * @param testCaseIds список ID тест-кейсов
     * @return количество обновлённых записей
     */
    public Mono<Long> resetProgress(List<UUID> testCaseIds) {
        if (testCaseIds == null || testCaseIds.isEmpty()) {
            return Mono.just(0L);
        }

        log.info("Сброс прогресса для {} тест-кейсов", testCaseIds.size());
        UUID[] idsArray = testCaseIds.toArray(new UUID[0]);
        return testCaseRepository.resetProgressByIds(idsArray)
                .count()
                .doOnSuccess(count -> log.info("Сброшен прогресс для {} тест-кейсов", count));
    }

    /**
     * Пакетное сохранение детальных тест-кейсов.
     *
     * @param dataList  список данных тест-кейсов
     * @param projectId ID проекта
     * @param sourceId  ID источника
     * @param draftId   ID черновика
     * @param createdBy кто создал
     * @return список сохранённых тест-кейсов
     */
    public Mono<List<TestCase>> saveDetailedTestCases(
            List<DetailedTestCaseData> dataList,
            UUID projectId,
            UUID sourceId,
            UUID draftId,
            String createdBy) {

        if (dataList == null || dataList.isEmpty()) {
            return Mono.just(List.of());
        }

        log.info("Сохранение {} детальных тест-кейсов для draft={}", dataList.size(), draftId);

        return Flux.fromIterable(dataList)
                .index()
                .flatMap(tuple -> {
                    long index = tuple.getT1() + 1;
                    DetailedTestCaseData data = tuple.getT2();
                    return saveDetailedTestCase(data, projectId, sourceId, draftId, createdBy)
                            .doOnSuccess(saved -> log.info("[{}/{}] Сохранён: '{}'",
                                    index, dataList.size(), saved.getTitle()));
                })
                .collectList()
                .doOnNext(saved -> log.info("Успешно сохранено {} тест-кейсов", saved.size()));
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

    /**
     * Данные детального тест-кейса для сохранения.
     * <p>
     * Используется TestCaseDetailSkill.
     */
    public record DetailedTestCaseData(
            String title,
            String description,
            TestType type,
            Priority priority,
            String preconditions,
            List<TestCaseStep> steps,
            String expectedResult,
            Map<String, Object> testData
    ) {
        /**
         * Создаёт данные с обязательными полями.
         */
        public static DetailedTestCaseData of(
                String title,
                String description,
                TestType type,
                Priority priority,
                String preconditions,
                List<TestCaseStep> steps,
                String expectedResult) {
            return new DetailedTestCaseData(title, description, type, priority,
                    preconditions, steps, expectedResult, Map.of());
        }
    }

    /**
     * Данные обогащения тест-кейса.
     * <p>
     * Используется TestCaseEnrichmentSkill.
     */
    public record EnrichedTestCaseData(
            String description,
            String preconditions,
            List<TestCaseStep> steps,
            String expectedResult
    ) {
        /**
         * Создаёт данные обогащения с шагами.
         */
        public static EnrichedTestCaseData withSteps(List<TestCaseStep> steps) {
            return new EnrichedTestCaseData(null, null, steps, null);
        }

        /**
         * Создаёт полные данные обогащения.
         */
        public static EnrichedTestCaseData full(
                String description,
                String preconditions,
                List<TestCaseStep> steps,
                String expectedResult) {
            return new EnrichedTestCaseData(description, preconditions, steps, expectedResult);
        }
    }
}
