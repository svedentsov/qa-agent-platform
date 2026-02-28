package com.example.ragollama.testcases.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.testcases.application.service.AgentCollaborationEventService;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.model.Priority;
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
 * L3 Specialist Agent: Анализирует изменения в коде и определяет какие тест-кейсы могут быть затронуты.
 * <p>
 * Анализирует:
 * - Зависимости от изменённых файлов
 * - Функциональные области
 * - Исторические связи
 * - Риски регрессии
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-case-impact",
        description = "Анализирует изменения в коде и определяет затронутые тест-кейсы",
        level = AgentLevel.L3,
        categories = {"TESTING", "IMPACT_ANALYSIS", "REGRESSION"},
        requiresApproval = false
)
public class TestCaseImpactAgent extends TestCaseAgent {

    private final ChatClient chatClient;
    private final TestCaseRepository testCaseRepository;
    private final ObjectMapper objectMapper;

    public TestCaseImpactAgent(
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
        UUID projectId = extractProjectId(context);

        @SuppressWarnings("unchecked")
        List<String> changedFiles = (List<String>) context.getInput("changedFiles");
        @SuppressWarnings("unchecked")
        Map<String, Object> codeChanges = (Map<String, Object>) context.getInput("codeChanges");
        String analysisType = (String) context.getInputOrDefault("analysisType", "FULL");

        if (changedFiles == null || changedFiles.isEmpty()) {
            return Mono.just(AgentResult.failure(getAgentName(), "changedFiles is required"));
        }

        if (projectId != null) {
            return analyzeProjectImpact(projectId, changedFiles, codeChanges, analysisType, context);
        } else {
            return analyzeGlobalImpact(changedFiles, codeChanges, analysisType, context);
        }
    }

    /**
     * Анализ влияния изменений на проект.
     */
    private Mono<AgentResult> analyzeProjectImpact(
            UUID projectId,
            List<String> changedFiles,
            Map<String, Object> codeChanges,
            String analysisType,
            AgentContext context) {

        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .collectList()
                .flatMap(testCases ->
                        publishProgress(20, "Analyzing impact on project", null, projectId)
                                .then(Mono.defer(() -> performImpactAnalysis(
                                        projectId, testCases, changedFiles, codeChanges, analysisType))));
    }

    /**
     * Глобальный анализ влияния.
     */
    private Mono<AgentResult> analyzeGlobalImpact(
            List<String> changedFiles,
            Map<String, Object> codeChanges,
            String analysisType,
            AgentContext context) {

        return testCaseRepository.findAll()
                .take(200)
                .collectList()
                .flatMap(testCases ->
                        publishProgress(20, "Analyzing global impact", null, null)
                                .then(Mono.defer(() -> performGlobalImpactAnalysis(
                                        testCases, changedFiles, codeChanges, analysisType))));
    }

    /**
     * Выполнение анализа влияния.
     */
    private Mono<AgentResult> performImpactAnalysis(
            UUID projectId,
            List<TestCase> testCases,
            List<String> changedFiles,
            Map<String, Object> codeChanges,
            String analysisType) {

        List<ImpactResult> impactResults = new ArrayList<>();

        for (TestCase testCase : testCases) {
            ImpactResult impact = analyzeTestCaseImpact(testCase, changedFiles, codeChanges, analysisType);
            if (impact != null && impact.getImpactScore() > 0) {
                impactResults.add(impact);
            }
        }

        // Сортируем по убыванию влияния
        impactResults.sort((a, b) -> Double.compare(b.getImpactScore(), a.getImpactScore()));

        // Группируем по уровню влияния
        Map<String, List<ImpactResult>> groupedByImpact = impactResults.stream()
                .collect(Collectors.groupingBy(ImpactResult::getImpactLevel));

        // Формируем рекомендации
        List<ImpactRecommendation> recommendations = generateRecommendations(impactResults, changedFiles);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("projectId", projectId);
        data.put("changedFiles", changedFiles);
        data.put("analysisType", analysisType);
        data.put("totalTestCases", testCases.size());
        data.put("impactedTestCases", impactResults);
        data.put("impactedCount", impactResults.size());
        data.put("highImpactCount", groupedByImpact.getOrDefault("HIGH", Collections.emptyList()).size());
        data.put("mediumImpactCount", groupedByImpact.getOrDefault("MEDIUM", Collections.emptyList()).size());
        data.put("lowImpactCount", groupedByImpact.getOrDefault("LOW", Collections.emptyList()).size());
        data.put("groupedByImpactLevel", groupedByImpact);
        data.put("recommendations", recommendations);
        data.put("analyzedAt", OffsetDateTime.now().toString());

        // Статистика по типам изменений
        Map<String, Long> changeTypeStats = analyzeChangeTypes(changedFiles);
        data.put("changeTypeStatistics", changeTypeStats);

        Map<String, Object> metrics = new HashMap<>();
        metrics.put("impactedCount", impactResults.size());
        metrics.put("highImpactCount", groupedByImpact.getOrDefault("HIGH", Collections.emptyList()).size());
        metrics.put("riskScore", calculateOverallRiskScore(impactResults));

        return Mono.just(success(data, metrics));
    }

    /**
     * Глобальный анализ влияния.
     */
    private Mono<AgentResult> performGlobalImpactAnalysis(
            List<TestCase> testCases,
            List<String> changedFiles,
            Map<String, Object> codeChanges,
            String analysisType) {

        List<ImpactResult> impactResults = new ArrayList<>();

        for (TestCase testCase : testCases) {
            ImpactResult impact = analyzeTestCaseImpact(testCase, changedFiles, codeChanges, analysisType);
            if (impact != null && impact.getImpactScore() > 0) {
                impactResults.add(impact);
            }
        }

        impactResults.sort((a, b) -> Double.compare(b.getImpactScore(), a.getImpactScore()));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("changedFiles", changedFiles);
        data.put("analysisType", analysisType);
        data.put("totalTestCases", testCases.size());
        data.put("impactedTestCases", impactResults.stream().limit(50).collect(Collectors.toList()));
        data.put("impactedCount", impactResults.size());
        data.put("analyzedAt", OffsetDateTime.now().toString());

        Map<String, Object> metrics = new HashMap<>();
        metrics.put("impactedCount", impactResults.size());

        return Mono.just(success(data, metrics));
    }

    /**
     * Анализ влияния на конкретный тест-кейс.
     */
    private ImpactResult analyzeTestCaseImpact(
            TestCase testCase,
            List<String> changedFiles,
            Map<String, Object> codeChanges,
            String analysisType) {

        ImpactResult impact = new ImpactResult();
        impact.setTestCaseId(testCase.getId());
        impact.setTestCaseTitle(testCase.getTitle());
        impact.setTestCaseType(testCase.getType() != null ? testCase.getType().name() : "UNKNOWN");
        impact.setTestCasePriority(testCase.getPriority() != null ? testCase.getPriority().name() : "MEDIUM");
        impact.setTestCaseStatus(testCase.getStatus() != null ? testCase.getStatus().name() : "UNKNOWN");

        List<String> affectedFiles = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        double score = 0.0;

        // Анализируем каждый изменённый файл
        for (String changedFile : changedFiles) {
            double fileImpact = calculateFileImpact(testCase, changedFile, codeChanges);
            if (fileImpact > 0) {
                affectedFiles.add(changedFile);
                score += fileImpact;
                reasons.add("Затронут файл: " + changedFile);
            }
        }

        // Дополнительный анализ на основе типа теста
        double typeBonus = calculateTypeBonus(testCase, changedFiles);
        if (typeBonus > 0) {
            score += typeBonus;
            reasons.add("Тип теста связан с изменениями");
        }

        // Анализ на основе описания и предусловий
        double contentImpact = calculateContentImpact(testCase, changedFiles);
        if (contentImpact > 0) {
            score += contentImpact;
            reasons.add("Содержимое тест-кейса связано с изменениями");
        }

        impact.setAffectedFiles(affectedFiles);
        impact.setImpactReasons(reasons);
        impact.setImpactScore(Math.min(1.0, score));
        impact.setImpactLevel(determineImpactLevel(score));
        impact.setRegressionRisk(calculateRegressionRisk(testCase, score));
        impact.setRecommendedAction(determineRecommendedAction(impact));

        return impact;
    }

    /**
     * Вычисление влияния файла на тест-кейс.
     */
    private double calculateFileImpact(TestCase testCase, String changedFile, Map<String, Object> codeChanges) {
        double impact = 0.0;

        // Извлекаем ключевые слова из пути файла
        String fileName = extractFileName(changedFile);
        String filePath = changedFile.toLowerCase();

        // Проверяем связь с названием тест-кейса
        if (testCase.getTitle() != null) {
            double titleMatch = calculateKeywordMatch(testCase.getTitle(), filePath);
            impact += titleMatch * 0.3;
        }

        // Проверяем связь с описанием
        if (testCase.getDescription() != null) {
            double descMatch = calculateKeywordMatch(testCase.getDescription(), filePath);
            impact += descMatch * 0.2;
        }

        // Проверяем связь с предусловиями
        if (testCase.getPreconditions() != null) {
            double precondMatch = calculateKeywordMatch(testCase.getPreconditions(), filePath);
            impact += precondMatch * 0.2;
        }

        // Специфичные проверки по типу файла
        if (filePath.contains("controller") || filePath.contains("api")) {
            if (testCase.getType() == TestType.API) {
                impact += 0.3;
            }
        }

        if (filePath.contains("service") || filePath.contains("business")) {
            if (testCase.getType() == TestType.INTEGRATION ||
                    testCase.getType() == TestType.E2E) {
                impact += 0.2;
            }
        }

        if (filePath.contains("security") || filePath.contains("auth")) {
            if (testCase.getType() == TestType.SECURITY) {
                impact += 0.4;
            }
        }

        if (filePath.contains("ui") || filePath.contains("component") || filePath.contains("page")) {
            if (testCase.getType() == TestType.UI) {
                impact += 0.3;
            }
        }

        return impact;
    }

    /**
     * Вычисление соответствия ключевых слов.
     */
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

    /**
     * Извлечение ключевых слов из текста.
     */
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

    /**
     * Извлечение имени файла из пути.
     */
    private String extractFileName(String filePath) {
        if (filePath == null) return "";
        int lastSeparator = Math.max(filePath.lastIndexOf('/'), filePath.lastIndexOf('\\'));
        return lastSeparator >= 0 ? filePath.substring(lastSeparator + 1) : filePath;
    }

    /**
     * Вычисление бонуса на основе типа теста.
     */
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

        if (hasApiChanges && testCase.getType() == TestType.API) {
            bonus += 0.2;
        }
        if (hasUiChanges && testCase.getType() == TestType.UI) {
            bonus += 0.2;
        }
        if (hasSecurityChanges && testCase.getType() == TestType.SECURITY) {
            bonus += 0.3;
        }
        if (hasDbChanges && testCase.getType() == TestType.INTEGRATION) {
            bonus += 0.2;
        }

        return bonus;
    }

    /**
     * Вычисление влияния на основе содержимого.
     */
    private double calculateContentImpact(TestCase testCase, List<String> changedFiles) {
        double impact = 0.0;

        // Объединяем весь текст тест-кейса
        StringBuilder fullText = new StringBuilder();
        if (testCase.getTitle() != null) fullText.append(testCase.getTitle()).append(" ");
        if (testCase.getDescription() != null) fullText.append(testCase.getDescription()).append(" ");
        if (testCase.getPreconditions() != null) fullText.append(testCase.getPreconditions()).append(" ");
        if (testCase.getExpectedResult() != null) fullText.append(testCase.getExpectedResult());

        String testText = fullText.toString().toLowerCase();

        // Проверяем упоминание изменённых файлов или модулей
        for (String changedFile : changedFiles) {
            String moduleName = extractModuleName(changedFile);
            if (testText.contains(moduleName.toLowerCase())) {
                impact += 0.15;
            }
        }

        return Math.min(0.5, impact);
    }

    /**
     * Извлечение имени модуля из пути файла.
     */
    private String extractModuleName(String filePath) {
        if (filePath == null) return "";

        // Извлекаем имя модуля из пути
        String[] parts = filePath.split("[/\\\\]");
        if (parts.length >= 2) {
            return parts[parts.length - 2];
        }
        return extractFileName(filePath).replace(".java", "").replace(".ts", "").replace(".tsx", "");
    }

    /**
     * Определение уровня влияния.
     */
    private String determineImpactLevel(double score) {
        if (score >= 0.7) return "HIGH";
        if (score >= 0.4) return "MEDIUM";
        if (score >= 0.1) return "LOW";
        return "NONE";
    }

    /**
     * Вычисление риска регрессии.
     */
    private String calculateRegressionRisk(TestCase testCase, double impactScore) {
        // Базовый риск на основе влияния
        double risk = impactScore;

        // Увеличиваем риск для высокоприоритетных тестов
        if (testCase.getPriority() == Priority.HIGH) {
            risk += 0.1;
        }

        // Увеличиваем риск для E2E тестов
        if (testCase.getType() == TestType.E2E) {
            risk += 0.1;
        }

        if (risk >= 0.8) return "CRITICAL";
        if (risk >= 0.6) return "HIGH";
        if (risk >= 0.4) return "MEDIUM";
        return "LOW";
    }

    /**
     * Определение рекомендуемого действия.
     */
    private String determineRecommendedAction(ImpactResult impact) {
        return switch (impact.getImpactLevel()) {
            case "HIGH" -> "Обязательно выполнить в первую очередь";
            case "MEDIUM" -> "Включить в регрессионный набор";
            case "LOW" -> "Выполнить при наличии времени";
            default -> "Мониторинг не требуется";
        };
    }

    /**
     * Анализ типов изменений.
     */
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

    /**
     * Генерация рекомендаций.
     */
    private List<ImpactRecommendation> generateRecommendations(
            List<ImpactResult> impactResults,
            List<String> changedFiles) {

        List<ImpactRecommendation> recommendations = new ArrayList<>();

        // Рекомендация по приоритизации
        long highImpactCount = impactResults.stream()
                .filter(i -> "HIGH".equals(i.getImpactLevel()))
                .count();

        if (highImpactCount > 0) {
            ImpactRecommendation rec = new ImpactRecommendation();
            rec.setType("PRIORITY");
            rec.setPriority("HIGH");
            rec.setTitle("Приоритетное тестирование");
            rec.setDescription(String.format(
                    "Выявлено %d тест-кейсов с высоким влиянием. Рекомендуется выполнить их в первую очередь.",
                    highImpactCount));
            rec.setAffectedTestCases(impactResults.stream()
                    .filter(i -> "HIGH".equals(i.getImpactLevel()))
                    .map(ImpactResult::getTestCaseId)
                    .limit(10)
                    .collect(Collectors.toList()));
            recommendations.add(rec);
        }

        // Рекомендация по регрессии
        long mediumImpactCount = impactResults.stream()
                .filter(i -> "MEDIUM".equals(i.getImpactLevel()))
                .count();

        if (mediumImpactCount > 0) {
            ImpactRecommendation rec = new ImpactRecommendation();
            rec.setType("REGRESSION");
            rec.setPriority("MEDIUM");
            rec.setTitle("Регрессионный набор");
            rec.setDescription(String.format(
                    "Рекомендуется включить %d тест-кейсов среднего влияния в регрессионный набор.",
                    mediumImpactCount));
            recommendations.add(rec);
        }

        // Рекомендация по типам тестов
        Map<String, Long> typeDistribution = impactResults.stream()
                .collect(Collectors.groupingBy(ImpactResult::getTestCaseType, Collectors.counting()));

        if (typeDistribution.containsKey("SECURITY") && typeDistribution.get("SECURITY") > 0) {
            ImpactRecommendation rec = new ImpactRecommendation();
            rec.setType("SECURITY");
            rec.setPriority("HIGH");
            rec.setTitle("Тесты безопасности");
            rec.setDescription("Изменения затрагивают тесты безопасности. Требуется тщательная проверка.");
            recommendations.add(rec);
        }

        return recommendations;
    }

    /**
     * Вычисление общего уровня риска.
     */
    private double calculateOverallRiskScore(List<ImpactResult> impactResults) {
        if (impactResults.isEmpty()) return 0.0;

        double weightedSum = impactResults.stream()
                .mapToDouble(i -> {
                    double weight = switch (i.getImpactLevel()) {
                        case "HIGH" -> 1.0;
                        case "MEDIUM" -> 0.5;
                        case "LOW" -> 0.2;
                        default -> 0.0;
                    };
                    return i.getImpactScore() * weight;
                })
                .sum();

        return Math.min(1.0, weightedSum / impactResults.size());
    }

    // ==================== Inner Classes ====================

    @lombok.Data
    public static class ImpactResult {
        private UUID testCaseId;
        private String testCaseTitle;
        private String testCaseType;
        private String testCasePriority;
        private String testCaseStatus;
        private double impactScore;
        private String impactLevel;
        private List<String> affectedFiles;
        private List<String> impactReasons;
        private String regressionRisk;
        private String recommendedAction;
    }

    @lombok.Data
    public static class ImpactRecommendation {
        private String type;
        private String priority;
        private String title;
        private String description;
        private List<UUID> affectedTestCases;
    }
}