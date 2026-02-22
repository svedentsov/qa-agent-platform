package com.example.ragollama.testcases.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.testcases.application.service.AgentCollaborationEventService;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.repository.TestCaseRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * L3 Специалист: AI-ревью тест-кейса.
 * Анализирует качество тест-кейса и предоставляет рекомендации по улучшению.
 * 
 * Критерии оценки:
 * - Полнота описания
 * - Чёткость шагов
 * - Корректность ожидаемого результата
 * - Наличие тестовых данных
 * - Покрытие граничных случаев
 */
@Slf4j
@Component
@AgentMetadata(
    name = "test-case-reviewer",
    description = "Анализ качества тест-кейса с оценкой и рекомендациями",
    level = AgentLevel.L3,
    categories = {"TESTING", "REVIEW"},
    requiresApproval = false
)
public class TestCaseReviewerAgent extends TestCaseAgent {

    public static final String TEST_CASE_KEY = "testCase";
    public static final String REQUIREMENTS_KEY = "requirements";

    private final TestCaseRepository testCaseRepository;
    private final ChatClient chatClient;

    public TestCaseReviewerAgent(
            AgentCollaborationEventService eventService,
            TestCaseRepository testCaseRepository,
            ChatClient.Builder chatClientBuilder) {
        super(eventService);
        this.testCaseRepository = testCaseRepository;
        this.chatClient = chatClientBuilder.build();
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID testCaseId = extractTestCaseId(context);
        if (testCaseId == null) {
            return Mono.just(AgentResult.failure(getAgentName(), "testCaseId is required"));
        }

        return testCaseRepository.findById(testCaseId)
                .switchIfEmpty(Mono.just(new TestCase())) // Заглушка если не найден
                .flatMap(testCase -> {
                    // Публикуем прогресс
                    return publishProgress(10, "Loading test case data", testCaseId, null)
                            .then(Mono.defer(() -> analyzeTestCase(testCase, testCaseId)));
                });
    }

    private Mono<AgentResult> analyzeTestCase(TestCase testCase, UUID testCaseId) {
        return publishProgress(30, "Analyzing test case structure", testCaseId, null)
                .then(Mono.defer(() -> {
                    // Формируем данные для анализа
                    Map<String, Object> testCaseData = buildTestCaseData(testCase);

                    return publishProgress(50, "Running AI analysis", testCaseId, null)
                            .then(Mono.defer(() -> performAIAnalysis(testCaseData)))
                            .flatMap(reviewResult -> 
                                    publishProgress(90, "Finalizing review", testCaseId, null)
                                            .thenReturn(buildReviewResult(reviewResult, testCase)));
                }));
    }

    private Map<String, Object> buildTestCaseData(TestCase testCase) {
        Map<String, Object> data = new HashMap<>();
        data.put("id", testCase.getId());
        data.put("title", testCase.getTitle());
        data.put("description", testCase.getDescription());
        data.put("type", testCase.getType());
        data.put("priority", testCase.getPriority());
        data.put("status", testCase.getStatus());
        data.put("preconditions", testCase.getPreconditions());
        data.put("steps", testCase.getStepsJson() != null ? testCase.getStepsJson().asString() : null);
        data.put("expectedResult", testCase.getExpectedResult());
        data.put("testData", testCase.getTestDataJson() != null ? testCase.getTestDataJson().asString() : null);
        return data;
    }

    private Mono<ReviewResult> performAIAnalysis(Map<String, Object> testCaseData) {
        try {
            // Формируем промпт для анализа
            String prompt = buildPrompt(testCaseData);

            // Вызываем LLM
            String response = chatClient.prompt()
                    .user(prompt)
                    .call()
                    .content();

            // Парсим результат
            return Mono.just(parseReviewResult(response));
        } catch (Exception e) {
            log.error("AI analysis failed", e);
            // Возвращаем базовый результат при ошибке
            return Mono.just(getDefaultReviewResult());
        }
    }

    private String buildPrompt(Map<String, Object> testCaseData) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Проанализируй следующий тест-кейс и дай оценку качества:\n\n");
        prompt.append("## Тест-кейс\n");
        prompt.append("**Название:** ").append(testCaseData.get("title")).append("\n");
        prompt.append("**Описание:** ").append(testCaseData.get("description")).append("\n");
        prompt.append("**Тип:** ").append(testCaseData.get("type")).append("\n");
        prompt.append("**Приоритет:** ").append(testCaseData.get("priority")).append("\n");
        prompt.append("**Предусловия:** ").append(testCaseData.get("preconditions")).append("\n");
        prompt.append("**Шаги:**\n").append(formatSteps(testCaseData.get("steps"))).append("\n");
        prompt.append("**Ожидаемый результат:** ").append(testCaseData.get("expectedResult")).append("\n");
        prompt.append("**Тестовые данные:** ").append(testCaseData.get("testData")).append("\n\n");

        prompt.append("## Задача\n");
        prompt.append("Оцени тест-кейс по следующим критериям (от 1 до 10):\n");
        prompt.append("1. **Полнота описания** - насколько полно описан тест-кейс\n");
        prompt.append("2. **Чёткость шагов** - насколько понятны и воспроизводимы шаги\n");
        prompt.append("3. **Корректность ожидаемого результата** - насколько чётко определён ожидаемый результат\n");
        prompt.append("4. **Наличие тестовых данных** - достаточно ли тестовых данных\n");
        prompt.append("5. **Покрытие граничных случаев** - учтены ли граничные случаи\n\n");

        prompt.append("Выдай ответ в формате JSON:\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"overallScore\": <число от 1 до 10>,\n");
        prompt.append("  \"scores\": {\n");
        prompt.append("    \"completeness\": <число>,\n");
        prompt.append("    \"clarity\": <число>,\n");
        prompt.append("    \"correctness\": <число>,\n");
        prompt.append("    \"testData\": <число>,\n");
        prompt.append("    \"edgeCases\": <число>\n");
        prompt.append("  },\n");
        prompt.append("  \"issues\": [\"<проблема 1>\", \"<проблема 2>\"],\n");
        prompt.append("  \"recommendations\": [\"<рекомендация 1>\", \"<рекомендация 2>\"],\n");
        prompt.append("  \"strengths\": [\"<сильная сторона 1>\", \"<сильная сторона 2>\"]\n");
        prompt.append("}\n");
        prompt.append("```\n");

        return prompt.toString();
    }

    private String formatSteps(Object steps) {
        if (steps == null) return "Не указаны";
        if (steps instanceof List<?> list) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < list.size(); i++) {
                sb.append(i + 1).append(". ").append(list.get(i)).append("\n");
            }
            return sb.toString();
        }
        return steps.toString();
    }

    private ReviewResult parseReviewResult(String response) {
        ReviewResult result = new ReviewResult();
        
        try {
            // Извлекаем JSON из ответа
            String json = extractJson(response);
            
            // Простой парсинг (в реальном проекте использовать Jackson/Gson)
            result.overallScore = extractIntValue(json, "overallScore", 5);
            result.scores = new HashMap<>();
            result.scores.put("completeness", extractIntValue(json, "completeness", 5));
            result.scores.put("clarity", extractIntValue(json, "clarity", 5));
            result.scores.put("correctness", extractIntValue(json, "correctness", 5));
            result.scores.put("testData", extractIntValue(json, "testData", 5));
            result.scores.put("edgeCases", extractIntValue(json, "edgeCases", 5));
            result.issues = extractStringList(json, "issues");
            result.recommendations = extractStringList(json, "recommendations");
            result.strengths = extractStringList(json, "strengths");
        } catch (Exception e) {
            log.warn("Failed to parse review result, using default", e);
            return getDefaultReviewResult();
        }

        return result;
    }

    private String extractJson(String response) {
        int start = response.indexOf("```json");
        if (start >= 0) {
            start = response.indexOf("{", start);
            int end = response.lastIndexOf("}");
            if (start >= 0 && end > start) {
                return response.substring(start, end + 1);
            }
        }
        // Пробуем найти JSON без обёртки
        start = response.indexOf("{");
        int end = response.lastIndexOf("}");
        if (start >= 0 && end > start) {
            return response.substring(start, end + 1);
        }
        return "{}";
    }

    private int extractIntValue(String json, String key, int defaultValue) {
        try {
            String pattern = "\"" + key + "\"\\s*:\\s*(\\d+)";
            java.util.regex.Pattern p = java.util.regex.Pattern.compile(pattern);
            java.util.regex.Matcher m = p.matcher(json);
            if (m.find()) {
                return Integer.parseInt(m.group(1));
            }
        } catch (Exception ignored) {}
        return defaultValue;
    }

    private List<String> extractStringList(String json, String key) {
        List<String> result = new java.util.ArrayList<>();
        try {
            String pattern = "\"" + key + "\"\\s*:\\s*\\[([^\\]]+)\\]";
            java.util.regex.Pattern p = java.util.regex.Pattern.compile(pattern);
            java.util.regex.Matcher m = p.matcher(json);
            if (m.find()) {
                String arrayContent = m.group(1);
                // Извлекаем строки из массива
                java.util.regex.Pattern strPattern = java.util.regex.Pattern.compile("\"([^\"]+)\"");
                java.util.regex.Matcher strMatcher = strPattern.matcher(arrayContent);
                while (strMatcher.find()) {
                    result.add(strMatcher.group(1));
                }
            }
        } catch (Exception ignored) {}
        return result;
    }

    private ReviewResult getDefaultReviewResult() {
        ReviewResult result = new ReviewResult();
        result.overallScore = 5;
        result.scores = new HashMap<>();
        result.scores.put("completeness", 5);
        result.scores.put("clarity", 5);
        result.scores.put("correctness", 5);
        result.scores.put("testData", 5);
        result.scores.put("edgeCases", 5);
        result.issues = List.of("Не удалось выполнить AI-анализ");
        result.recommendations = List.of("Попробуйте повторить анализ позже");
        result.strengths = List.of();
        return result;
    }

    private AgentResult buildReviewResult(ReviewResult review, TestCase testCase) {
        Map<String, Object> data = new HashMap<>();
        data.put("testCaseId", testCase.getId());
        data.put("testCaseTitle", testCase.getTitle());
        data.put("overallScore", review.overallScore);
        data.put("scores", review.scores);
        data.put("issues", review.issues);
        data.put("recommendations", review.recommendations);
        data.put("strengths", review.strengths);
        data.put("qualityLevel", getQualityLevel(review.overallScore));

        Map<String, Object> metrics = new HashMap<>();
        metrics.put("analysisTimeMs", System.currentTimeMillis());
        metrics.put("criteriaCount", 5);

        return success(data, metrics);
    }

    private String getQualityLevel(int score) {
        if (score >= 9) return "EXCELLENT";
        if (score >= 7) return "GOOD";
        if (score >= 5) return "ACCEPTABLE";
        if (score >= 3) return "NEEDS_IMPROVEMENT";
        return "POOR";
    }

    // ==================== Inner Classes ====================

    @lombok.Data
    private static class ReviewResult {
        private int overallScore;
        private Map<String, Integer> scores;
        private List<String> issues;
        private List<String> recommendations;
        private List<String> strengths;
    }
}