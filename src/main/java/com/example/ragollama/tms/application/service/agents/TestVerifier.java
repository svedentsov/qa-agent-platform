package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * L2 Tool Agent: Анализирует и оценивает качество кода автотеста на Java.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * 
 * @see AbstractLlmAgent
 * @see UnifiedLlmClient
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-verifier",
        description = "Анализирует и оценивает качество кода автотеста",
        level = AgentLevel.L2,
        categories = {"TESTING", "QUALITY", "CODE_REVIEW"},
        requiresApproval = false
)
public class TestVerifier extends AbstractLlmAgent {

    private final TestCaseRepository testCaseRepository;

    public TestVerifier(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            TestCaseRepository testCaseRepository,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, promptBuilder);
        this.testCaseRepository = testCaseRepository;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID projectId = extractProjectId(context);
        String testCode = (String) context.getInput("testCode");
        String testType = (String) context.getInputOrDefault("testType", "UNIT");

        @SuppressWarnings("unchecked")
        List<String> qualityCriteria = (List<String>) context.getInputOrDefault("qualityCriteria",
                List.of("NAMING", "ASSERTIONS", "STRUCTURE", "MAINTAINABILITY", "BEST_PRACTICES"));

        if (testCode == null || testCode.isBlank()) {
            return Mono.just(AgentResult.failure(getAgentName(), "testCode is required"));
        }

        return verifyTest(projectId, testCode, testType, qualityCriteria, context);
    }

    private Mono<AgentResult> verifyTest(
            UUID projectId,
            String testCode,
            String testType,
            List<String> qualityCriteria,
            AgentContext context) {

        return publishProgress(20, "Parsing test code", null, projectId)
                .then(Mono.defer(() -> parseTestCode(testCode)))
                .flatMap(parsedTest ->
                        publishProgress(50, "Analyzing quality", null, projectId)
                                .then(Mono.defer(() -> analyzeQuality(parsedTest, testType, qualityCriteria))))
                .flatMap(analysis ->
                        publishProgress(80, "Generating recommendations", null, projectId)
                                .then(Mono.defer(() -> generateRecommendations(analysis))))
                .flatMap(verification ->
                        publishProgress(90, "Building report", null, projectId)
                                .thenReturn(buildVerificationResult(verification, projectId)));
    }

    private Mono<ParsedTest> parseTestCode(String testCode) {
        ParsedTest parsed = new ParsedTest();
        parsed.setRawCode(testCode);
        parsed.setLineCount(testCode.split("\n").length);

        // Извлекаем имя тестового класса
        if (testCode.contains("class ")) {
            int classStart = testCode.indexOf("class ") + 6;
            int classEnd = testCode.indexOf("{", classStart);
            if (classEnd > classStart) {
                String className = testCode.substring(classStart, classEnd).trim();
                parsed.setClassName(className);
            }
        }

        // Извлекаем тестовые методы
        List<TestMethod> methods = new ArrayList<>();
        String[] lines = testCode.split("\n");
        int braceCount = 0;
        StringBuilder currentMethod = null;
        String currentMethodName = null;
        boolean inMethod = false;

        for (String line : lines) {
            if (line.contains("@Test") || line.contains("@ParameterizedTest")) {
                inMethod = true;
                currentMethod = new StringBuilder();
            }

            if (inMethod && line.contains("void ") && line.contains("(")) {
                int voidStart = line.indexOf("void ") + 5;
                int parenStart = line.indexOf("(");
                if (parenStart > voidStart) {
                    currentMethodName = line.substring(voidStart, parenStart).trim();
                }
            }

            if (inMethod && currentMethod != null) {
                currentMethod.append(line).append("\n");
                braceCount += countChar(line, '{') - countChar(line, '}');

                if (braceCount == 0 && line.contains("}")) {
                    TestMethod method = new TestMethod();
                    method.setName(currentMethodName != null ? currentMethodName : "unknown");
                    method.setBody(currentMethod.toString());
                    method.setLineCount(currentMethod.toString().split("\n").length);
                    methods.add(method);

                    currentMethod = null;
                    currentMethodName = null;
                    inMethod = false;
                }
            }
        }

        parsed.setTestMethods(methods);

        // Проверяем наличие аннотаций
        parsed.setHasJunit5(testCode.contains("@Test") && testCode.contains("org.junit.jupiter"));
        parsed.setHasJunit4(testCode.contains("@Test") && testCode.contains("org.junit"));
        parsed.setHasMockito(testCode.contains("Mockito") || testCode.contains("@Mock"));
        parsed.setHasAssertions(testCode.contains("assert") || testCode.contains("Assertions."));
        parsed.setHasBeforeEach(testCode.contains("@BeforeEach") || testCode.contains("@Before"));
        parsed.setHasAfterEach(testCode.contains("@AfterEach") || testCode.contains("@After"));

        return Mono.just(parsed);
    }

    private int countChar(String s, char c) {
        int count = 0;
        for (char ch : s.toCharArray()) {
            if (ch == c) count++;
        }
        return count;
    }

    private Mono<QualityAnalysis> analyzeQuality(
            ParsedTest parsedTest,
            String testType,
            List<String> qualityCriteria) {

        QualityAnalysis analysis = new QualityAnalysis();
        analysis.setParsedTest(parsedTest);
        analysis.setTestType(testType);

        List<QualityIssue> issues = new ArrayList<>();
        Map<String, Double> scores = new LinkedHashMap<>();

        for (String criterion : qualityCriteria) {
            CriterionResult result = analyzeCriterion(parsedTest, criterion, testType);
            issues.addAll(result.getIssues());
            scores.put(criterion, result.getScore());
        }

        analysis.setIssues(issues);
        analysis.setScores(scores);

        // Общий score
        double overallScore = scores.values().stream()
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0.0);
        analysis.setOverallScore(overallScore);
        analysis.setQualityGrade(determineGrade(overallScore));

        return Mono.just(analysis);
    }

    private CriterionResult analyzeCriterion(ParsedTest parsed, String criterion, String testType) {
        CriterionResult result = new CriterionResult();
        List<QualityIssue> issues = new ArrayList<>();
        double score = 100.0;

        switch (criterion.toUpperCase()) {
            case "NAMING" -> {
                for (TestMethod method : parsed.getTestMethods()) {
                    String name = method.getName();
                    if (name != null) {
                        if (name.length() < 10) {
                            issues.add(createIssue("NAMING", "LOW",
                                    "Имя метода слишком короткое: " + name));
                            score -= 10;
                        }
                        if (!name.contains("_") && !name.contains("should") && !name.contains("when")) {
                            issues.add(createIssue("NAMING", "MEDIUM",
                                    "Имя метода не следует конвенции: " + name));
                            score -= 15;
                        }
                        if (name.matches(".*\\d.*")) {
                            issues.add(createIssue("NAMING", "LOW",
                                    "Имя метода содержит числа: " + name));
                            score -= 5;
                        }
                    }
                }
            }
            case "ASSERTIONS" -> {
                for (TestMethod method : parsed.getTestMethods()) {
                    String body = method.getBody();
                    if (body != null) {
                        long assertionCount = countOccurrences(body, "assert");
                        if (assertionCount == 0) {
                            issues.add(createIssue("ASSERTIONS", "CRITICAL",
                                    "Отсутствуют утверждения в методе: " + method.getName()));
                            score -= 30;
                        } else if (assertionCount == 1) {
                            issues.add(createIssue("ASSERTIONS", "LOW",
                                    "Только одно утверждение в методе: " + method.getName()));
                            score -= 5;
                        }

                        if (body.contains("assertTrue(") || body.contains("assertEquals(")) {
                            if (!body.contains("assertTrue(\"") && !body.contains("assertEquals(\"")) {
                                issues.add(createIssue("ASSERTIONS", "LOW",
                                        "Рекомендуется добавить сообщение к assertion"));
                                score -= 5;
                            }
                        }
                    }
                }
            }
            case "STRUCTURE" -> {
                for (TestMethod method : parsed.getTestMethods()) {
                    String body = method.getBody();
                    if (body != null) {
                        boolean hasArrange = body.contains("// Arrange") || body.contains("// Given") ||
                                body.contains("// setup") || body.contains("// prepare");
                        boolean hasAct = body.contains("// Act") || body.contains("// When") ||
                                body.contains("// execute");
                        boolean hasAssert = body.contains("// Assert") || body.contains("// Then") ||
                                body.contains("// verify");

                        if (!hasArrange && !hasAct && !hasAssert) {
                            issues.add(createIssue("STRUCTURE", "MEDIUM",
                                    "Рекомендуется использовать AAA pattern: " + method.getName()));
                            score -= 10;
                        }

                        if (method.getLineCount() > 30) {
                            issues.add(createIssue("STRUCTURE", "MEDIUM",
                                    "Метод слишком длинный: " + method.getName() + " (" + method.getLineCount() + " строк)"));
                            score -= 10;
                        }
                    }
                }
            }
            case "MAINTAINABILITY" -> {
                String code = parsed.getRawCode();

                if (code.matches(".*\\b\\d{2,}\\b.*") && !code.contains("// given") && !code.contains("// arrange")) {
                    issues.add(createIssue("MAINTAINABILITY", "LOW", "Обнаружены magic numbers"));
                    score -= 5;
                }

                if (code.contains("\"http://localhost") || code.contains("\"127.0.0.1")) {
                    issues.add(createIssue("MAINTAINABILITY", "MEDIUM", "Обнаружены hardcoded значения"));
                    score -= 10;
                }

                long commentCount = countOccurrences(code, "//");
                if (commentCount < parsed.getTestMethods().size()) {
                    issues.add(createIssue("MAINTAINABILITY", "LOW", "Рекомендуется добавить комментарии"));
                    score -= 5;
                }

                if (parsed.getTestMethods().size() > 3 && !parsed.isHasBeforeEach()) {
                    issues.add(createIssue("MAINTAINABILITY", "MEDIUM",
                            "Рекомендуется использовать @BeforeEach для общего кода"));
                    score -= 10;
                }
            }
            case "BEST_PRACTICES" -> {
                String code = parsed.getRawCode();

                if (parsed.isHasJunit4() && !parsed.isHasJunit5()) {
                    issues.add(createIssue("BEST_PRACTICES", "LOW", "Рекомендуется мигрировать на JUnit 5"));
                    score -= 5;
                }

                if (code.contains("Thread.sleep")) {
                    issues.add(createIssue("BEST_PRACTICES", "HIGH",
                            "Использование Thread.sleep - рассмотрите Awaitility"));
                    score -= 15;
                }

                if (code.contains("System.out.print")) {
                    issues.add(createIssue("BEST_PRACTICES", "LOW",
                            "Не рекомендуется использовать System.out в тестах"));
                    score -= 5;
                }

                if (code.contains("try {") && code.contains("catch (")) {
                    issues.add(createIssue("BEST_PRACTICES", "MEDIUM",
                            "Рассмотрите использование @ExpectedException или assertThrows"));
                    score -= 10;
                }

                if (code.contains("static ") && code.contains("=") && !code.contains("final")) {
                    issues.add(createIssue("BEST_PRACTICES", "MEDIUM", "Избегайте изменяемого static состояния"));
                    score -= 10;
                }
            }
        }

        result.setIssues(issues);
        result.setScore(Math.max(0, score));
        return result;
    }

    private QualityIssue createIssue(String category, String severity, String message) {
        QualityIssue issue = new QualityIssue();
        issue.setCategory(category);
        issue.setSeverity(severity);
        issue.setMessage(message);
        issue.setSuggestion(generateSuggestion(category, message));
        return issue;
    }

    private String generateSuggestion(String category, String message) {
        return switch (category) {
            case "NAMING" -> "Используйте описательные имена: should_ExpectedBehavior_When_Condition";
            case "ASSERTIONS" -> "Добавьте осмысленные утверждения с сообщениями";
            case "STRUCTURE" -> "Следуйте AAA pattern: Arrange, Act, Assert";
            case "MAINTAINABILITY" -> "Вынесите повторяющийся код в setup методы или утилиты";
            case "BEST_PRACTICES" -> "Следуйте современным практикам тестирования";
            default -> "Улучшите качество кода теста";
        };
    }

    private long countOccurrences(String text, String substring) {
        long count = 0;
        int index = 0;
        while ((index = text.indexOf(substring, index)) != -1) {
            count++;
            index += substring.length();
        }
        return count;
    }

    private Mono<VerificationResult> generateRecommendations(QualityAnalysis analysis) {
        VerificationResult result = new VerificationResult();
        result.setAnalysis(analysis);

        List<Recommendation> recommendations = new ArrayList<>();

        Map<String, List<QualityIssue>> bySeverity = analysis.getIssues().stream()
                .collect(Collectors.groupingBy(QualityIssue::getSeverity));

        List<QualityIssue> critical = bySeverity.getOrDefault("CRITICAL", Collections.emptyList());
        if (!critical.isEmpty()) {
            Recommendation rec = new Recommendation();
            rec.setPriority("P0");
            rec.setTitle("Критические проблемы");
            rec.setDescription("Обнаружены критические проблемы качества теста");
            rec.setActions(critical.stream()
                    .map(i -> "- " + i.getMessage())
                    .collect(Collectors.toList()));
            recommendations.add(rec);
        }

        List<QualityIssue> high = bySeverity.getOrDefault("HIGH", Collections.emptyList());
        if (!high.isEmpty()) {
            Recommendation rec = new Recommendation();
            rec.setPriority("P1");
            rec.setTitle("Важные улучшения");
            rec.setDescription("Рекомендуется исправить для повышения качества");
            rec.setActions(high.stream()
                    .map(i -> "- " + i.getMessage())
                    .collect(Collectors.toList()));
            recommendations.add(rec);
        }

        List<QualityIssue> medium = bySeverity.getOrDefault("MEDIUM", Collections.emptyList());
        if (!medium.isEmpty()) {
            Recommendation rec = new Recommendation();
            rec.setPriority("P2");
            rec.setTitle("Рекомендуемые улучшения");
            rec.setDescription("Улучшения для повышения поддерживаемости");
            rec.setActions(medium.stream()
                    .map(i -> "- " + i.getMessage())
                    .collect(Collectors.toList()));
            recommendations.add(rec);
        }

        result.setRecommendations(recommendations);
        result.setPassed(analysis.getOverallScore() >= 70);
        result.setVerifiedAt(OffsetDateTime.now());

        return Mono.just(result);
    }

    private String determineGrade(double score) {
        if (score >= 90) return "A (Отлично)";
        if (score >= 80) return "B (Хорошо)";
        if (score >= 70) return "C (Удовлетворительно)";
        if (score >= 60) return "D (Требует улучшения)";
        return "F (Неудовлетворительно)";
    }

    private AgentResult buildVerificationResult(VerificationResult verification, UUID projectId) {
        return resultBuilder()
                .projectId(projectId)
                .data("verifiedAt", verification.getVerifiedAt().toString())
                .data("passed", verification.isPassed())
                .data("summary", Map.of(
                        "overallScore", verification.getAnalysis().getOverallScore(),
                        "grade", verification.getAnalysis().getQualityGrade(),
                        "testType", verification.getAnalysis().getTestType(),
                        "methodCount", verification.getAnalysis().getParsedTest().getTestMethods().size()
                ))
                .data("scores", verification.getAnalysis().getScores())
                .data("issues", verification.getAnalysis().getIssues())
                .data("issueCount", verification.getAnalysis().getIssues().size())
                .data("recommendations", verification.getRecommendations())
                .data("details", Map.of(
                        "className", verification.getAnalysis().getParsedTest().getClassName(),
                        "lineCount", verification.getAnalysis().getParsedTest().getLineCount(),
                        "hasJunit5", verification.getAnalysis().getParsedTest().isHasJunit5(),
                        "hasMockito", verification.getAnalysis().getParsedTest().isHasMockito(),
                        "hasAssertions", verification.getAnalysis().getParsedTest().isHasAssertions()
                ))
                .analyzedAt()
                .metric("overallScore", verification.getAnalysis().getOverallScore())
                .metric("issueCount", verification.getAnalysis().getIssues().size())
                .metric("passed", verification.isPassed() ? 1 : 0)
                .buildWithTiming();
    }

    @lombok.Data
    public static class ParsedTest {
        private String rawCode;
        private String className;
        private int lineCount;
        private List<TestMethod> testMethods;
        private boolean hasJunit5;
        private boolean hasJunit4;
        private boolean hasMockito;
        private boolean hasAssertions;
        private boolean hasBeforeEach;
        private boolean hasAfterEach;
    }

    @lombok.Data
    public static class TestMethod {
        private String name;
        private String body;
        private int lineCount;
    }

    @lombok.Data
    public static class QualityAnalysis {
        private ParsedTest parsedTest;
        private String testType;
        private List<QualityIssue> issues;
        private Map<String, Double> scores;
        private double overallScore;
        private String qualityGrade;
    }

    @lombok.Data
    public static class QualityIssue {
        private String category;
        private String severity;
        private String message;
        private String suggestion;
    }

    @lombok.Data
    public static class CriterionResult {
        private List<QualityIssue> issues;
        private double score;
    }

    @lombok.Data
    public static class VerificationResult {
        private QualityAnalysis analysis;
        private List<Recommendation> recommendations;
        private boolean passed;
        private OffsetDateTime verifiedAt;
    }

    @lombok.Data
    public static class Recommendation {
        private String priority;
        private String title;
        private String description;
        private List<String> actions;
    }
}