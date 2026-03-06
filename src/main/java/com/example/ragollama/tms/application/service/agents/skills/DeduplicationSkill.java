package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.TestCaseLoaderTool;
import com.example.ragollama.tms.application.service.agents.tools.TextSimilarityTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для поиска дубликатов тест-кейсов.
 * <p>
 * Комбинирует:
 * - TestCaseLoaderTool для загрузки тест-кейсов
 * - TextSimilarityTool для расчёта схожести
 * - LLM для семантического анализа (опционально)
 * <p>
 * В отличие от SimilarityDetectionSkill, этот Skill фокусируется
 * именно на поиске дубликатов и предлагает действия по их обработке.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeduplicationSkill implements AgentSkill<DeduplicationSkill.Context, DeduplicationSkill.Result> {

    public static final String NAME = "deduplication";

    private final UnifiedLlmClient llmClient;

    // Пороги схожести для определения дубликатов
    private static final double DUPLICATE_THRESHOLD = 0.85;
    private static final double POTENTIAL_DUPLICATE_THRESHOLD = 0.70;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Находит дубликаты тест-кейсов и предлагает действия по их обработке";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(
                TextSimilarityTool.NAME,
                TestCaseLoaderTool.NAME
        );
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        // Проверяем наличие необходимых инструментов
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        TextSimilarityTool similarityTool = (TextSimilarityTool) tools.get(TextSimilarityTool.NAME);
        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);

        // Загружаем исходный тест-кейс
        return loaderTool.execute(TestCaseLoaderTool.Input.single(context.testCaseId()))
                .flatMap(sourceOutput -> {
                    if (!sourceOutput.success()) {
                        return Mono.just(Result.error(sourceOutput.error()));
                    }

                    TestCase sourceTestCase = sourceOutput.testCase();

                    // Загружаем кандидатов для сравнения
                    return loadCandidates(loaderTool, context, sourceTestCase)
                            .flatMap(candidates -> findDuplicates(
                                    sourceTestCase,
                                    candidates,
                                    similarityTool,
                                    context
                            ));
                });
    }

    /**
     * Загружает кандидатов для сравнения.
     */
    private Mono<List<TestCase>> loadCandidates(
            TestCaseLoaderTool loaderTool,
            Context context,
            TestCase sourceTestCase) {

        TestCaseLoaderTool.Input input;
        if (context.projectId() != null) {
            input = TestCaseLoaderTool.Input.byProjectExcluding(context.projectId(), sourceTestCase.getId());
        } else {
            input = TestCaseLoaderTool.Input.all(context.maxCandidates());
        }

        return loaderTool.execute(input)
                .map(output -> output.hasTestCases() ? output.testCases() : List.<TestCase>of());
    }

    /**
     * Находит дубликаты среди кандидатов.
     */
    private Mono<Result> findDuplicates(
            TestCase source,
            List<TestCase> candidates,
            TextSimilarityTool similarityTool,
            Context context) {

        List<DuplicateInfo> duplicates = new ArrayList<>();
        List<DuplicateInfo> potentialDuplicates = new ArrayList<>();

        for (TestCase candidate : candidates) {
            // Рассчитываем схожесть
            double titleSimilarity = calculateTitleSimilarity(source, candidate, similarityTool);
            double contentSimilarity = calculateContentSimilarity(source, candidate, similarityTool);
            double overallSimilarity = titleSimilarity * 0.4 + contentSimilarity * 0.6;

            DuplicateInfo info = new DuplicateInfo(
                    candidate.getId(),
                    candidate.getTitle(),
                    candidate.getStatus(),
                    candidate.getPriority(),
                    overallSimilarity,
                    titleSimilarity,
                    contentSimilarity,
                    determineDuplicateType(overallSimilarity)
            );

            if (overallSimilarity >= DUPLICATE_THRESHOLD) {
                duplicates.add(info);
            } else if (overallSimilarity >= POTENTIAL_DUPLICATE_THRESHOLD) {
                potentialDuplicates.add(info);
            }
        }

        // Сортируем по убыванию схожести
        duplicates.sort((a, b) -> Double.compare(b.overallSimilarity(), a.overallSimilarity()));
        potentialDuplicates.sort((a, b) -> Double.compare(b.overallSimilarity(), a.overallSimilarity()));

        // Ограничиваем количество результатов
        List<DuplicateInfo> topDuplicates = duplicates.stream()
                .limit(context.maxResults())
                .toList();
        List<DuplicateInfo> topPotential = potentialDuplicates.stream()
                .limit(context.maxResults() - topDuplicates.size())
                .toList();

        // Генерируем рекомендации
        List<DuplicateAction> actions = generateActions(topDuplicates, topPotential);

        // Опционально: AI-анализ
        if (context.useAiAnalysis() && !topDuplicates.isEmpty()) {
            return enhanceWithAI(source, topDuplicates, topPotential)
                    .map(aiResult -> buildResult(
                            topDuplicates,
                            topPotential,
                            candidates.size(),
                            actions,
                            aiResult
                    ));
        }

        return Mono.just(buildResult(topDuplicates, topPotential, candidates.size(), actions, null));
    }

    /**
     * Рассчитывает схожесть заголовков.
     */
    private double calculateTitleSimilarity(
            TestCase source,
            TestCase candidate,
            TextSimilarityTool similarityTool) {

        if (source.getTitle() == null || candidate.getTitle() == null) {
            return 0;
        }

        return similarityTool.execute(
                        TextSimilarityTool.Input.of(source.getTitle(), candidate.getTitle())
                ).map(TextSimilarityTool.Output::similarity)
                .defaultIfEmpty(0.0)
                .block();
    }

    /**
     * Рассчитывает схожесть контента (описание + шаги).
     */
    private double calculateContentSimilarity(
            TestCase source,
            TestCase candidate,
            TextSimilarityTool similarityTool) {

        String sourceContent = buildContent(source);
        String candidateContent = buildContent(candidate);

        if (sourceContent.isBlank() || candidateContent.isBlank()) {
            return 0;
        }

        return similarityTool.execute(
                        TextSimilarityTool.Input.of(sourceContent, candidateContent)
                ).map(TextSimilarityTool.Output::similarity)
                .defaultIfEmpty(0.0)
                .block();
    }

    /**
     * Строит контент для сравнения.
     */
    private String buildContent(TestCase testCase) {
        StringBuilder sb = new StringBuilder();

        if (testCase.getDescription() != null) {
            sb.append(testCase.getDescription()).append(" ");
        }
        if (testCase.getPreconditions() != null) {
            sb.append(testCase.getPreconditions()).append(" ");
        }
        if (testCase.getExpectedResult() != null) {
            sb.append(testCase.getExpectedResult());
        }

        return sb.toString();
    }

    /**
     * Определяет тип дубликата.
     */
    private DuplicateType determineDuplicateType(double similarity) {
        if (similarity >= 0.95) {
            return DuplicateType.EXACT_DUPLICATE;
        } else if (similarity >= DUPLICATE_THRESHOLD) {
            return DuplicateType.DUPLICATE;
        } else if (similarity >= POTENTIAL_DUPLICATE_THRESHOLD) {
            return DuplicateType.POTENTIAL_DUPLICATE;
        } else {
            return DuplicateType.SIMILAR;
        }
    }

    /**
     * Генерирует действия по обработке дубликатов.
     */
    private List<DuplicateAction> generateActions(
            List<DuplicateInfo> duplicates,
            List<DuplicateInfo> potentialDuplicates) {

        List<DuplicateAction> actions = new ArrayList<>();

        if (!duplicates.isEmpty()) {
            actions.add(new DuplicateAction(
                    "merge",
                    "Объединить дубликаты",
                    "MERGE",
                    duplicates.stream().map(DuplicateInfo::testCaseId).toList()
            ));

            actions.add(new DuplicateAction(
                    "archive",
                    "Архивировать дубликаты",
                    "ARCHIVE",
                    duplicates.stream().map(DuplicateInfo::testCaseId).toList()
            ));
        }

        if (!potentialDuplicates.isEmpty()) {
            actions.add(new DuplicateAction(
                    "review",
                    "Проверить потенциальные дубликаты",
                    "REVIEW",
                    potentialDuplicates.stream().map(DuplicateInfo::testCaseId).toList()
            ));
        }

        return actions;
    }

    /**
     * Улучшает результаты с помощью AI.
     */
    private Mono<Map<String, Object>> enhanceWithAI(
            TestCase source,
            List<DuplicateInfo> duplicates,
            List<DuplicateInfo> potentialDuplicates) {

        String prompt = buildAIPrompt(source, duplicates, potentialDuplicates);

        return llmClient.call(prompt)
                .map(this::parseAIResponse)
                .onErrorResume(e -> {
                    log.warn("AI enhancement failed for deduplication", e);
                    return Mono.just(Map.of("aiError", e.getMessage()));
                });
    }

    /**
     * Строит промпт для AI.
     */
    private String buildAIPrompt(
            TestCase source,
            List<DuplicateInfo> duplicates,
            List<DuplicateInfo> potentialDuplicates) {

        StringBuilder prompt = new StringBuilder();
        prompt.append("Проанализируй дубликаты тест-кейса:\n\n");

        prompt.append("## Исходный тест-кейс\n");
        prompt.append("**Название:** ").append(source.getTitle()).append("\n");
        prompt.append("**Описание:** ").append(safeStr(source.getDescription())).append("\n\n");

        prompt.append("## Найденные дубликаты\n");
        for (int i = 0; i < duplicates.size(); i++) {
            DuplicateInfo d = duplicates.get(i);
            prompt.append(i + 1).append(". **").append(d.testCaseTitle())
                    .append("** (схожесть: ").append(String.format("%.0f%%", d.overallSimilarity() * 100))
                    .append(")\n");
        }

        prompt.append("\n## Задача\n");
        prompt.append("Для каждого дубликата укажи рекомендуемое действие:\n");
        prompt.append("- MERGE - объединить с исходным\n");
        prompt.append("- ARCHIVE - архивировать как дубликат\n");
        prompt.append("- KEEP - оставить как отдельный тест-кейс\n\n");

        prompt.append("Ответ в формате JSON:\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"recommendations\": [\n");
        prompt.append("    {\"index\": 1, \"action\": \"MERGE|ARCHIVE|KEEP\", \"reason\": \"причина\"}\n");
        prompt.append("  ],\n");
        prompt.append("  \"summary\": \"Общая рекомендация\"\n");
        prompt.append("}\n");
        prompt.append("```\n");

        return prompt.toString();
    }

    /**
     * Парсит ответ AI.
     */
    private Map<String, Object> parseAIResponse(String response) {
        Map<String, Object> result = new HashMap<>();
        result.put("aiAnalyzed", true);

        try {
            String json = response;
            if (json.contains("```json")) {
                json = json.substring(json.indexOf("```json") + 7, json.lastIndexOf("```"));
            }

            // Простой парсинг summary
            result.put("summary", extractString(json, "summary", ""));
        } catch (Exception e) {
            log.warn("Failed to parse AI response", e);
            result.put("aiError", e.getMessage());
        }

        return result;
    }

    private String extractString(String json, String key, String defaultValue) {
        try {
            String pattern = "\"" + key + "\":";
            int start = json.indexOf(pattern);
            if (start < 0) return defaultValue;
            start = json.indexOf("\"", start + pattern.length());
            if (start < 0) return defaultValue;
            start++;
            int end = json.indexOf("\"", start);
            if (end < 0) return defaultValue;
            return json.substring(start, end);
        } catch (Exception e) {
            return defaultValue;
        }
    }

    /**
     * Строит финальный результат.
     */
    private Result buildResult(
            List<DuplicateInfo> duplicates,
            List<DuplicateInfo> potentialDuplicates,
            int totalAnalyzed,
            List<DuplicateAction> actions,
            Map<String, Object> aiAnalysis) {

        List<DuplicateInfo> allDuplicates = new ArrayList<>(duplicates);
        allDuplicates.addAll(potentialDuplicates);

        return new Result(
                true,
                null,
                duplicates,
                potentialDuplicates,
                allDuplicates,
                totalAnalyzed,
                duplicates.size(),
                potentialDuplicates.size(),
                actions,
                generateSummary(duplicates.size(), potentialDuplicates.size()),
                aiAnalysis
        );
    }

    /**
     * Генерирует сводку.
     */
    private String generateSummary(int duplicateCount, int potentialCount) {
        if (duplicateCount == 0 && potentialCount == 0) {
            return "Дубликаты не найдены";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Найдено ").append(duplicateCount).append(" дубликатов");
        if (potentialCount > 0) {
            sb.append(" и ").append(potentialCount).append(" потенциальных дубликатов");
        }
        return sb.toString();
    }

    private String safeStr(Object value) {
        return value != null ? value.toString() : "";
    }

    // ==================== Enums & Data Classes ====================

    /**
     * Тип дубликата.
     */
    public enum DuplicateType {
        EXACT_DUPLICATE,    // Точный дубликат (>=95%)
        DUPLICATE,          // Дубликат (>=85%)
        POTENTIAL_DUPLICATE, // Потенциальный дубликат (>=70%)
        SIMILAR             // Похожий (<70%)
    }

    /**
     * Информация о дубликате.
     */
    public record DuplicateInfo(
            UUID testCaseId,
            String testCaseTitle,
            Object status,
            Object priority,
            double overallSimilarity,
            double titleSimilarity,
            double contentSimilarity,
            DuplicateType type
    ) {
        public boolean isExactDuplicate() {
            return type == DuplicateType.EXACT_DUPLICATE;
        }

        public boolean isPotentialDuplicate() {
            return type == DuplicateType.POTENTIAL_DUPLICATE;
        }
    }

    /**
     * Действие по обработке дубликата.
     */
    public record DuplicateAction(
            String id,
            String label,
            String type,
            List<UUID> targetTestCaseIds
    ) {
    }

    // ==================== Context & Result ====================

    /**
     * Контекст поиска дубликатов.
     */
    public record Context(
            UUID testCaseId,
            UUID projectId,
            double duplicateThreshold,
            double potentialThreshold,
            int maxResults,
            int maxCandidates,
            boolean useAiAnalysis
    ) {
        /**
         * Создаёт контекст для тест-кейса.
         */
        public static Context forTestCase(UUID testCaseId) {
            return new Context(
                    testCaseId, null,
                    DUPLICATE_THRESHOLD, POTENTIAL_DUPLICATE_THRESHOLD,
                    10, 100, false
            );
        }

        /**
         * Создаёт контекст для тест-кейса в проекте.
         */
        public static Context forTestCaseInProject(UUID testCaseId, UUID projectId) {
            return new Context(
                    testCaseId, projectId,
                    DUPLICATE_THRESHOLD, POTENTIAL_DUPLICATE_THRESHOLD,
                    10, 100, false
            );
        }

        /**
         * Создаёт контекст с AI-анализом.
         */
        public static Context withAi(UUID testCaseId, UUID projectId) {
            return new Context(
                    testCaseId, projectId,
                    DUPLICATE_THRESHOLD, POTENTIAL_DUPLICATE_THRESHOLD,
                    10, 100, true
            );
        }

        /**
         * Устанавливает пороги.
         */
        public Context withThresholds(double duplicateThreshold, double potentialThreshold) {
            return new Context(
                    testCaseId, projectId,
                    duplicateThreshold, potentialThreshold,
                    maxResults, maxCandidates, useAiAnalysis
            );
        }
    }

    /**
     * Результат поиска дубликатов.
     */
    public record Result(
            boolean success,
            String error,
            List<DuplicateInfo> duplicates,
            List<DuplicateInfo> potentialDuplicates,
            List<DuplicateInfo> allSimilar,
            int totalAnalyzed,
            int duplicateCount,
            int potentialCount,
            List<DuplicateAction> actions,
            String summary,
            Map<String, Object> aiAnalysis
    ) {
        /**
         * Создаёт результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(
                    false, error,
                    List.of(), List.of(), List.of(),
                    0, 0, 0, List.of(),
                    "Ошибка: " + error, Map.of()
            );
        }

        /**
         * Проверяет, есть ли дубликаты.
         */
        public boolean hasDuplicates() {
            return duplicateCount > 0;
        }

        /**
         * Проверяет, есть ли потенциальные дубликаты.
         */
        public boolean hasPotentialDuplicates() {
            return potentialCount > 0;
        }

        /**
         * Проверяет, нужны ли действия.
         */
        public boolean needsAction() {
            return hasDuplicates() || hasPotentialDuplicates();
        }

        /**
         * Возвращает количество точных дубликатов.
         */
        public long exactDuplicateCount() {
            return duplicates.stream()
                    .filter(DuplicateInfo::isExactDuplicate)
                    .count();
        }
    }
}