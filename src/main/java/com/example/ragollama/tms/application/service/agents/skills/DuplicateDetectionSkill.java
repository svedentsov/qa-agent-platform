package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.api.dto.DuplicateScanDtos.ActionType;
import com.example.ragollama.tms.api.dto.DuplicateScanDtos.DuplicatePair;
import com.example.ragollama.tms.api.dto.DuplicateScanDtos.RecommendedAction;
import com.example.ragollama.tms.api.dto.DuplicateScanDtos.ScanProgressEvent;
import com.example.ragollama.tms.application.service.DuplicateScanPersistenceService;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.model.SimilarTestCase.SimilarityCategory;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Skill для обнаружения дубликатов тест-кейсов.
 * <p>
 * Выполняет попарный анализ тест-кейсов и определяет степень их схожести.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DuplicateDetectionSkill implements AgentSkill<DuplicateDetectionSkill.Context, DuplicateDetectionSkill.Result> {

    public static final String NAME = "duplicate-detection";
    private static final String TEMPLATE_NAME = "duplicate-detection";
    private static final int BATCH_SIZE = 10; // Количество пар для одного LLM-запроса

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final TestCaseRepository testCaseRepository;
    private final DuplicateScanPersistenceService persistenceService;

    // Sink для отправки событий прогресса
    private final Sinks.Many<ScanProgressEvent> progressSink = Sinks.many().multicast().onBackpressureBuffer();

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Обнаруживает дубликаты тест-кейсов на основе семантического анализа";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of();
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        long startTime = System.currentTimeMillis();

        return detectDuplicates(context)
                .map(pairs -> buildResult(pairs, context, System.currentTimeMillis() - startTime))
                .onErrorResume(e -> {
                    log.error("DuplicateDetectionSkill failed: {}", e.getMessage(), e);
                    return Mono.just(Result.error("Detection failed: " + e.getMessage()));
                });
    }

    /**
     * Возвращает поток событий прогресса.
     */
    public Flux<ScanProgressEvent> getProgressEvents() {
        return progressSink.asFlux();
    }

    /**
     * Основной метод обнаружения дубликатов.
     */
    private Mono<List<DuplicatePair>> detectDuplicates(Context context) {
        List<UUID> testCaseIds = context.testCaseIds();
        double threshold = context.similarityThreshold();
        UUID sessionId = context.sessionId();

        log.info("DuplicateDetectionSkill: анализ {} тест-кейсов (threshold={}, session={})",
                testCaseIds.size(), threshold, sessionId);

        // Отправляем событие начала
        emitProgress(sessionId, ScanProgressEvent.ScanStage.LOADING_TEST_CASES, 5,
                "Загрузка тест-кейсов...", null, List.of());

        // Загружаем тест-кейсы
        return loadTestCases(testCaseIds)
                .flatMap(testCases -> {
                    emitProgress(sessionId, ScanProgressEvent.ScanStage.CALCULATING_SIMILARITY, 15,
                            String.format("Загружено %d тест-кейсов", testCases.size()), null, List.of());

                    // Генерируем пары для сравнения
                    List<TestCasePairInput> pairs = generatePairs(testCases);
                    log.info("Сгенерировано {} пар для анализа", pairs.size());

                    emitProgress(sessionId, ScanProgressEvent.ScanStage.ANALYZING_PAIRS, 20,
                            String.format("Анализ %d пар...", pairs.size()), null, List.of());

                    // Анализируем пары батчами через LLM
                    return analyzePairsBatch(pairs, threshold, sessionId, context.includeActions());
                });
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
     * Генерирует все возможные пары тест-кейсов.
     */
    private List<TestCasePairInput> generatePairs(List<TestCase> testCases) {
        List<TestCasePairInput> pairs = new ArrayList<>();
        for (int i = 0; i < testCases.size(); i++) {
            for (int j = i + 1; j < testCases.size(); j++) {
                pairs.add(new TestCasePairInput(testCases.get(i), testCases.get(j)));
            }
        }
        return pairs;
    }

    /**
     * Анализирует пары батчами через LLM.
     */
    private Mono<List<DuplicatePair>> analyzePairsBatch(
            List<TestCasePairInput> allPairs,
            double threshold,
            UUID sessionId,
            boolean includeActions) {

        List<List<TestCasePairInput>> batches = partition(allPairs, BATCH_SIZE);
        List<DuplicatePair> results = Collections.synchronizedList(new ArrayList<>());
        int totalBatches = batches.size();

        return Flux.fromIterable(batches)
                .index()
                .concatMap(tuple -> {
                    long batchIndex = tuple.getT1();
                    List<TestCasePairInput> batch = tuple.getT2();

                    int progress = 20 + (int) ((batchIndex + 1) * 60.0 / totalBatches);
                    emitProgress(sessionId, ScanProgressEvent.ScanStage.ANALYZING_PAIRS, progress,
                            String.format("Анализ батча %d/%d", batchIndex + 1, totalBatches), null, List.of());

                    return analyzeBatch(batch, threshold, includeActions)
                            .doOnNext(results::addAll)
                            .onErrorResume(e -> {
                                log.warn("Ошибка в батче {}: {}", batchIndex, e.getMessage());
                                return Mono.just(List.of());
                            });
                })
                .then(Mono.just(results));
    }

    /**
     * Анализирует один батч пар через LLM.
     */
    private Mono<List<DuplicatePair>> analyzeBatch(
            List<TestCasePairInput> pairs,
            double threshold,
            boolean includeActions) {

        if (pairs.isEmpty()) {
            return Mono.just(List.of());
        }

        // Подготавливаем параметры для шаблона
        Map<String, Object> templateParams = new HashMap<>();
        templateParams.put("pairs", pairs.stream()
                .map(p -> Map.of(
                        "testCaseA", toTestCaseMap(p.testCaseA()),
                        "testCaseB", toTestCaseMap(p.testCaseB())
                ))
                .toList());

        return llmClient.callWithTemplateForJson(TEMPLATE_NAME, templateParams, ModelCapability.BALANCED)
                .map(response -> parseAnalysisResponse(response, pairs, threshold, includeActions))
                .onErrorResume(e -> {
                    log.error("Ошибка LLM при анализе батча: {}", e.getMessage());
                    // Fallback: используем базовый расчёт схожести
                    return Mono.just(calculateBasicSimilarity(pairs, threshold));
                });
    }

    /**
     * Парсит ответ LLM.
     */
    @SuppressWarnings("unchecked")
    private List<DuplicatePair> parseAnalysisResponse(
            String response,
            List<TestCasePairInput> pairs,
            double threshold,
            boolean includeActions) {

        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(response);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM");
                return calculateBasicSimilarity(pairs, threshold);
            }

            Map<String, Object> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
            Object resultsObj = result.get("results");

            if (!(resultsObj instanceof List<?> resultsList)) {
                return calculateBasicSimilarity(pairs, threshold);
            }

            List<DuplicatePair> duplicatePairs = new ArrayList<>();
            for (int i = 0; i < resultsList.size() && i < pairs.size(); i++) {
                Object item = resultsList.get(i);
                if (item instanceof Map<?, ?> map) {
                    DuplicatePair pair = parseDuplicatePair(map, pairs.get(i), includeActions);
                    if (pair != null && pair.similarityScore() >= threshold) {
                        duplicatePairs.add(pair);
                    }
                }
            }

            return duplicatePairs;
        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage());
            return calculateBasicSimilarity(pairs, threshold);
        }
    }

    /**
     * Парсит одну пару из ответа LLM.
     */
    @SuppressWarnings("unchecked")
    private DuplicatePair parseDuplicatePair(Map<?, ?> map, TestCasePairInput input, boolean includeActions) {
        try {
            Object scoreObj = map.get("similarityScore");
            double score = scoreObj instanceof Number n ? n.doubleValue() : 0.0;
            Object categoryObj = map.get("category");
            String categoryStr = categoryObj != null ? categoryObj.toString() : "RELATED";

            // Валидация категории - если некорректная, используем RELATED
            SimilarityCategory category;
            try {
                category = SimilarityCategory.valueOf(categoryStr);
            } catch (IllegalArgumentException e) {
                log.warn("Неизвестная категория '{}', используем RELATED", categoryStr);
                category = SimilarityCategory.RELATED;
            }

            List<String> matchReasons = map.get("matchReasons") instanceof List<?> list
                    ? list.stream().map(Object::toString).toList()
                    : List.of();

            List<String> differences = map.get("differences") instanceof List<?> diffList
                    ? diffList.stream().map(Object::toString).toList()
                    : List.of();

            Object reasoningObj = map.get("reasoning");
            String reasoning = reasoningObj != null ? reasoningObj.toString() : "";

            RecommendedAction recommendedAction = null;
            if (includeActions) {
                Object actionObj = map.get("recommendedAction");
                String actionStr = actionObj != null ? actionObj.toString() : "NEEDS_REVIEW";

                // Валидация действия - если некорректное, используем NEEDS_REVIEW
                ActionType action;
                try {
                    action = ActionType.valueOf(actionStr);
                } catch (IllegalArgumentException e) {
                    log.warn("Неизвестное действие '{}', используем NEEDS_REVIEW", actionStr);
                    action = ActionType.NEEDS_REVIEW;
                }

                // Всегда используем реальные UUID из входных данных, а не из ответа LLM
                // LLM может вернуть плейсхолдер типа "uuid1"
                UUID targetUuid = input.testCaseA().getId();
                String targetId = (String) map.get("targetTestCaseId");
                if (targetId != null && isValidUuid(targetId)) {
                    // Если LLM вернул корректный UUID, проверяем что он соответствует одному из тест-кейсов пары
                    UUID parsedUuid = UUID.fromString(targetId);
                    if (parsedUuid.equals(input.testCaseA().getId()) || parsedUuid.equals(input.testCaseB().getId())) {
                        targetUuid = parsedUuid;
                    }
                }

                recommendedAction = new RecommendedAction(
                        action,
                        targetUuid,
                        reasoning,
                        calculateConfidence(score, matchReasons.size())
                );
            }

            // Всегда используем реальные UUID из входных данных
            return new DuplicatePair(
                    input.testCaseA().getId(),
                    input.testCaseA().getTitle(),
                    input.testCaseB().getId(),
                    input.testCaseB().getTitle(),
                    score,
                    category,
                    matchReasons,
                    differences,
                    recommendedAction
            );
        } catch (Exception e) {
            log.warn("Ошибка парсинга пары: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Проверяет, является ли строка валидным UUID.
     */
    private boolean isValidUuid(String str) {
        if (str == null || str.isBlank()) return false;
        try {
            UUID.fromString(str);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Базовый расчёт схожести (fallback).
     */
    private List<DuplicatePair> calculateBasicSimilarity(List<TestCasePairInput> pairs, double threshold) {
        return pairs.stream()
                .map(pair -> {
                    double score = calculateTextSimilarityScore(pair);
                    SimilarityCategory category = categorizeSimilarity(score);

                    List<String> matchReasons = new ArrayList<>();
                    if (score > 0.5) {
                        matchReasons.add("Текстовое сходство");
                    }

                    RecommendedAction action = new RecommendedAction(
                            determineAction(category),
                            pair.testCaseA().getId(),
                            "Автоматический расчёт",
                            score
                    );

                    return new DuplicatePair(
                            pair.testCaseA().getId(),
                            pair.testCaseA().getTitle(),
                            pair.testCaseB().getId(),
                            pair.testCaseB().getTitle(),
                            score,
                            category,
                            matchReasons,
                            List.of(),
                            action
                    );
                })
                .filter(pair -> pair.similarityScore() >= threshold)
                .toList();
    }

    /**
     * Расчёт текстовой схожести.
     */
    private double calculateTextSimilarityScore(TestCasePairInput pair) {
        double titleSimilarity = calculateJaccardSimilarity(
                pair.testCaseA().getTitle(),
                pair.testCaseB().getTitle()
        );

        double descSimilarity = calculateJaccardSimilarity(
                pair.testCaseA().getDescription() != null ? pair.testCaseA().getDescription() : "",
                pair.testCaseB().getDescription() != null ? pair.testCaseB().getDescription() : ""
        );

        double typeMatch = pair.testCaseA().getType() == pair.testCaseB().getType() ? 1.0 : 0.0;

        return titleSimilarity * 0.5 + descSimilarity * 0.35 + typeMatch * 0.15;
    }

    /**
     * Расчёт Jaccard similarity.
     */
    private double calculateJaccardSimilarity(String text1, String text2) {
        if (text1 == null || text2 == null) return 0.0;

        Set<String> words1 = Arrays.stream(text1.toLowerCase().split("[\\s\\-_,.:;]+"))
                .filter(w -> w.length() > 2)
                .collect(Collectors.toSet());

        Set<String> words2 = Arrays.stream(text2.toLowerCase().split("[\\s\\-_,.:;]+"))
                .filter(w -> w.length() > 2)
                .collect(Collectors.toSet());

        if (words1.isEmpty() || words2.isEmpty()) return 0.0;

        Set<String> intersection = new HashSet<>(words1);
        intersection.retainAll(words2);

        Set<String> union = new HashSet<>(words1);
        union.addAll(words2);

        return (double) intersection.size() / union.size();
    }

    /**
     * Категоризация по score.
     */
    private SimilarityCategory categorizeSimilarity(double score) {
        if (score >= 0.95) return SimilarityCategory.EXACT_DUPLICATE;
        if (score >= 0.85) return SimilarityCategory.SEMANTIC_DUPLICATE;
        if (score >= 0.70) return SimilarityCategory.HIGHLY_SIMILAR;
        if (score >= 0.50) return SimilarityCategory.SIMILAR;
        return SimilarityCategory.RELATED;
    }

    /**
     * Определение действия по категории.
     */
    private ActionType determineAction(SimilarityCategory category) {
        return switch (category) {
            case EXACT_DUPLICATE -> ActionType.MERGE;
            case SEMANTIC_DUPLICATE -> ActionType.DEPRECATE;
            case HIGHLY_SIMILAR -> ActionType.LINK_AS_RELATED;
            case SIMILAR, RELATED -> ActionType.KEEP_BOTH;
        };
    }

    /**
     * Расчёт уверенности.
     */
    private double calculateConfidence(double score, int reasonsCount) {
        return Math.min(1.0, score * 0.7 + Math.min(0.3, reasonsCount * 0.1));
    }

    /**
     * Конвертация TestCase в Map для шаблона.
     */
    private Map<String, Object> toTestCaseMap(TestCase tc) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", tc.getId().toString());
        map.put("title", tc.getTitle() != null ? tc.getTitle() : "");
        map.put("description", tc.getDescription() != null ? tc.getDescription() : "");
        map.put("type", tc.getType() != null ? tc.getType().name() : "UNKNOWN");
        map.put("priority", tc.getPriority() != null ? tc.getPriority().name() : "MEDIUM");
        map.put("preconditions", tc.getPreconditions() != null ? tc.getPreconditions() : "");
        map.put("expectedResult", tc.getExpectedResult() != null ? tc.getExpectedResult() : "");
        map.put("stepsSummary", getStepsSummary(tc));
        return map;
    }

    /**
     * Извлечение краткого описания шагов.
     */
    private String getStepsSummary(TestCase tc) {
        if (tc.getStepsJson() == null) return "";
        try {
            return tc.getStepsJson().asString();
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Разбиение списка на батчи.
     */
    private <T> List<List<T>> partition(List<T> list, int batchSize) {
        List<List<T>> batches = new ArrayList<>();
        for (int i = 0; i < list.size(); i += batchSize) {
            batches.add(list.subList(i, Math.min(i + batchSize, list.size())));
        }
        return batches;
    }

    /**
     * Отправка события прогресса.
     */
    private void emitProgress(UUID sessionId, ScanProgressEvent.ScanStage stage, int progress,
                              String message, ScanProgressEvent.CurrentTestCase current, List<DuplicatePair> found) {
        progressSink.tryEmitNext(new ScanProgressEvent(sessionId, stage, progress, message, current, found));
    }

    /**
     * Формирование результата.
     */
    private Result buildResult(List<DuplicatePair> pairs, Context context, long durationMs) {
        Map<String, Long> byCategory = pairs.stream()
                .collect(Collectors.groupingBy(p -> p.category().name(), Collectors.counting()));

        String summary = String.format("Найдено %d пар дубликатов из %d тест-кейсов (порог: %.2f)",
                pairs.size(), context.testCaseIds().size(), context.similarityThreshold());

        return new Result(
                true,
                null,
                context.sessionId(),
                pairs,
                context.testCaseIds().size(),
                pairs.size(),
                byCategory,
                summary,
                durationMs
        );
    }

    // ==================== Context & Result ====================

    /**
     * Контекст для обнаружения дубликатов.
     */
    public record Context(
            List<UUID> testCaseIds,
            UUID projectId,
            double similarityThreshold,
            boolean includeActions,
            UUID sessionId
    ) {
        public static Context fromIds(List<UUID> testCaseIds, double threshold, boolean includeActions) {
            return new Context(testCaseIds, null, threshold, includeActions, UUID.randomUUID());
        }

        public static Context withSession(List<UUID> testCaseIds, UUID projectId, double threshold,
                                          boolean includeActions, UUID sessionId) {
            return new Context(testCaseIds, projectId, threshold, includeActions, sessionId);
        }
    }

    /**
     * Результат обнаружения дубликатов.
     */
    public record Result(
            boolean success,
            String error,
            UUID sessionId,
            List<DuplicatePair> duplicatePairs,
            int totalScanned,
            int duplicateCount,
            Map<String, Long> byCategory,
            String summary,
            long durationMs
    ) {
        public static Result error(String error) {
            return new Result(false, error, null, List.of(), 0, 0, Map.of(), "Ошибка: " + error, 0);
        }

        public boolean hasDuplicates() {
            return duplicatePairs != null && !duplicatePairs.isEmpty();
        }
    }

    /**
     * Входные данные для пары тест-кейсов.
     */
    public record TestCasePairInput(TestCase testCaseA, TestCase testCaseB) {
    }
}
