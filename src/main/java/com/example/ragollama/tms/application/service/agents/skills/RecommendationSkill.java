package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.model.Priority;
import com.example.ragollama.tms.domain.model.TestCaseStatus;
import com.example.ragollama.tms.domain.model.TestType;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * L3 Skill: Рекомендует связанные тест-кейсы на основе анализа контекста и истории.
 * Извлечена из TestCaseRecommendationAgent для повторного использования.
 */
@Slf4j
@Component
public class RecommendationSkill implements AgentSkill<Map<String, Object>, AgentSkillResult> {

    public static final String NAME = "RecommendationSkill";

    private final TestCaseRepository testCaseRepository;
    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public RecommendationSkill(
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder,
            TestCaseRepository testCaseRepository) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
        this.testCaseRepository = testCaseRepository;
    }

    @Override
    public String getName() {
        return "recommendation";
    }

    @Override
    public String getDescription() {
        return "Рекомендует связанные тест-кейсы на основе анализа контекста и истории";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of();
    }

    @Override
    public Mono<AgentSkillResult> execute(Map<String, Object> context, Map<String, AgentTool<?, ?>> tools) {
        String recommendationType = (String) context.getOrDefault("recommendationType", "RELATED");
        Integer maxRecommendations = (Integer) context.getOrDefault("maxRecommendations", 10);
        
        UUID testCaseId = extractTestCaseId(context);
        UUID projectId = extractProjectId(context);

        if (testCaseId != null) {
            return recommendForTestCase(testCaseId, recommendationType, maxRecommendations);
        } else if (projectId != null) {
            return recommendForProject(projectId, recommendationType, maxRecommendations);
        } else {
            return Mono.just(AgentSkillResult.failure("testCaseId or projectId is required"));
        }
    }

    private Mono<AgentSkillResult> recommendForTestCase(
            UUID testCaseId,
            String recommendationType,
            int maxRecommendations) {

        return testCaseRepository.findById(testCaseId)
                .flatMap(sourceTestCase -> {
                    if (sourceTestCase.getId() == null) {
                        return Mono.just(AgentSkillResult.failure("Test case not found: " + testCaseId));
                    }

                    return loadCandidateTestCases(sourceTestCase.getProjectId(), testCaseId)
                            .flatMap(candidates -> analyzeRecommendations(
                                    sourceTestCase, candidates, recommendationType, maxRecommendations));
                });
    }

    private Mono<AgentSkillResult> recommendForProject(
            UUID projectId,
            String recommendationType,
            int maxRecommendations) {

        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .collectList()
                .flatMap(testCases -> analyzeProjectRecommendations(
                        projectId, testCases, recommendationType, maxRecommendations));
    }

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

    private Mono<AgentSkillResult> analyzeRecommendations(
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

        recommendations.sort((a, b) -> Double.compare(b.getScore(), a.getScore()));

        List<Recommendation> topRecommendations = recommendations.stream()
                .limit(maxRecommendations)
                .collect(Collectors.toList());

        return buildRecommendationResult(sourceTestCase, topRecommendations, recommendationType);
    }

    private Mono<AgentSkillResult> analyzeProjectRecommendations(
            UUID projectId,
            List<TestCase> testCases,
            String recommendationType,
            int maxRecommendations) {

        List<ProjectRecommendation> projectRecommendations = new ArrayList<>();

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

        Map<String, Object> resultData = new HashMap<>();
        resultData.put("totalTestCases", totalTests);
        resultData.put("recommendationType", recommendationType);
        resultData.put("recommendations", projectRecommendations.stream()
                .limit(maxRecommendations)
                .collect(Collectors.toList()));
        resultData.put("statistics", Map.of(
                "typeDistribution", typeDistribution,
                "draftCount", draftTests,
                "automatedCount", automatedTests,
                "highPriorityCount", highPriorityTests
        ));

        return Mono.just(AgentSkillResult.builder()
                .success(true)
                .data(resultData)
                .skillName(getName())
                .build());
    }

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
        double score;

        switch (recommendationType.toUpperCase()) {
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
                break;
        }

        rec.setScore(score);
        rec.setReasons(reasons);
        rec.setConfidence(calculateConfidence(score, reasons.size()));

        return rec;
    }

    private double calculateRelatedScore(TestCase source, TestCase candidate, List<String> reasons) {
        double score = 0.0;

        double titleSimilarity = calculateTextSimilarity(source.getTitle(), candidate.getTitle());
        if (titleSimilarity >= 0.3) {
            score += titleSimilarity * 0.3;
            reasons.add("Похожие названия");
        }

        double descSimilarity = calculateTextSimilarity(
                source.getDescription() != null ? source.getDescription() : "",
                candidate.getDescription() != null ? candidate.getDescription() : "");
        if (descSimilarity >= 0.3) {
            score += descSimilarity * 0.2;
            reasons.add("Похожие описания");
        }

        if (source.getProjectId() != null && source.getProjectId().equals(candidate.getProjectId())) {
            score += 0.15;
            reasons.add("Тот же проект");
        }

        if (source.getType() != null && source.getType().equals(candidate.getType())) {
            score += 0.1;
            reasons.add("Тот же тип теста");
        }

        return Math.min(1.0, score);
    }

    private double calculateComplementaryScore(TestCase source, TestCase candidate, List<String> reasons) {
        double score = 0.0;

        if ((source.getType() == TestType.POSITIVE && candidate.getType() == TestType.NEGATIVE) ||
                (source.getType() == TestType.NEGATIVE && candidate.getType() == TestType.POSITIVE)) {
            score += 0.4;
            reasons.add("Позитивный + Негативный тесты");
        }

        if ((source.getType() == TestType.API && candidate.getType() == TestType.UI) ||
                (source.getType() == TestType.UI && candidate.getType() == TestType.API)) {
            double titleSimilarity = calculateTextSimilarity(source.getTitle(), candidate.getTitle());
            if (titleSimilarity >= 0.3) {
                score += 0.5;
                reasons.add("API + UI для одной функциональности");
            }
        }

        if ((source.getType() == TestType.E2E && candidate.getType() == TestType.INTEGRATION) ||
                (source.getType() == TestType.INTEGRATION && candidate.getType() == TestType.E2E)) {
            score += 0.3;
            reasons.add("E2E + Integration тесты");
        }

        return Math.min(1.0, score);
    }

    private double calculateDependencyScore(TestCase source, TestCase candidate, List<String> reasons) {
        double score = 0.0;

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

    private double calculateCoverageScore(TestCase source, TestCase candidate, List<String> reasons) {
        double score = 0.0;

        if (source.getType() != null && !source.getType().equals(candidate.getType())) {
            double titleSimilarity = calculateTextSimilarity(source.getTitle(), candidate.getTitle());
            if (titleSimilarity >= 0.3) {
                score += 0.5;
                reasons.add("Разные типы тестов для одной функциональности");
            }
        }

        if (source.getPriority() != null && !source.getPriority().equals(candidate.getPriority())) {
            double titleSimilarity = calculateTextSimilarity(source.getTitle(), candidate.getTitle());
            if (titleSimilarity >= 0.3) {
                score += 0.2;
                reasons.add("Разные приоритеты для одной функциональности");
            }
        }

        return Math.min(1.0, score);
    }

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

    private double calculateConfidence(double score, int reasonsCount) {
        return Math.min(1.0, score * 0.7 + Math.min(0.3, reasonsCount * 0.1));
    }

    private Mono<AgentSkillResult> buildRecommendationResult(
            TestCase sourceTestCase,
            List<Recommendation> recommendations,
            String recommendationType) {

        Map<String, List<Recommendation>> groupedByType = recommendations.stream()
                .collect(Collectors.groupingBy(r -> r.getTestCaseType()));

        Map<String, Object> resultData = new HashMap<>();
        resultData.put("sourceTestCaseId", sourceTestCase.getId());
        resultData.put("sourceTestCaseTitle", sourceTestCase.getTitle());
        resultData.put("recommendationType", recommendationType);
        resultData.put("recommendations", recommendations);
        resultData.put("totalRecommendations", recommendations.size());
        resultData.put("groupedByType", groupedByType);
        resultData.put("topRecommendations", recommendations.stream().limit(5).collect(Collectors.toList()));

        return Mono.just(AgentSkillResult.builder()
                .success(true)
                .data(resultData)
                .skillName(getName())
                .build());
    }

    private UUID extractTestCaseId(Map<String, Object> context) {
        Object id = context.get("testCaseId");
        if (id instanceof UUID) {
            return (UUID) id;
        }
        if (id instanceof String) {
            return UUID.fromString((String) id);
        }
        return null;
    }

    private UUID extractProjectId(Map<String, Object> context) {
        Object id = context.get("projectId");
        if (id instanceof UUID) {
            return (UUID) id;
        }
        if (id instanceof String) {
            return UUID.fromString((String) id);
        }
        return null;
    }

    // Inner classes for recommendations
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