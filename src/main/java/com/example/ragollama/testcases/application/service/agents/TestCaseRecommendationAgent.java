package com.example.ragollama.testcases.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.testcases.application.service.AgentCollaborationEventService;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.model.Priority;
import com.example.ragollama.testcases.domain.model.TestCaseStatus;
import com.example.ragollama.testcases.domain.model.TestType;
import com.example.ragollama.testcases.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * L3 Specialist Agent: Рекомендует связанные тест-кейсы на основе анализа контекста и истории.
 * <p>
 * Анализирует:
 * - Семантическую схожесть
 * - Историю совместного выполнения
 * - Функциональные зависимости
 * - Покрытие требований
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-case-recommendation",
        description = "Рекомендует связанные тест-кейсы на основе анализа контекста и истории",
        level = AgentLevel.L3,
        categories = {"TESTING", "RECOMMENDATIONS", "ANALYSIS"},
        requiresApproval = false
)
public class TestCaseRecommendationAgent extends TestCaseAgent {

    private final ChatClient chatClient;
    private final TestCaseRepository testCaseRepository;
    private final ObjectMapper objectMapper;

    public TestCaseRecommendationAgent(
            AgentCollaborationEventService eventService,
            ChatClient.Builder chatClientBuilder,
            TestCaseRepository testCaseRepository,
            ObjectMapper objectMapper) {
        super(eventService);
        this.chatClient = chatClientBuilder.build();
        this.testCaseRepository = testCaseRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID testCaseId = extractTestCaseId(context);
        UUID projectId = extractProjectId(context);
        String recommendationType = (String) context.getInputOrDefault("recommendationType", "RELATED");
        Integer maxRecommendations = (Integer) context.getInputOrDefault("maxRecommendations", 10);

        if (testCaseId != null) {
            return recommendForTestCase(testCaseId, recommendationType, maxRecommendations, context);
        } else if (projectId != null) {
            return recommendForProject(projectId, recommendationType, maxRecommendations, context);
        } else {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "testCaseId or projectId is required"));
        }
    }

    /**
     * Рекомендации для конкретного тест-кейса.
     */
    private Mono<AgentResult> recommendForTestCase(
            UUID testCaseId,
            String recommendationType,
            int maxRecommendations,
            AgentContext context) {

        return testCaseRepository.findById(testCaseId)
                .flatMap(sourceTestCase -> {
                    if (sourceTestCase.getId() == null) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "Test case not found: " + testCaseId));
                    }

                    return publishProgress(10, "Loading context", testCaseId, null)
                            .then(Mono.defer(() -> loadCandidateTestCases(sourceTestCase.getProjectId(), testCaseId)))
                            .flatMap(candidates ->
                                    publishProgress(30, "Analyzing recommendations", testCaseId, null)
                                            .then(Mono.defer(() -> analyzeRecommendations(
                                                    sourceTestCase, candidates, recommendationType, maxRecommendations))));
                });
    }

    /**
     * Рекомендации для проекта в целом.
     */
    private Mono<AgentResult> recommendForProject(
            UUID projectId,
            String recommendationType,
            int maxRecommendations,
            AgentContext context) {

        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .collectList()
                .flatMap(testCases ->
                        publishProgress(20, "Analyzing project recommendations", null, projectId)
                                .then(Mono.defer(() -> analyzeProjectRecommendations(
                                        projectId, testCases, recommendationType, maxRecommendations))));
    }

    /**
     * Загрузка кандидатов для рекомендаций.
     */
    private Mono<List<TestCase>> loadCandidateTestCases(UUID projectId, UUID excludeId) {
        if (projectId != null) {
            return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                    .filter(tc -> !tc.getId().equals(excludeId))
                    .collectList();
        }
        return testCaseRepository.findAll()
                .filter(tc -> !tc.getId().equals(excludeId))
                .take(100)
                .collectList();
    }

    /**
     * Анализ рекомендаций для тест-кейса.
     */
    private Mono<AgentResult> analyzeRecommendations(
            TestCase sourceTestCase,
            List<TestCase> candidates,
            String recommendationType,
            int maxRecommendations) {

        List<Recommendation> recommendations = new ArrayList<>();

        for (TestCase candidate : candidates) {
            Recommendation rec = calculateRecommendation(sourceTestCase, candidate, recommendationType);
            if (rec != null && rec.getScore() >= 0.3) {
                recommendations.add(rec);
            }
        }

        // Сортируем по убыванию score
        recommendations.sort((a, b) -> Double.compare(b.getScore(), a.getScore()));

        // Берём топ-N
        List<Recommendation> topRecommendations = recommendations.stream()
                .limit(maxRecommendations)
                .collect(Collectors.toList());

        return buildRecommendationResult(sourceTestCase, topRecommendations, recommendationType);
    }

    /**
     * Анализ рекомендаций для проекта.
     */
    private Mono<AgentResult> analyzeProjectRecommendations(
            UUID projectId,
            List<TestCase> testCases,
            String recommendationType,
            int maxRecommendations) {

        // Анализируем проект и формируем рекомендации
        List<ProjectRecommendation> projectRecommendations = new ArrayList<>();

        // Рекомендация 1: Недостаточное покрытие типов тестов
        Map<TestType, Long> typeDistribution = testCases.stream()
                .filter(tc -> tc.getType() != null)
                .collect(Collectors.groupingBy(TestCase::getType, Collectors.counting()));

        long totalTests = testCases.size();
        long positiveTests = typeDistribution.getOrDefault(TestType.POSITIVE, 0L);
        long negativeTests = typeDistribution.getOrDefault(TestType.NEGATIVE, 0L);
        long edgeCaseTests = typeDistribution.getOrDefault(TestType.EDGE_CASE, 0L);
        long securityTests = typeDistribution.getOrDefault(TestType.SECURITY, 0L);

        if (negativeTests < positiveTests * 0.3) {
            ProjectRecommendation rec = new ProjectRecommendation();
            rec.setType("COVERAGE_GAP");
            rec.setPriority("HIGH");
            rec.setTitle("Недостаточно негативных тестов");
            rec.setDescription(String.format(
                    "Соотношение негативных тестов к позитивным: %.1f%%. Рекомендуется добавить негативные тесты.",
                    totalTests > 0 ? (negativeTests * 100.0 / totalTests) : 0));
            rec.setSuggestedAction("Сгенерировать негативные тесты для критических сценариев");
            projectRecommendations.add(rec);
        }

        if (edgeCaseTests < totalTests * 0.1) {
            ProjectRecommendation rec = new ProjectRecommendation();
            rec.setType("COVERAGE_GAP");
            rec.setPriority("MEDIUM");
            rec.setTitle("Недостаточно граничных тестов");
            rec.setDescription("Менее 10% граничных тестов в проекте");
            rec.setSuggestedAction("Добавить тесты для граничных значений");
            projectRecommendations.add(rec);
        }

        if (securityTests == 0 && totalTests > 10) {
            ProjectRecommendation rec = new ProjectRecommendation();
            rec.setType("SECURITY_GAP");
            rec.setPriority("HIGH");
            rec.setTitle("Отсутствуют тесты безопасности");
            rec.setDescription("В проекте нет тестов безопасности при наличии " + totalTests + " тестов");
            rec.setSuggestedAction("Добавить тесты безопасности для критических эндпоинтов");
            projectRecommendations.add(rec);
        }

        // Рекомендация 2: Неактивные тесты
        long draftTests = testCases.stream()
                .filter(tc -> tc.getStatus() == TestCaseStatus.DRAFT)
                .count();
        if (draftTests > totalTests * 0.3) {
            ProjectRecommendation rec = new ProjectRecommendation();
            rec.setType("WORKFLOW");
            rec.setPriority("MEDIUM");
            rec.setTitle("Много черновиков");
            rec.setDescription(String.format("%d тест-кейсов в статусе черновика", draftTests));
            rec.setSuggestedAction("Провести ревью и активировать черновики");
            projectRecommendations.add(rec);
        }

        // Рекомендация 3: Автоматизация
        long automatedTests = testCases.stream()
                .filter(TestCase::isAutomated)
                .count();
        if (automatedTests < totalTests * 0.5 && totalTests > 5) {
            ProjectRecommendation rec = new ProjectRecommendation();
            rec.setType("AUTOMATION");
            rec.setPriority("MEDIUM");
            rec.setTitle("Низкий уровень автоматизации");
            rec.setDescription(String.format(
                    "Только %.1f%% тестов автоматизировано",
                    totalTests > 0 ? (automatedTests * 100.0 / totalTests) : 0));
            rec.setSuggestedAction("Приоритизировать автоматизацию высокоприоритетных тестов");
            projectRecommendations.add(rec);
        }

        // Рекомендация 4: Приоритеты
        long highPriorityTests = testCases.stream()
                .filter(tc -> tc.getPriority() == Priority.HIGH)
                .count();
        if (highPriorityTests > totalTests * 0.5) {
            ProjectRecommendation rec = new ProjectRecommendation();
            rec.setType("PRIORITIZATION");
            rec.setPriority("LOW");
            rec.setTitle("Завышенные приоритеты");
            rec.setDescription("Более 50% тестов имеют высокий приоритет");
            rec.setSuggestedAction("Пересмотреть приоритеты тест-кейсов");
            projectRecommendations.add(rec);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("projectId", projectId);
        data.put("totalTestCases", totalTests);
        data.put("recommendationType", recommendationType);
        data.put("recommendations", projectRecommendations.stream()
                .limit(maxRecommendations)
                .collect(Collectors.toList()));
        data.put("statistics", Map.of(
                "typeDistribution", typeDistribution,
                "draftCount", draftTests,
                "automatedCount", automatedTests,
                "highPriorityCount", highPriorityTests
        ));
        data.put("analyzedAt", OffsetDateTime.now().toString());

        Map<String, Object> metrics = new HashMap<>();
        metrics.put("recommendationsCount", projectRecommendations.size());
        metrics.put("highPriorityIssues", projectRecommendations.stream()
                .filter(r -> "HIGH".equals(r.getPriority()))
                .count());

        return Mono.just(success(data, metrics));
    }

    /**
     * Вычисление рекомендации для пары тест-кейсов.
     */
    private Recommendation calculateRecommendation(
            TestCase source,
            TestCase candidate,
            String recommendationType) {

        Recommendation rec = new Recommendation();
        rec.setTestCaseId(candidate.getId());
        rec.setTestCaseTitle(candidate.getTitle());
        rec.setTestCaseType(candidate.getType() != null ? candidate.getType().name() : "UNKNOWN");
        rec.setTestCasePriority(candidate.getPriority() != null ? candidate.getPriority().name() : "MEDIUM");
        rec.setTestCaseStatus(candidate.getStatus() != null ? candidate.getStatus().name() : "UNKNOWN");

        List<String> reasons = new ArrayList<>();
        double score = 0.0;

        switch (recommendationType.toUpperCase()) {
            case "RELATED":
                score = calculateRelatedScore(source, candidate, reasons);
                rec.setRecommendationType("RELATED");
                break;
            case "COMPLEMENTARY":
                score = calculateComplementaryScore(source, candidate, reasons);
                rec.setRecommendationType("COMPLEMENTARY");
                break;
            case "DEPENDENCY":
                score = calculateDependencyScore(source, candidate, reasons);
                rec.setRecommendationType("DEPENDENCY");
                break;
            case "COVERAGE":
                score = calculateCoverageScore(source, candidate, reasons);
                rec.setRecommendationType("COVERAGE");
                break;
            default:
                score = calculateRelatedScore(source, candidate, reasons);
                rec.setRecommendationType("RELATED");
        }

        rec.setScore(score);
        rec.setReasons(reasons);
        rec.setConfidence(calculateConfidence(score, reasons.size()));

        return rec;
    }

    /**
     * Вычисление score для связанных тестов.
     */
    private double calculateRelatedScore(TestCase source, TestCase candidate, List<String> reasons) {
        double score = 0.0;

        // Схожесть по названию
        double titleSimilarity = calculateTextSimilarity(source.getTitle(), candidate.getTitle());
        if (titleSimilarity >= 0.3) {
            score += titleSimilarity * 0.3;
            reasons.add("Похожие названия");
        }

        // Схожесть по описанию
        double descSimilarity = calculateTextSimilarity(
                source.getDescription() != null ? source.getDescription() : "",
                candidate.getDescription() != null ? candidate.getDescription() : "");
        if (descSimilarity >= 0.3) {
            score += descSimilarity * 0.2;
            reasons.add("Похожие описания");
        }

        // Общий проект
        if (source.getProjectId() != null && source.getProjectId().equals(candidate.getProjectId())) {
            score += 0.15;
            reasons.add("Тот же проект");
        }

        // Одинаковый тип
        if (source.getType() != null && source.getType().equals(candidate.getType())) {
            score += 0.1;
            reasons.add("Тот же тип теста");
        }

        return Math.min(1.0, score);
    }

    /**
     * Вычисление score для комплементарных тестов.
     */
    private double calculateComplementaryScore(TestCase source, TestCase candidate, List<String> reasons) {
        double score = 0.0;

        // Позитивный + Негативный
        if ((source.getType() == TestType.POSITIVE && candidate.getType() == TestType.NEGATIVE) ||
                (source.getType() == TestType.NEGATIVE && candidate.getType() == TestType.POSITIVE)) {
            score += 0.4;
            reasons.add("Позитивный + Негативный тесты");
        }

        // API + UI для одной функциональности
        if ((source.getType() == TestType.API && candidate.getType() == TestType.UI) ||
                (source.getType() == TestType.UI && candidate.getType() == TestType.API)) {
            double titleSimilarity = calculateTextSimilarity(source.getTitle(), candidate.getTitle());
            if (titleSimilarity >= 0.3) {
                score += 0.5;
                reasons.add("API + UI для одной функциональности");
            }
        }

        // E2E + Integration
        if ((source.getType() == TestType.E2E && candidate.getType() == TestType.INTEGRATION) ||
                (source.getType() == TestType.INTEGRATION && candidate.getType() == TestType.E2E)) {
            score += 0.3;
            reasons.add("E2E + Integration тесты");
        }

        return Math.min(1.0, score);
    }

    /**
     * Вычисление score для зависимых тестов.
     */
    private double calculateDependencyScore(TestCase source, TestCase candidate, List<String> reasons) {
        double score = 0.0;

        // Результат одного = предусловие другого
        if (source.getExpectedResult() != null && candidate.getPreconditions() != null) {
            double similarity = calculateTextSimilarity(
                    source.getExpectedResult(), candidate.getPreconditions());
            if (similarity >= 0.4) {
                score += 0.6;
                reasons.add("Результат источника связан с предусловиями кандидата");
            }
        }

        if (candidate.getExpectedResult() != null && source.getPreconditions() != null) {
            double similarity = calculateTextSimilarity(
                    candidate.getExpectedResult(), source.getPreconditions());
            if (similarity >= 0.4) {
                score += 0.6;
                reasons.add("Результат кандидата связан с предусловиями источника");
            }
        }

        return Math.min(1.0, score);
    }

    /**
     * Вычисление score для покрытия.
     */
    private double calculateCoverageScore(TestCase source, TestCase candidate, List<String> reasons) {
        double score = 0.0;

        // Разные типы для одной функциональности = лучшее покрытие
        if (source.getType() != null && !source.getType().equals(candidate.getType())) {
            double titleSimilarity = calculateTextSimilarity(source.getTitle(), candidate.getTitle());
            if (titleSimilarity >= 0.3) {
                score += 0.5;
                reasons.add("Разные типы тестов для одной функциональности");
            }
        }

        // Разные приоритеты для одной функциональности
        if (source.getPriority() != null && !source.getPriority().equals(candidate.getPriority())) {
            double titleSimilarity = calculateTextSimilarity(source.getTitle(), candidate.getTitle());
            if (titleSimilarity >= 0.3) {
                score += 0.2;
                reasons.add("Разные приоритеты для одной функциональности");
            }
        }

        return Math.min(1.0, score);
    }

    /**
     * Вычисление текстового сходства.
     */
    private double calculateTextSimilarity(String text1, String text2) {
        if (text1 == null || text2 == null) return 0.0;
        if (text1.isEmpty() || text2.isEmpty()) return 0.0;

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
     * Вычисление уверенности.
     */
    private double calculateConfidence(double score, int reasonsCount) {
        return Math.min(1.0, score * 0.7 + Math.min(0.3, reasonsCount * 0.1));
    }

    /**
     * Формирование результата.
     */
    private Mono<AgentResult> buildRecommendationResult(
            TestCase sourceTestCase,
            List<Recommendation> recommendations,
            String recommendationType) {

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sourceTestCaseId", sourceTestCase.getId());
        data.put("sourceTestCaseTitle", sourceTestCase.getTitle());
        data.put("recommendationType", recommendationType);
        data.put("recommendations", recommendations);
        data.put("totalRecommendations", recommendations.size());
        data.put("analyzedAt", OffsetDateTime.now().toString());

        // Группировка по типу
        Map<String, List<Recommendation>> groupedByType = recommendations.stream()
                .collect(Collectors.groupingBy(r -> r.getTestCaseType()));
        data.put("groupedByType", groupedByType);

        // Топ рекомендации
        data.put("topRecommendations", recommendations.stream().limit(5).collect(Collectors.toList()));

        Map<String, Object> metrics = new HashMap<>();
        metrics.put("recommendationsCount", recommendations.size());
        metrics.put("avgScore", recommendations.stream()
                .mapToDouble(Recommendation::getScore)
                .average()
                .orElse(0.0));

        return Mono.just(success(data, metrics));
    }

    // ==================== Inner Classes ====================

    @lombok.Data
    public static class Recommendation {
        private UUID testCaseId;
        private String testCaseTitle;
        private String testCaseType;
        private String testCasePriority;
        private String testCaseStatus;
        private String recommendationType;
        private double score;
        private double confidence;
        private List<String> reasons;
    }

    @lombok.Data
    public static class ProjectRecommendation {
        private String type;
        private String priority;
        private String title;
        private String description;
        private String suggestedAction;
    }
}