package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.dto.agent.results.AgentResults.ImpactRecommendation;
import com.example.ragollama.tms.application.dto.agent.results.AgentResults.ImpactResult;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.TestCaseLoaderTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.model.Priority;
import com.example.ragollama.tms.domain.model.TestType;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Skill для анализа влияния изменений в коде на тест-кейсы.
 * <p>
 * Комбинирует:
 * - TestCaseLoaderTool для загрузки тест-кейсов
 * - Алгоритмы анализа для определения влияния
 */
@Slf4j
@Component
public class CodeChangeAnalysisSkill extends AbstractSkill<CodeChangeAnalysisSkill.Context, CodeChangeAnalysisSkill.Result> {

    public static final String NAME = "code-change-analysis";

    public CodeChangeAnalysisSkill(UnifiedLlmClient llmClient, ObjectMapper objectMapper, JsonExtractorUtil jsonExtractorUtil) {
        super(llmClient, objectMapper, jsonExtractorUtil);
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Анализирует изменения в коде и определяет затронутые тест-кейсы";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(TestCaseLoaderTool.NAME);
    }

    @Override
    protected Result createErrorResult(String message) {
        return Result.error(message);
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        if (context.changedFiles() == null || context.changedFiles().isEmpty()) {
            return Mono.just(Result.error("changedFiles is required"));
        }

        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);

        return loadTestCases(context, loaderTool)
                .map(testCases -> performImpactAnalysis(testCases, context));
    }

    private Mono<List<TestCase>> loadTestCases(Context context, TestCaseLoaderTool loaderTool) {
        if (context.projectId() != null) {
            return loaderTool.execute(TestCaseLoaderTool.Input.byProject(context.projectId()))
                    .map(output -> output.testCases() != null ? output.testCases() : List.of());
        }
        return loaderTool.execute(TestCaseLoaderTool.Input.all(200))
                .map(output -> output.testCases() != null ? output.testCases() : List.of());
    }

    private Result performImpactAnalysis(List<TestCase> testCases, Context context) {
        List<ImpactResult> impactResults = new ArrayList<>();

        for (TestCase testCase : testCases) {
            ImpactResult impact = analyzeTestCaseImpact(testCase, context.changedFiles(), context.codeChanges());
            if (impact != null && impact.impactScore() > 0) {
                impactResults.add(impact);
            }
        }

        // Сортируем по убыванию влияния
        impactResults.sort((a, b) -> Double.compare(b.impactScore(), a.impactScore()));

        // Группируем по уровню влияния
        Map<String, List<ImpactResult>> groupedByImpact = impactResults.stream()
                .collect(Collectors.groupingBy(ImpactResult::impactLevel));

        // Формируем рекомендации
        List<ImpactRecommendation> recommendations = generateRecommendations(impactResults, context.changedFiles());

        // Анализ типов изменений
        Map<String, Long> changeTypeStats = analyzeChangeTypes(context.changedFiles());

        // Вычисляем общий риск
        double riskScore = calculateOverallRiskScore(impactResults);

        return new Result(
                true,
                null,
                context.projectId(),
                context.changedFiles(),
                context.analysisType(),
                testCases.size(),
                impactResults,
                impactResults.size(),
                groupedByImpact.getOrDefault("HIGH", Collections.emptyList()).size(),
                groupedByImpact.getOrDefault("MEDIUM", Collections.emptyList()).size(),
                groupedByImpact.getOrDefault("LOW", Collections.emptyList()).size(),
                groupedByImpact,
                recommendations,
                changeTypeStats,
                riskScore
        );
    }

    private ImpactResult analyzeTestCaseImpact(
            TestCase testCase,
            List<String> changedFiles,
            Map<String, Object> codeChanges) {

        List<String> affectedFiles = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        double score = 0.0;

        for (String changedFile : changedFiles) {
            double fileImpact = calculateFileImpact(testCase, changedFile, codeChanges);
            if (fileImpact > 0) {
                affectedFiles.add(changedFile);
                score += fileImpact;
                reasons.add("Затронут файл: " + changedFile);
            }
        }

        double typeBonus = calculateTypeBonus(testCase, changedFiles);
        if (typeBonus > 0) {
            score += typeBonus;
            reasons.add("Тип теста связан с изменениями");
        }

        double contentImpact = calculateContentImpact(testCase, changedFiles);
        if (contentImpact > 0) {
            score += contentImpact;
            reasons.add("Содержимое тест-кейса связано с изменениями");
        }

        double impactScore = Math.min(1.0, score);
        String impactLevel = ImpactResult.determineLevel(impactScore);
        String regressionRisk = calculateRegressionRisk(testCase, impactScore);
        String recommendedAction = ImpactResult.determineAction(impactLevel);

        return new ImpactResult(
                testCase.getId(),
                testCase.getTitle(),
                testCase.getType() != null ? testCase.getType().name() : "UNKNOWN",
                testCase.getPriority() != null ? testCase.getPriority().name() : "MEDIUM",
                testCase.getStatus() != null ? testCase.getStatus().name() : "UNKNOWN",
                impactScore,
                impactLevel,
                affectedFiles,
                reasons,
                regressionRisk,
                recommendedAction
        );
    }

    private double calculateFileImpact(TestCase testCase, String changedFile, Map<String, Object> codeChanges) {
        double impact = 0.0;
        String filePath = changedFile.toLowerCase();

        if (testCase.getTitle() != null) {
            impact += calculateKeywordMatch(testCase.getTitle(), filePath) * 0.3;
        }
        if (testCase.getDescription() != null) {
            impact += calculateKeywordMatch(testCase.getDescription(), filePath) * 0.2;
        }
        if (testCase.getPreconditions() != null) {
            impact += calculateKeywordMatch(testCase.getPreconditions(), filePath) * 0.2;
        }

        // Специфичные проверки по типу файла
        if (filePath.contains("controller") || filePath.contains("api")) {
            if (testCase.getType() == TestType.API) impact += 0.3;
        }
        if (filePath.contains("service") || filePath.contains("business")) {
            if (testCase.getType() == TestType.INTEGRATION || testCase.getType() == TestType.E2E) impact += 0.2;
        }
        if (filePath.contains("security") || filePath.contains("auth")) {
            if (testCase.getType() == TestType.SECURITY) impact += 0.4;
        }
        if (filePath.contains("ui") || filePath.contains("component") || filePath.contains("page")) {
            if (testCase.getType() == TestType.UI) impact += 0.3;
        }

        return impact;
    }

    private double calculateKeywordMatch(String text, String filePath) {
        if (text == null || filePath == null) return 0.0;

        Set<String> textWords = extractKeywords(text);
        Set<String> pathParts = Arrays.stream(filePath.split("[/\\\\._-]"))
                .filter(p -> p.length() > 2)
                .collect(Collectors.toSet());

        if (textWords.isEmpty() || pathParts.isEmpty()) return 0.0;

        Set<String> intersection = new HashSet<>(textWords);
        intersection.retainAll(pathParts);

        return (double) intersection.size() / Math.min(textWords.size(), pathParts.size());
    }

    private Set<String> extractKeywords(String text) {
        if (text == null) return Collections.emptySet();

        Set<String> stopWords = Set.of("the", "a", "an", "and", "or", "but", "in", "on", "at",
                "to", "for", "of", "with", "by", "from", "is", "are", "was", "were", "be", "been",
                "test", "case", "should", "verify", "check", "validate");

        return Arrays.stream(text.toLowerCase().split("[\\s\\-_,.:;]+"))
                .filter(w -> w.length() > 2)
                .filter(w -> !stopWords.contains(w))
                .collect(Collectors.toSet());
    }

    private double calculateTypeBonus(TestCase testCase, List<String> changedFiles) {
        double bonus = 0.0;

        boolean hasApiChanges = changedFiles.stream()
                .anyMatch(f -> f.toLowerCase().contains("controller") || f.toLowerCase().contains("api"));
        boolean hasUiChanges = changedFiles.stream()
                .anyMatch(f -> f.toLowerCase().contains("ui") || f.toLowerCase().contains("component"));
        boolean hasSecurityChanges = changedFiles.stream()
                .anyMatch(f -> f.toLowerCase().contains("security") || f.toLowerCase().contains("auth"));
        boolean hasDbChanges = changedFiles.stream()
                .anyMatch(f -> f.toLowerCase().contains("repository") || f.toLowerCase().contains("entity"));

        if (hasApiChanges && testCase.getType() == TestType.API) bonus += 0.2;
        if (hasUiChanges && testCase.getType() == TestType.UI) bonus += 0.2;
        if (hasSecurityChanges && testCase.getType() == TestType.SECURITY) bonus += 0.3;
        if (hasDbChanges && testCase.getType() == TestType.INTEGRATION) bonus += 0.2;

        return bonus;
    }

    private double calculateContentImpact(TestCase testCase, List<String> changedFiles) {
        double impact = 0.0;

        StringBuilder fullText = new StringBuilder();
        if (testCase.getTitle() != null) fullText.append(testCase.getTitle()).append(" ");
        if (testCase.getDescription() != null) fullText.append(testCase.getDescription()).append(" ");
        if (testCase.getPreconditions() != null) fullText.append(testCase.getPreconditions()).append(" ");
        if (testCase.getExpectedResult() != null) fullText.append(testCase.getExpectedResult());

        String testText = fullText.toString().toLowerCase();

        for (String changedFile : changedFiles) {
            String moduleName = extractModuleName(changedFile);
            if (testText.contains(moduleName.toLowerCase())) {
                impact += 0.15;
            }
        }

        return Math.min(0.5, impact);
    }

    private String extractModuleName(String filePath) {
        if (filePath == null) return "";
        String[] parts = filePath.split("[/\\\\]");
        if (parts.length >= 2) {
            return parts[parts.length - 2];
        }
        String fileName = filePath.substring(filePath.lastIndexOf('/') + 1);
        return fileName.replace(".java", "").replace(".ts", "").replace(".tsx", "");
    }

    private String calculateRegressionRisk(TestCase testCase, double impactScore) {
        double risk = impactScore;
        if (testCase.getPriority() == Priority.HIGH) risk += 0.1;
        if (testCase.getType() == TestType.E2E) risk += 0.1;

        if (risk >= 0.8) return "CRITICAL";
        if (risk >= 0.6) return "HIGH";
        if (risk >= 0.4) return "MEDIUM";
        return "LOW";
    }

    private Map<String, Long> analyzeChangeTypes(List<String> changedFiles) {
        Map<String, Long> stats = new HashMap<>();
        stats.put("api", changedFiles.stream()
                .filter(f -> f.toLowerCase().contains("controller") || f.toLowerCase().contains("api"))
                .count());
        stats.put("service", changedFiles.stream()
                .filter(f -> f.toLowerCase().contains("service"))
                .count());
        stats.put("repository", changedFiles.stream()
                .filter(f -> f.toLowerCase().contains("repository") || f.toLowerCase().contains("dao"))
                .count());
        stats.put("ui", changedFiles.stream()
                .filter(f -> f.toLowerCase().contains("ui") || f.toLowerCase().contains("component"))
                .count());
        stats.put("security", changedFiles.stream()
                .filter(f -> f.toLowerCase().contains("security") || f.toLowerCase().contains("auth"))
                .count());
        stats.put("config", changedFiles.stream()
                .filter(f -> f.toLowerCase().contains("config") || f.toLowerCase().contains("properties"))
                .count());
        return stats;
    }

    private List<ImpactRecommendation> generateRecommendations(
            List<ImpactResult> impactResults,
            List<String> changedFiles) {

        List<ImpactRecommendation> recommendations = new ArrayList<>();

        long highImpactCount = impactResults.stream()
                .filter(i -> "HIGH".equals(i.impactLevel()))
                .count();

        if (highImpactCount > 0) {
            List<UUID> affectedIds = impactResults.stream()
                    .filter(i -> "HIGH".equals(i.impactLevel()))
                    .map(ImpactResult::testCaseId)
                    .limit(10)
                    .collect(Collectors.toList());
            recommendations.add(ImpactRecommendation.priority((int) highImpactCount, affectedIds));
        }

        long mediumImpactCount = impactResults.stream()
                .filter(i -> "MEDIUM".equals(i.impactLevel()))
                .count();

        if (mediumImpactCount > 0) {
            recommendations.add(ImpactRecommendation.regression((int) mediumImpactCount));
        }

        Map<String, Long> typeDistribution = impactResults.stream()
                .collect(Collectors.groupingBy(ImpactResult::testCaseType, Collectors.counting()));

        if (typeDistribution.containsKey("SECURITY") && typeDistribution.get("SECURITY") > 0) {
            recommendations.add(ImpactRecommendation.security());
        }

        return recommendations;
    }

    private double calculateOverallRiskScore(List<ImpactResult> impactResults) {
        if (impactResults.isEmpty()) return 0.0;

        double weightedSum = impactResults.stream()
                .mapToDouble(i -> {
                    double weight = switch (i.impactLevel()) {
                        case "HIGH" -> 1.0;
                        case "MEDIUM" -> 0.5;
                        case "LOW" -> 0.2;
                        default -> 0.0;
                    };
                    return i.impactScore() * weight;
                })
                .sum();

        return Math.min(1.0, weightedSum / impactResults.size());
    }

    // ==================== Context & Result ====================

    /**
     * Контекст анализа изменений.
     */
    public record Context(
            UUID projectId,
            List<String> changedFiles,
            Map<String, Object> codeChanges,
            String analysisType
    ) {
        public static Context forProject(UUID projectId, List<String> changedFiles) {
            return new Context(projectId, changedFiles, Map.of(), "FULL");
        }

        public static Context withCodeChanges(UUID projectId, List<String> changedFiles, Map<String, Object> codeChanges) {
            return new Context(projectId, changedFiles, codeChanges, "FULL");
        }

        public static Context global(List<String> changedFiles) {
            return new Context(null, changedFiles, Map.of(), "GLOBAL");
        }

        public Context withAnalysisType(String analysisType) {
            return new Context(projectId, changedFiles, codeChanges, analysisType);
        }
    }

    /**
     * Результат анализа.
     */
    public record Result(
            boolean success,
            String error,
            UUID projectId,
            List<String> changedFiles,
            String analysisType,
            int totalTestCases,
            List<ImpactResult> impactedTestCases,
            int impactedCount,
            int highImpactCount,
            int mediumImpactCount,
            int lowImpactCount,
            Map<String, List<ImpactResult>> groupedByImpactLevel,
            List<ImpactRecommendation> recommendations,
            Map<String, Long> changeTypeStatistics,
            double riskScore
    ) {
        public static Result error(String error) {
            return new Result(false, error, null, List.of(), null, 0, List.of(), 0, 0, 0, 0, Map.of(), List.of(), Map.of(), 0.0);
        }

        public boolean hasImpacts() {
            return impactedCount > 0;
        }

        public boolean hasHighRisk() {
            return riskScore >= 0.6;
        }
    }
}