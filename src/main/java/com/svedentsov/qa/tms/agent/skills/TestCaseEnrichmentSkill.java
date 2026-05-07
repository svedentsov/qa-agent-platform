package com.svedentsov.qa.tms.agent.skills;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.support.TestCaseParsingUtil;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.agent.tools.DocumentLoaderTool;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.application.service.EnrichmentProgressService;
import com.svedentsov.qa.tms.application.service.TestCasePersistenceService;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для обогащения существующих тест-кейсов.
 * <p>
 * Анализирует title, description и другие поля тест-кейса,
 * использует контекст из прикреплённых файлов (через DocumentLoaderTool),
 * и генерирует детальные шаги, предусловия и ожидаемые результаты.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseEnrichmentSkill implements AgentSkill<TestCaseEnrichmentSkill.Context> {

    public static final String NAME = "test-case-enrichment";
    private static final String TEMPLATE_NAME = "test-case-enrichment";
    private static final int MAX_LINKED_DOCUMENTS = 3;
    private static final int MAX_LINKED_DOCUMENT_TOTAL_CHARS = 12_000;
    private static final int MAX_LINKED_DOCUMENT_CHARS = 4_000;
    private static final int SNIPPET_TARGET_CHARS = 1_200;
    private static final Set<String> STOP_WORDS = Set.of(
            "the", "and", "for", "with", "from", "that", "this", "then", "when",
            "для", "или", "при", "как", "что", "это", "его", "она", "они", "тест", "кейс",
            "проверка", "сценарий", "позитивный", "негативный"
    );

    /**
     * Максимальное количество попыток генерации при невалидном формате ответа.
     */
    private static final int MAX_RETRIES = 3;

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final TestCaseRepository testCaseRepository;
    private final TestCasePersistenceService persistenceService;
    private final EnrichmentProgressService progressService;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Обогащает существующий тест-кейс детальными шагами на основе контекста из прикреплённых файлов";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(DocumentLoaderTool.NAME);
    }

    @Override
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        // Получаем DocumentLoaderTool из реестра
        @SuppressWarnings("unchecked")
        AgentTool<UUID, List<Document>> docLoaderTool =
                (AgentTool<UUID, List<Document>>) tools.get(DocumentLoaderTool.NAME);

        if (docLoaderTool == null) {
            return Mono.just(AgentSkillResult.failure(NAME, "DocumentLoaderTool not available"));
        }

        String sessionId = context.sessionId();

        return enrichTestCases(context, docLoaderTool)
                .map(testCases -> buildResult(testCases, sessionId))
                .onErrorResume(e -> {
                    log.error("TestCaseEnrichmentSkill failed: {}", e.getMessage(), e);
                    return Mono.just(AgentSkillResult.failure(NAME, "Enrichment failed: " + e.getMessage()));
                });
    }

    /**
     * Обогащает тест-кейсы детальными шагами.
     */
    private Mono<List<TestCase>> enrichTestCases(
            Context context,
            AgentTool<UUID, List<Document>> docLoaderTool) {

        List<UUID> testCaseIds = context.testCaseIds();
        String sessionId = context.sessionId();
        UUID projectId = context.projectId();

        log.info("TestCaseEnrichmentSkill: обогащение {} тест-кейсов (session={})", testCaseIds.size(), sessionId);

        // Сбрасываем прогресс и запускаем сессию обогащения
        return persistenceService.resetProgress(testCaseIds)
                .then(Mono.fromRunnable(() -> progressService.startEnrichmentSession(sessionId, projectId, testCaseIds)))
                .thenMany(Flux.fromIterable(testCaseIds)
                        .index()
                        .concatMap(tuple -> {
                            long index = tuple.getT1();
                            UUID testCaseId = tuple.getT2();

                            return enrichSingleTestCaseWithContext(testCaseId, docLoaderTool, index + 1, testCaseIds.size(), sessionId)
                                    .timeout(java.time.Duration.ofMinutes(2))
                                    .doOnError(e -> log.error("[{}/{}] Ошибка при обработке {}: {}",
                                            index + 1, testCaseIds.size(), testCaseId, e.getMessage()))
                                    .onErrorResume(e -> {
                                        log.warn("[{}/{}] Пропускаем тест-кейс {} из-за ошибки", index + 1, testCaseIds.size(), testCaseId);
                                        // Отправляем событие ошибки
                                        return testCaseRepository.findById(testCaseId)
                                                .doOnNext(tc -> progressService.updateProgress(sessionId, testCaseId, tc.getTitle(), "FAILED"))
                                                .then(Mono.empty());
                                    });
                        }))
                .collectList()
                .doOnNext(saved -> log.info("Успешно обогащено {} тест-кейсов из {}",
                        saved.size(), testCaseIds.size()))
                .doOnTerminate(() -> progressService.completeSession(sessionId));
    }

    /**
     * Обогащает один тест-кейс с отправкой событий прогресса.
     * <p>
     * Этапы прогресса:
     * - 10%: Начало обработки
     * - 25%: Документы загружены
     * - 50%: Запрос к LLM отправлен
     * - 75%: Ответ LLM получен, парсинг
     * - 90%: Сохранение в БД
     * - 100%: Завершено
     */
    private Mono<TestCase> enrichSingleTestCaseWithContext(
            UUID testCaseId,
            AgentTool<UUID, List<Document>> docLoaderTool,
            long index,
            long total,
            String sessionId) {

        return testCaseRepository.findById(testCaseId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Test case not found: " + testCaseId)))
                .flatMap(testCase -> {
                    String testCaseTitle = testCase.getTitle();
                    log.info("[{}/{}] Обработка тест-кейса: {} ('{}')", index, total, testCaseId, testCaseTitle);

                    // Отправляем событие начала обработки (10%)
                    progressService.updateProgress(sessionId, testCaseId, testCaseTitle, "PROCESSING", 10);

                    // Небольшая задержка для отображения начального прогресса
                    return Mono.delay(java.time.Duration.ofMillis(100))
                            .then(Mono.defer(() -> {
                                // Загружаем связанные документы через Tool
                                Mono<List<Document>> docsMono;
                                if (docLoaderTool instanceof DocumentLoaderTool dlTool) {
                                    docsMono = dlTool.execute(testCaseId, testCaseTitle);
                                } else {
                                    docsMono = docLoaderTool.execute(testCaseId);
                                }
                                return docsMono;
                            }))
                            .flatMap(documents -> {
                                // Документы загружены (25%)
                                progressService.updateProgress(sessionId, testCaseId, testCaseTitle, "PROCESSING", 25);

                                // Строим параметры для шаблона и вызываем LLM с retry
                                Map<String, Object> templateParams = buildTemplateParams(testCase, documents);

                                // Небольшая задержка перед вызовом LLM
                                return Mono.delay(java.time.Duration.ofMillis(100))
                                        .then(Mono.defer(() -> {
                                            // Запрос к LLM отправлен (50%)
                                            progressService.updateProgress(sessionId, testCaseId, testCaseTitle, "PROCESSING", 50);

                                            // Измеряем время генерации
                                            long startTime = System.currentTimeMillis();
                                            return callLlmWithRetry(templateParams, testCaseTitle)
                                                    .flatMap(result -> {
                                                        long durationMs = System.currentTimeMillis() - startTime;

                                                        // Ответ LLM получен, парсинг (75%)
                                                        progressService.updateProgress(sessionId, testCaseId, testCaseTitle, "PROCESSING", 75);

                                                        if (result.data() == null) {
                                                            log.info("[{}/{}] Тест-кейс '{}' не изменён (пустой ответ LLM после {} попыток)",
                                                                    index, total, testCaseTitle, MAX_RETRIES);
                                                            // Отправляем событие ошибки (без изменения)
                                                            progressService.updateProgress(sessionId, testCaseId, testCaseTitle, "FAILED");
                                                            return Mono.just(testCase);
                                                        }
                                                        log.info("[{}/{}] Тест-кейс '{}': LLM call completed (tokens: {}/{}, duration: {}ms)",
                                                                index, total, testCaseTitle, result.inputTokens(), result.outputTokens(), durationMs);

                                                        // Небольшая задержка перед сохранением
                                                        return Mono.delay(java.time.Duration.ofMillis(100))
                                                                .then(Mono.defer(() -> {
                                                                    // Сохранение в БД (90%)
                                                                    progressService.updateProgress(sessionId, testCaseId, testCaseTitle, "PROCESSING", 90);

                                                                    return persistenceService.updateTestCaseWithTokensAndDuration(
                                                                                    testCaseId, result.data(), result.inputTokens(), result.outputTokens(), durationMs)
                                                                            .doOnSuccess(saved -> {
                                                                                // Отправляем событие успешного завершения (100%)
                                                                                progressService.updateProgress(sessionId, testCaseId, testCaseTitle, "COMPLETED");
                                                                            });
                                                                }));
                                                    });
                                        }));
                            });
                });
    }

    /**
     * Обогащает один тест-кейс (без отправки событий прогресса).
     */
    private Mono<TestCase> enrichSingleTestCase(
            UUID testCaseId,
            AgentTool<UUID, List<Document>> docLoaderTool,
            long index,
            long total) {

        return testCaseRepository.findById(testCaseId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Test case not found: " + testCaseId)))
                .flatMap(testCase -> {
                    String testCaseTitle = testCase.getTitle();
                    log.info("[{}/{}] Обработка тест-кейса: {} ('{}')", index, total, testCaseId, testCaseTitle);

                    // Загружаем связанные документы через Tool
                    Mono<List<Document>> docsMono;
                    if (docLoaderTool instanceof DocumentLoaderTool dlTool) {
                        docsMono = dlTool.execute(testCaseId, testCaseTitle);
                    } else {
                        docsMono = docLoaderTool.execute(testCaseId);
                    }

                    return docsMono.flatMap(documents -> {
                        Map<String, Object> templateParams = buildTemplateParams(testCase, documents);
                        long startTime = System.currentTimeMillis();
                        return callLlmWithRetry(templateParams, testCaseTitle)
                                .flatMap(result -> {
                                    long durationMs = System.currentTimeMillis() - startTime;
                                    if (result.data() == null) {
                                        log.info("[{}/{}] Тест-кейс '{}' не изменён (пустой ответ LLM после {} попыток)",
                                                index, total, testCaseTitle, MAX_RETRIES);
                                        return Mono.just(testCase);
                                    }
                                    log.info("[{}/{}] Тест-кейс '{}': LLM call completed (tokens: {}/{}, duration: {}ms)",
                                            index, total, testCaseTitle, result.inputTokens(), result.outputTokens(), durationMs);
                                    return persistenceService.updateTestCaseWithTokensAndDuration(
                                            testCaseId, result.data(), result.inputTokens(), result.outputTokens(), durationMs);
                                });
                    });
                });
    }

    /**
     * Вызывает LLM с механизмом retry при невалидном формате ответа.
     * <p>
     * Пробует получить валидный ответ до MAX_RETRIES раз.
     * Валидный ответ должен содержать steps как массив объектов с полями step и expectedResult.
     *
     * @param templateParams параметры для шаблона
     * @param testCaseTitle  заголовок тест-кейса (для логирования)
     * @return данные обогащения с токенами или null data, если не удалось получить валидный ответ
     */
    private Mono<EnrichmentResult> callLlmWithRetry(
            Map<String, Object> templateParams,
            String testCaseTitle) {

        return attemptLlmCall(templateParams, testCaseTitle, 1);
    }

    /**
     * Рекурсивный метод для попытки вызова LLM.
     * Возвращает данные обогащения вместе с информацией о токенах.
     */
    private Mono<EnrichmentResult> attemptLlmCall(
            Map<String, Object> templateParams,
            String testCaseTitle,
            int attempt) {

        return llmClient.callWithTemplateForJsonWithTokenUsage(TEMPLATE_NAME, templateParams, ModelCapability.BALANCED)
                .map(response -> {
                    TestCasePersistenceService.EnrichedTestCaseData data = parseEnrichmentResponse(response.text());
                    return new EnrichmentResult(data, response.promptTokens(), response.completionTokens(), 0L);
                })
                .flatMap(result -> {
                    if (result.data() != null) {
                        // Валидный ответ получен
                        if (attempt > 1) {
                            log.info("Получен валидный ответ на попытке {} для тест-кейса '{}' (tokens: {}/{})",
                                    attempt, testCaseTitle, result.inputTokens(), result.outputTokens());
                        }
                        return Mono.just(result);
                    }

                    // Ответ невалидный - пробуем снова если есть попытки
                    if (attempt < MAX_RETRIES) {
                        log.warn("[Попытка {}/{}] Невалидный формат ответа LLM для тест-кейса '{}', повторяем запрос...", attempt, MAX_RETRIES, testCaseTitle);

                        // Добавляем подсказку в параметры для следующей попытки
                        Map<String, Object> enhancedParams = new HashMap<>(templateParams);
                        enhancedParams.put("retryHint", """
                                ВАЖНО: Предыдущий ответ был в неверном формате!
                                - steps ДОЛЖЕН быть массивом ОБЪЕКТОВ, не строк!
                                - Каждый элемент steps должен иметь поля "order", "action" и "expectedResult"
                                - ПРИМЕР ВЕРНОГО ФОРМАТА:
                                  "steps": [{"order": 1, "action": "Нажать кнопку Войти", "expectedResult": "Открылась главная страница"}]
                                - НЕВЕРНЫЙ ФОРМАТ: "steps": ["Шаг 1", "Шаг 2"]
                                """);

                        return attemptLlmCall(enhancedParams, testCaseTitle, attempt + 1);
                    }

                    // Исчерпаны все попытки
                    log.warn("Исчерпаны все {} попыток для тест-кейса '{}'. Последний ответ был невалидным.", MAX_RETRIES, testCaseTitle);
                    return Mono.just(new EnrichmentResult(null, 0, 0, 0L));
                })
                .onErrorResume(e -> {
                    if (attempt < MAX_RETRIES) {
                        log.warn("[Попытка {}/{}] Ошибка LLM для тест-кейса '{}': {}. Повторяем...", attempt, MAX_RETRIES, testCaseTitle, e.getMessage());
                        return attemptLlmCall(templateParams, testCaseTitle, attempt + 1);
                    }
                    log.error("Исчерпаны все {} попыток для тест-кейса '{}'. Последняя ошибка: {}",
                            MAX_RETRIES, testCaseTitle, e.getMessage());
                    return Mono.just(new EnrichmentResult(null, 0, 0, 0L));
                });
    }

    /**
     * Результат обогащения с информацией о токенах и времени генерации.
     */
    private record EnrichmentResult(
            TestCasePersistenceService.EnrichedTestCaseData data,
            long inputTokens,
            long outputTokens,
            long durationMs
    ) {
    }

    /**
     * Строит параметры для FTL-шаблона.
     */
    private Map<String, Object> buildTemplateParams(TestCase testCase, List<Document> documents) {
        Map<String, Object> params = new HashMap<>();

        params.put("testCaseTitle", testCase.getTitle() != null ? testCase.getTitle() : "");
        params.put("testCaseDescription", testCase.getDescription() != null ? testCase.getDescription() : "");
        params.put("testCasePreconditions", testCase.getPreconditions() != null ? testCase.getPreconditions() : "");
        params.put("testCaseExpectedResult", testCase.getExpectedResult() != null ? testCase.getExpectedResult() : "");

        // Парсим существующие шаги
        List<TestCaseStep> existingSteps = parseExistingSteps(testCase);
        params.put("existingSteps", existingSteps);

        // Добавляем только релевантные фрагменты связанных документов.
        params.put("linkedDocuments", prepareLinkedDocumentsForPrompt(testCase, existingSteps, documents));

        return params;
    }

    List<Document> prepareLinkedDocumentsForPrompt(
            TestCase testCase,
            List<TestCaseStep> existingSteps,
            List<Document> documents) {

        if (documents == null || documents.isEmpty()) {
            return List.of();
        }

        Set<String> searchTerms = buildSearchTerms(testCase, existingSteps);
        List<Document> prepared = new ArrayList<>();
        int remainingChars = MAX_LINKED_DOCUMENT_TOTAL_CHARS;

        for (Document document : documents.stream().limit(MAX_LINKED_DOCUMENTS).toList()) {
            if (remainingChars <= 0) {
                break;
            }

            String originalText = normalizeDocumentText(document.getText());
            if (originalText.isBlank()) {
                continue;
            }

            int documentBudget = Math.min(MAX_LINKED_DOCUMENT_CHARS, remainingChars);
            String excerpt = selectRelevantExcerpt(originalText, searchTerms, documentBudget);
            Map<String, Object> metadata = new HashMap<>(document.getMetadata());
            metadata.put("original_length", originalText.length());
            metadata.put("excerpt_length", excerpt.length());
            metadata.put("excerpted", excerpt.length() < originalText.length());
            metadata.put("selection_mode", searchTerms.isEmpty() ? "leading" : "keyword");

            prepared.add(new Document(excerpt, metadata));
            remainingChars -= excerpt.length();
        }

        return prepared;
    }

    private Set<String> buildSearchTerms(TestCase testCase, List<TestCaseStep> existingSteps) {
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        collectTerms(terms, testCase.getTitle());
        collectTerms(terms, testCase.getDescription());
        collectTerms(terms, testCase.getPreconditions());
        collectTerms(terms, testCase.getExpectedResult());
        if (existingSteps != null) {
            for (TestCaseStep step : existingSteps) {
                collectTerms(terms, step.action());
                collectTerms(terms, step.expectedResult());
            }
        }
        return terms;
    }

    private void collectTerms(Set<String> terms, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("[\\p{L}\\p{N}_-]{3,}")
                .matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String token = matcher.group();
            addTerm(terms, token);
            for (String part : token.split("[_-]")) {
                addTerm(terms, part);
            }
        }
    }

    private void addTerm(Set<String> terms, String term) {
        if (term.length() >= 3 && !STOP_WORDS.contains(term)) {
            terms.add(term);
        }
    }

    private String selectRelevantExcerpt(String text, Set<String> searchTerms, int maxChars) {
        if (text.length() <= maxChars) {
            return text;
        }
        if (searchTerms == null || searchTerms.isEmpty()) {
            return limitText(text, maxChars);
        }

        List<String> chunks = splitIntoChunks(text);
        List<ScoredChunk> scoredChunks = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            int score = scoreChunk(chunks.get(i), searchTerms);
            if (score > 0) {
                scoredChunks.add(new ScoredChunk(i, chunks.get(i), score));
            }
        }

        if (scoredChunks.isEmpty()) {
            return limitText(text, maxChars);
        }

        List<ScoredChunk> selected = scoredChunks.stream()
                .sorted(Comparator.comparingInt(ScoredChunk::score).reversed()
                        .thenComparingInt(ScoredChunk::index))
                .limit(6)
                .sorted(Comparator.comparingInt(ScoredChunk::index))
                .toList();

        StringBuilder excerpt = new StringBuilder();
        for (ScoredChunk chunk : selected) {
            String separator = excerpt.isEmpty() ? "" : "\n\n...\n\n";
            int nextLength = excerpt.length() + separator.length() + chunk.text().length();
            if (nextLength > maxChars) {
                int remaining = maxChars - excerpt.length() - separator.length();
                if (remaining > 120) {
                    excerpt.append(separator).append(limitText(chunk.text(), remaining));
                }
                break;
            }
            excerpt.append(separator).append(chunk.text());
        }

        return excerpt.isEmpty() ? limitText(text, maxChars) : excerpt.toString();
    }

    private List<String> splitIntoChunks(String text) {
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        for (String paragraph : text.split("\\R{2,}")) {
            String normalizedParagraph = paragraph.trim();
            if (normalizedParagraph.isBlank()) {
                continue;
            }

            if (normalizedParagraph.length() > SNIPPET_TARGET_CHARS) {
                flushChunk(chunks, current);
                for (int start = 0; start < normalizedParagraph.length(); start += SNIPPET_TARGET_CHARS) {
                    chunks.add(normalizedParagraph.substring(start, Math.min(normalizedParagraph.length(), start + SNIPPET_TARGET_CHARS)).trim());
                }
                continue;
            }

            if (current.length() + normalizedParagraph.length() + 2 > SNIPPET_TARGET_CHARS) {
                flushChunk(chunks, current);
            }

            if (!current.isEmpty()) {
                current.append("\n\n");
            }
            current.append(normalizedParagraph);
        }

        flushChunk(chunks, current);
        return chunks;
    }

    private void flushChunk(List<String> chunks, StringBuilder current) {
        if (!current.isEmpty()) {
            chunks.add(current.toString());
            current.setLength(0);
        }
    }

    private int scoreChunk(String chunk, Set<String> searchTerms) {
        String lower = chunk.toLowerCase(Locale.ROOT);
        int score = 0;
        for (String term : searchTerms) {
            score += countOccurrences(lower, term);
        }
        return score;
    }

    private int countOccurrences(String value, String term) {
        int count = 0;
        int index = value.indexOf(term);
        while (index >= 0) {
            count++;
            index = value.indexOf(term, index + term.length());
        }
        return count;
    }

    private String normalizeDocumentText(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("[ \\t\\u00A0]+", " ")
                .replaceAll("(\\r?\\n){3,}", "\n\n")
                .trim();
    }

    private String limitText(String text, int maxChars) {
        if (text.length() <= maxChars) {
            return text;
        }
        return text.substring(0, Math.max(0, maxChars - 20)).trim() + "\n...[truncated]";
    }

    private record ScoredChunk(int index, String text, int score) {
    }

    /**
     * Парсит существующие шаги тест-кейса.
     */
    private List<TestCaseStep> parseExistingSteps(TestCase testCase) {
        if (testCase.getStepsJson() == null) {
            return List.of();
        }
        return TestCaseParsingUtil.parseStepsFromJson(testCase.getStepsJson().asString(), objectMapper);
    }

    /**
     * Парсит ответ LLM в данные обогащения.
     */
    @SuppressWarnings("unchecked")
    private TestCasePersistenceService.EnrichedTestCaseData parseEnrichmentResponse(String jsonResponse) {
        try {
            // Проверяем на пустой ответ
            if (jsonResponse == null || jsonResponse.isBlank()) {
                log.debug("LLM вернул пустой ответ");
                return null;
            }

            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не найден JSON блок в ответе LLM. Ответ: {}", jsonResponse.length() > 200 ? jsonResponse.substring(0, 200) + "..." : jsonResponse);
                return null;
            }

            Map<String, Object> tcData;

            // Обрабатываем случай когда LLM вернул массив вместо объекта
            if (cleanedJson.trim().startsWith("[")) {
                // Сначала пробуем распарсить как массив (тип элементов неизвестен)
                try {
                    List<?> dataArray = objectMapper.readValue(cleanedJson, new TypeReference<>() {
                    });
                    if (dataArray.isEmpty()) {
                        log.warn("LLM вернул пустой массив");
                        return null;
                    }

                    // Проверяем тип первого элемента
                    Object firstElement = dataArray.get(0);
                    if (firstElement instanceof Map) {
                        // Это массив объектов - берём первый элемент
                        @SuppressWarnings("unchecked")
                        Map<String, Object> firstMap = (Map<String, Object>) firstElement;
                        tcData = firstMap;
                        log.debug("LLM вернул массив объектов, берём первый элемент");
                    } else {
                        // Это массив строк или других примитивов - неверный формат
                        log.warn("LLM вернул массив {} вместо объекта. Первый элемент: {}",
                                firstElement.getClass().getSimpleName(), firstElement);
                        return null;
                    }
                } catch (Exception e) {
                    log.warn("Ошибка парсинга массива от LLM: {}", e.getMessage());
                    return null;
                }
            } else {
                tcData = objectMapper.readValue(cleanedJson, new TypeReference<>() {
                });
            }

            // Парсинг полей с использованием утилит
            String description = (String) tcData.get("description");
            String preconditions = TestCaseParsingUtil.parsePreconditions(tcData.get("preconditions"));
            List<TestCaseStep> steps = TestCaseParsingUtil.parseSteps(tcData.get("steps"));
            String expectedResult = TestCaseParsingUtil.extractExpectedResult(tcData);

            // Если нет шагов - считаем что обогащение не удалось
            if (steps.isEmpty()) {
                log.debug("LLM не вернул шаги для обогащения");
                return null;
            }

            return TestCasePersistenceService.EnrichedTestCaseData.full(
                    description,
                    preconditions,
                    steps,
                    expectedResult
            );

        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            return null;
        }
    }

    // ==================== Result Building ====================

    private AgentSkillResult buildResult(List<TestCase> testCases, String sessionId) {
        if (testCases == null) {
            testCases = List.of();
        }

        String summary = String.format("Обогащено %d тест-кейсов", testCases.size());

        List<UUID> testCaseIds = testCases.stream()
                .map(TestCase::getId)
                .toList();

        return AgentSkillResult.success(NAME, Map.of(
                "testCaseIds", testCaseIds,
                "count", testCases.size(),
                "summary", summary,
                "sessionId", sessionId
        ));
    }

    // ==================== Context & Result ====================

    /**
     * Контекст для обогащения тест-кейсов.
     */
    public record Context(
            List<UUID> testCaseIds,
            String sessionId,
            UUID projectId
    ) {
        /**
         * Создаёт контекст из списка ID тест-кейсов.
         */
        public static Context fromIds(List<UUID> testCaseIds) {
            return new Context(testCaseIds, UUID.randomUUID().toString(), null);
        }

        /**
         * Создаёт контекст с указанием проекта.
         */
        public static Context fromIdsWithProject(List<UUID> testCaseIds, UUID projectId) {
            return new Context(testCaseIds, UUID.randomUUID().toString(), projectId);
        }

        /**
         * Создаёт контекст из Map (для совместимости с AgentContext).
         */
        @SuppressWarnings("unchecked")
        public static Context fromMap(Map<String, Object> map) {
            List<String> idsStr = (List<String>) map.get("testCaseIds");
            if (idsStr == null || idsStr.isEmpty()) {
                throw new IllegalArgumentException("testCaseIds is required");
            }
            List<UUID> testCaseIds = idsStr.stream()
                    .map(UUID::fromString)
                    .toList();

            String sessionId = (String) map.get("sessionId");
            if (sessionId == null || sessionId.isBlank()) {
                sessionId = UUID.randomUUID().toString();
            }

            String projectIdStr = (String) map.get("projectId");
            UUID projectId = projectIdStr != null ? UUID.fromString(projectIdStr) : null;

            return new Context(testCaseIds, sessionId, projectId);
        }
    }
}
