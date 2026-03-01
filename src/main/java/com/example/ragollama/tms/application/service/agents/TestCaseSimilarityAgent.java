package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.dto.agent.results.AgentResults.SimilarityResult;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * L3 Specialist Agent: Поиск похожих тест-кейсов.
 * Находит дубликаты и семантически похожие тест-кейсы в проекте.
 * <p>
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * Использует AgentPromptBuilder, AgentResultBuilder
 * и общие DTO из AgentResults.
 *
 * @see AbstractLlmAgent
 * @see AgentPromptBuilder
 * @see SimilarityResult
 * @see UnifiedLlmClient
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-case-similarity",
        description = "Поиск дубликатов и похожих тест-кейсов в проекте",
        level = AgentLevel.L3,
        categories = {"TESTING", "ANALYSIS"},
        requiresApproval = false
)
public class TestCaseSimilarityAgent extends AbstractLlmAgent {

    public static final String SOURCE_TEST_CASE_KEY = "sourceTestCase";
    public static final String MIN_SIMILARITY_KEY = "minSimilarity";

    private static final double HIGH_SIMILARITY_THRESHOLD = 0.85;
    private static final double MEDIUM_SIMILARITY_THRESHOLD = 0.65;
    private static final double LOW_SIMILARITY_THRESHOLD = 0.45;

    private final TestCaseRepository testCaseRepository;
    private final AgentPromptBuilder promptBuilder;

    public TestCaseSimilarityAgent(
            AgentCollaborationEventService eventService,
            TestCaseRepository testCaseRepository,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, promptBuilder);
        this.testCaseRepository = testCaseRepository;
        this.promptBuilder = promptBuilder;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID testCaseId = extractTestCaseId(context);
        UUID projectId = extractProjectId(context);

        if (testCaseId == null) {
            return Mono.just(AgentResult.failure(getAgentName(), "testCaseId is required"));
        }

        return testCaseRepository.findById(testCaseId)
                .flatMap(sourceTestCase -> {
                    if (sourceTestCase.getId() == null) {
                        return Mono.just(AgentResult.failure(getAgentName(), "Test case not found: " + testCaseId));
                    }

                    return publishProgress(10, "Loading project test cases", testCaseId, projectId)
                            .then(Mono.defer(() -> loadProjectTestCases(projectId, sourceTestCase)))
                            .flatMap(testCases ->
                                    publishProgress(30, "Analyzing similarities", testCaseId, projectId)
                                            .then(Mono.defer(() -> analyzeSimilarities(sourceTestCase, testCases, testCaseId, projectId))));
                });
    }

    private Mono<List<TestCase>> loadProjectTestCases(UUID projectId, TestCase sourceTestCase) {
        if (projectId != null) {
            return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                    .filter(tc -> !tc.getId().equals(sourceTestCase.getId()))
                    .collectList();
        }
        return testCaseRepository.findAll()
                .filter(tc -> !tc.getId().equals(sourceTestCase.getId()))
                .take(100)
                .collectList();
    }

    private Mono<AgentResult> analyzeSimilarities(
            TestCase sourceTestCase,
            List<TestCase> testCases,
            UUID testCaseId,
            UUID projectId) {

        List<SimilarityResult> results = new ArrayList<>();

        for (TestCase tc : testCases) {
            double titleSimilarity = calculateTextSimilarity(sourceTestCase.getTitle(), tc.getTitle());
            double descSimilarity = calculateTextSimilarity(sourceTestCase.getDescription(), tc.getDescription());
            double stepsSimilarity = calculateStepsSimilarity(
                    sourceTestCase.getStepsJson() != null ? sourceTestCase.getStepsJson().asString() : null,
                    tc.getStepsJson() != null ? tc.getStepsJson().asString() : null);

            double overallSimilarity = (titleSimilarity * 0.4 + descSimilarity * 0.3 + stepsSimilarity * 0.3);

            if (overallSimilarity >= LOW_SIMILARITY_THRESHOLD) {
                SimilarityResult result = new SimilarityResult();
                result.setTestCaseId(tc.getId());
                result.setTestCaseTitle(tc.getTitle());
                result.setOverallSimilarity(overallSimilarity);
                result.setTitleSimilarity(titleSimilarity);
                result.setDescriptionSimilarity(descSimilarity);
                result.setStepsSimilarity(stepsSimilarity);
                result.setSimilarityLevel(getSimilarityLevel(overallSimilarity));
                result.setMatchReasons(determineMatchReasons(titleSimilarity, descSimilarity, stepsSimilarity));
                results.add(result);
            }
        }

        results.sort((a, b) -> Double.compare(b.getOverallSimilarity(), a.getOverallSimilarity()));

        List<SimilarityResult> topResults = results.stream()
                .limit(10)
                .collect(Collectors.toList());

        return publishProgress(70, "Running AI semantic analysis", testCaseId, projectId)
                .then(Mono.defer(() -> enhanceWithAIAnalysis(sourceTestCase, topResults)))
                .flatMap(enhancedResults ->
                        publishProgress(90, "Finalizing results", testCaseId, projectId)
                                .thenReturn(buildResult(enhancedResults, sourceTestCase, results.size())));
    }

    private double calculateTextSimilarity(String text1, String text2) {
        if (text1 == null || text2 == null) return 0.0;
        if (text1.isEmpty() || text2.isEmpty()) return 0.0;

        String normalized1 = text1.toLowerCase().trim();
        String normalized2 = text2.toLowerCase().trim();

        if (normalized1.equals(normalized2)) return 1.0;

        int distance = levenshteinDistance(normalized1, normalized2);
        int maxLength = Math.max(normalized1.length(), normalized2.length());

        double similarity = 1.0 - (double) distance / maxLength;

        Set<String> words1 = Arrays.stream(normalized1.split("\\s+"))
                .filter(w -> w.length() > 2)
                .collect(Collectors.toSet());
        Set<String> words2 = Arrays.stream(normalized2.split("\\s+"))
                .filter(w -> w.length() > 2)
                .collect(Collectors.toSet());

        if (!words1.isEmpty() && !words2.isEmpty()) {
            Set<String> intersection = new HashSet<>(words1);
            intersection.retainAll(words2);
            double jaccardSimilarity = (double) intersection.size() / Math.max(words1.size(), words2.size());
            similarity = (similarity + jaccardSimilarity) / 2;
        }

        return Math.max(0, Math.min(1, similarity));
    }

    private double calculateStepsSimilarity(String steps1, String steps2) {
        if (steps1 == null || steps2 == null) return 0.0;
        if (steps1.isEmpty() || steps2.isEmpty()) return 0.0;
        return calculateTextSimilarity(steps1, steps2);
    }

    private int levenshteinDistance(String s1, String s2) {
        int[][] dp = new int[s1.length() + 1][s2.length() + 1];

        for (int i = 0; i <= s1.length(); i++) dp[i][0] = i;
        for (int j = 0; j <= s2.length(); j++) dp[0][j] = j;

        for (int i = 1; i <= s1.length(); i++) {
            for (int j = 1; j <= s2.length(); j++) {
                int cost = s1.charAt(i - 1) == s2.charAt(j - 1) ? 0 : 1;
                dp[i][j] = Math.min(Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1), dp[i - 1][j - 1] + cost);
            }
        }

        return dp[s1.length()][s2.length()];
    }

    private String getSimilarityLevel(double similarity) {
        if (similarity >= HIGH_SIMILARITY_THRESHOLD) return "HIGH";
        if (similarity >= MEDIUM_SIMILARITY_THRESHOLD) return "MEDIUM";
        return "LOW";
    }

    private List<String> determineMatchReasons(double titleSimilarity, double descSimilarity, double stepsSimilarity) {
        List<String> reasons = new ArrayList<>();
        if (titleSimilarity >= 0.7) reasons.add("Похожие названия");
        if (descSimilarity >= 0.7) reasons.add("Похожие описания");
        if (stepsSimilarity >= 0.7) reasons.add("Похожие шаги");
        return reasons;
    }

    private Mono<List<SimilarityResult>> enhanceWithAIAnalysis(TestCase sourceTestCase, List<SimilarityResult> results) {
        if (results.isEmpty()) {
            return Mono.just(results);
        }

        try {
            String prompt = buildAIPrompt(sourceTestCase, results);

            return executeLlmCall(prompt)
                    .map(response -> applyAIEnhancement(results, response))
                    .onErrorResume(e -> {
                        log.warn("AI enhancement failed, using basic results", e);
                        return Mono.just(results);
                    });
        } catch (Exception e) {
            log.warn("AI enhancement failed, using basic results", e);
            return Mono.just(results);
        }
    }

    private String buildAIPrompt(TestCase sourceTestCase, List<SimilarityResult> results) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Проанализируй сходство тест-кейса с другими тест-кейсами:\n\n");
        prompt.append("## Исходный тест-кейс\n");
        prompt.append("**Название:** ").append(sourceTestCase.getTitle()).append("\n");
        prompt.append("**Описание:** ").append(sourceTestCase.getDescription()).append("\n\n");

        prompt.append("## Кандидаты на сходство\n");
        for (int i = 0; i < Math.min(5, results.size()); i++) {
            SimilarityResult r = results.get(i);
            prompt.append(i + 1).append(". **").append(r.getTestCaseTitle())
                    .append("** (сходство: ").append(String.format("%.0f%%", r.getOverallSimilarity() * 100))
                    .append(")\n");
        }

        prompt.append("\n## Задача\n");
        prompt.append("Для каждого кандидата укажи, является ли он:\n");
        prompt.append("- DUPLICATE - точный дубликат\n");
        prompt.append("- SIMILAR - семантически похожий\n");
        prompt.append("- RELATED - связанный по функциональности\n");
        prompt.append("- DIFFERENT - разные тест-кейсы\n\n");

        prompt.append("Ответ в формате JSON:\n");
        prompt.append("```json\n");
        prompt.append("[\n");
        prompt.append("  {\"index\": 1, \"relation\": \"DUPLICATE|SIMILAR|RELATED|DIFFERENT\", \"reason\": \"причина\"}\n");
        prompt.append("]\n");
        prompt.append("```\n");

        return prompt.toString();
    }

    private List<SimilarityResult> applyAIEnhancement(List<SimilarityResult> results, String aiResponse) {
        try {
            List<Map<String, Object>> aiResults = parseToList(aiResponse);

            for (Map<String, Object> item : aiResults) {
                int index = ((Number) item.getOrDefault("index", 0)).intValue() - 1;
                if (index >= 0 && index < results.size()) {
                    results.get(index).setAiRelation((String) item.getOrDefault("relation", "SIMILAR"));
                    results.get(index).setAiReason((String) item.getOrDefault("reason", ""));
                }
            }
        } catch (Exception e) {
            log.warn("Failed to parse AI enhancement", e);
        }

        return results;
    }

    private AgentResult buildResult(List<SimilarityResult> topResults, TestCase sourceTestCase, int totalAnalyzed) {
        return resultBuilder(sourceTestCase.getId())
                .testCaseTitle(sourceTestCase.getTitle())
                .data("similarTestCases", topResults)
                .data("totalAnalyzed", totalAnalyzed)
                .data("highSimilarityCount", topResults.stream()
                        .filter(r -> "HIGH".equals(r.getSimilarityLevel()))
                        .count())
                .data("potentialDuplicates", topResults.stream()
                        .filter(r -> "DUPLICATE".equals(r.getAiRelation()))
                        .count())
                .data("recommendations", generateRecommendations(topResults))
                .analyzedAt()
                .metric("analyzedCount", totalAnalyzed)
                .metric("matchCount", topResults.size())
                .buildWithTiming();
    }

    private List<String> generateRecommendations(List<SimilarityResult> topResults) {
        List<String> recommendations = new ArrayList<>();
        if (topResults.stream().anyMatch(r -> "DUPLICATE".equals(r.getAiRelation()))) {
            recommendations.add("Обнаружены потенциальные дубликаты. Рассмотрите объединение или удаление.");
        }
        if (topResults.stream().filter(r -> "HIGH".equals(r.getSimilarityLevel())).count() > 2) {
            recommendations.add("Много похожих тест-кейсов. Проверьте необходимость всех.");
        }
        return recommendations;
    }
}