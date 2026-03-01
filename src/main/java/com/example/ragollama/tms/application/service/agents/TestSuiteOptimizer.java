package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.model.Priority;
import com.example.ragollama.tms.domain.model.TestCaseStatus;
import com.example.ragollama.tms.domain.model.TestType;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * L2 Tool Agent: Анализирует и оптимизирует тестовые наборы
 * для повышения эффективности и скорости выполнения.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * 
 * @see AbstractLlmAgent
 * @see UnifiedLlmClient
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-suite-optimizer",
        description = "Оптимизирует тестовые наборы для эффективности",
        level = AgentLevel.L2,
        categories = {"TESTING", "OPTIMIZATION"},
        requiresApproval = false
)
public class TestSuiteOptimizer extends AbstractLlmAgent {

    private final TestCaseRepository testCaseRepository;

    public TestSuiteOptimizer(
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
        String optimizationGoal = (String) context.getInputOrDefault("optimizationGoal", "BALANCED");

        @SuppressWarnings("unchecked")
        List<UUID> testCaseIds = (List<UUID>) context.getInput("testCaseIds");

        @SuppressWarnings("unchecked")
        Map<String, Object> constraints = (Map<String, Object>) context.getInputOrDefault("constraints",
                new HashMap<>());

        return optimizeSuite(projectId, testCaseIds, optimizationGoal, constraints, context);
    }

    private Mono<AgentResult> optimizeSuite(
            UUID projectId,
            List<UUID> testCaseIds,
            String optimizationGoal,
            Map<String, Object> constraints,
            AgentContext context) {

        return publishProgress(10, "Loading test suite", null, projectId)
                .then(Mono.defer(() -> loadTestCases(projectId, testCaseIds)))
                .flatMap(testCases ->
                        publishProgress(40, "Analyzing test suite", null, projectId)
                                .then(Mono.defer(() -> analyzeSuite(testCases, optimizationGoal))))
                .flatMap(analysis ->
                        publishProgress(70, "Generating optimization plan", null, projectId)
                                .then(Mono.defer(() -> generateOptimizationPlan(analysis, constraints))))
                .flatMap(plan ->
                        publishProgress(90, "Building optimization report", null, projectId)
                                .thenReturn(buildOptimizationResult(plan, projectId)));
    }

    private Mono<List<TestCase>> loadTestCases(UUID projectId, List<UUID> testCaseIds) {
        if (testCaseIds != null && !testCaseIds.isEmpty()) {
            return testCaseRepository.findAllById(testCaseIds).collectList();
        }
        if (projectId != null) {
            return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                    .take(200)
                    .collectList();
        }
        return testCaseRepository.findAll().take(200).collectList();
    }

    private Mono<SuiteAnalysis> analyzeSuite(List<TestCase> testCases, String optimizationGoal) {
        SuiteAnalysis analysis = new SuiteAnalysis();
        analysis.setTotalTestCases(testCases.size());
        analysis.setOptimizationGoal(optimizationGoal);

        // Анализ по приоритетам
        Map<Priority, Long> byPriority = testCases.stream()
                .filter(tc -> tc.getPriority() != null)
                .collect(Collectors.groupingBy(TestCase::getPriority, Collectors.counting()));
        analysis.setByPriority(byPriority);

        // Анализ по типам
        Map<TestType, Long> byType = testCases.stream()
                .filter(tc -> tc.getType() != null)
                .collect(Collectors.groupingBy(TestCase::getType, Collectors.counting()));
        analysis.setByType(byType);

        // Анализ по статусам
        Map<TestCaseStatus, Long> byStatus = testCases.stream()
                .filter(tc -> tc.getStatus() != null)
                .collect(Collectors.groupingBy(TestCase::getStatus, Collectors.counting()));
        analysis.setByStatus(byStatus);

        // Выявление проблем
        List<SuiteIssue> issues = identifyIssues(testCases, byPriority, byType, byStatus);
        analysis.setIssues(issues);

        // Оценка текущей эффективности
        analysis.setCurrentEfficiency(calculateEfficiency(testCases, issues));

        return Mono.just(analysis);
    }

    private List<SuiteIssue> identifyIssues(
            List<TestCase> testCases,
            Map<Priority, Long> byPriority,
            Map<TestType, Long> byType,
            Map<TestCaseStatus, Long> byStatus) {

        List<SuiteIssue> issues = new ArrayList<>();
        int total = testCases.size();

        // Проверка баланса приоритетов
        long criticalTests = byPriority.getOrDefault(Priority.HIGH, 0L);
        long highTests = byPriority.getOrDefault(Priority.MEDIUM, 0L);
        if (criticalTests + highTests < total * 0.3) {
            SuiteIssue issue = new SuiteIssue();
            issue.setType("LOW_PRIORITY_BALANCE");
            issue.setDescription("Недостаточно тестов с высоким приоритетом");
            issue.setSeverity("MEDIUM");
            issue.setAffectedCount((int) (total - criticalTests - highTests));
            issues.add(issue);
        }

        // Проверка типов тестов
        long unitTests = byType.getOrDefault(TestType.UNIT, 0L);
        long integrationTests = byType.getOrDefault(TestType.INTEGRATION, 0L);
        long e2eTests = byType.getOrDefault(TestType.E2E, 0L);

        if (unitTests < integrationTests + e2eTests) {
            SuiteIssue issue = new SuiteIssue();
            issue.setType("TEST_PYRAMID_VIOLATION");
            issue.setDescription("Нарушение пирамиды тестирования: мало unit-тестов");
            issue.setSeverity("HIGH");
            issue.setAffectedCount((int) unitTests);
            issues.add(issue);
        }

        // Проверка статусов
        long draftTests = byStatus.getOrDefault(TestCaseStatus.DRAFT, 0L);
        if (draftTests > total * 0.2) {
            SuiteIssue issue = new SuiteIssue();
            issue.setType("MANY_DRAFT_TESTS");
            issue.setDescription("Много тестов в статусе DRAFT");
            issue.setSeverity("LOW");
            issue.setAffectedCount((int) draftTests);
            issues.add(issue);
        }

        // Проверка дубликатов по названию
        Map<String, Long> titleCounts = testCases.stream()
                .filter(tc -> tc.getTitle() != null)
                .collect(Collectors.groupingBy(TestCase::getTitle, Collectors.counting()));
        long duplicates = titleCounts.values().stream().filter(c -> c > 1).count();
        if (duplicates > 0) {
            SuiteIssue issue = new SuiteIssue();
            issue.setType("POTENTIAL_DUPLICATES");
            issue.setDescription("Обнаружены потенциальные дубликаты");
            issue.setSeverity("MEDIUM");
            issue.setAffectedCount((int) duplicates);
            issues.add(issue);
        }

        // Проверка полноты данных
        long incompleteTests = testCases.stream()
                .filter(tc -> tc.getDescription() == null || tc.getDescription().isBlank() ||
                        tc.getExpectedResult() == null || tc.getExpectedResult().isBlank())
                .count();
        if (incompleteTests > 0) {
            SuiteIssue issue = new SuiteIssue();
            issue.setType("INCOMPLETE_TESTS");
            issue.setDescription("Тесты с неполными данными");
            issue.setSeverity("MEDIUM");
            issue.setAffectedCount((int) incompleteTests);
            issues.add(issue);
        }

        return issues;
    }

    private double calculateEfficiency(List<TestCase> testCases, List<SuiteIssue> issues) {
        double baseScore = 100.0;

        for (SuiteIssue issue : issues) {
            double penalty = switch (issue.getSeverity()) {
                case "HIGH" -> 15.0;
                case "MEDIUM" -> 8.0;
                case "LOW" -> 3.0;
                default -> 0.0;
            };
            baseScore -= penalty;
        }

        return Math.max(0, baseScore);
    }

    private Mono<OptimizationPlan> generateOptimizationPlan(
            SuiteAnalysis analysis,
            Map<String, Object> constraints) {

        OptimizationPlan plan = new OptimizationPlan();
        plan.setAnalysis(analysis);

        List<OptimizationAction> actions = new ArrayList<>();

        // Генерируем действия на основе выявленных проблем
        for (SuiteIssue issue : analysis.getIssues()) {
            OptimizationAction action = createActionForIssue(issue);
            if (action != null) {
                actions.add(action);
            }
        }

        // Добавляем общие рекомендации по оптимизации
        actions.addAll(generateGeneralOptimizations(analysis, constraints));

        // Сортируем по приоритету
        actions.sort(Comparator.comparingInt(a -> getPriorityOrder(a.getPriority())));

        plan.setActions(actions);
        plan.setEstimatedImprovement(calculateEstimatedImprovement(actions));

        return Mono.just(plan);
    }

    private OptimizationAction createActionForIssue(SuiteIssue issue) {
        OptimizationAction action = new OptimizationAction();
        action.setIssueType(issue.getType());
        action.setDescription(issue.getDescription());

        return switch (issue.getType()) {
            case "LOW_PRIORITY_BALANCE" -> {
                action.setType("REPRIORITIZE");
                action.setPriority("P2");
                action.setDetails("Пересмотреть приоритеты тестов, повысить критичность для ключевых сценариев");
                action.setEstimatedEffort("MEDIUM");
                yield action;
            }
            case "TEST_PYRAMID_VIOLATION" -> {
                action.setType("ADD_UNIT_TESTS");
                action.setPriority("P1");
                action.setDetails("Добавить unit-тесты для базовой функциональности");
                action.setEstimatedEffort("HIGH");
                yield action;
            }
            case "MANY_DRAFT_TESTS" -> {
                action.setType("REVIEW_DRAFTS");
                action.setPriority("P3");
                action.setDetails("Провести ревью и активировать или удалить draft-тесты");
                action.setEstimatedEffort("LOW");
                yield action;
            }
            case "POTENTIAL_DUPLICATES" -> {
                action.setType("DEDUPLICATE");
                action.setPriority("P2");
                action.setDetails("Провести анализ и удаление дублирующихся тестов");
                action.setEstimatedEffort("MEDIUM");
                yield action;
            }
            case "INCOMPLETE_TESTS" -> {
                action.setType("COMPLETE_TESTS");
                action.setPriority("P2");
                action.setDetails("Дополнить описания и ожидаемые результаты");
                action.setEstimatedEffort("LOW");
                yield action;
            }
            default -> null;
        };
    }

    private List<OptimizationAction> generateGeneralOptimizations(
            SuiteAnalysis analysis,
            Map<String, Object> constraints) {

        List<OptimizationAction> actions = new ArrayList<>();

        // Оптимизация по цели
        String goal = analysis.getOptimizationGoal();

        if ("SPEED".equalsIgnoreCase(goal)) {
            OptimizationAction action = new OptimizationAction();
            action.setType("PARALLELIZE");
            action.setPriority("P1");
            action.setDescription("Оптимизация скорости выполнения");
            action.setDetails("Настроить параллельный запуск независимых тестов");
            action.setEstimatedEffort("MEDIUM");
            actions.add(action);
        }

        if ("COVERAGE".equalsIgnoreCase(goal)) {
            OptimizationAction action = new OptimizationAction();
            action.setType("EXPAND_COVERAGE");
            action.setPriority("P1");
            action.setDescription("Расширение покрытия");
            action.setDetails("Добавить тесты для непокрытых сценариев");
            action.setEstimatedEffort("HIGH");
            actions.add(action);
        }

        // Группировка тестов
        OptimizationAction groupingAction = new OptimizationAction();
        groupingAction.setType("GROUP_TESTS");
        groupingAction.setPriority("P3");
        groupingAction.setDescription("Группировка тестов");
        groupingAction.setDetails("Создать логические группы тестов для удобства запуска");
        groupingAction.setEstimatedEffort("LOW");
        actions.add(groupingAction);

        return actions;
    }

    private int getPriorityOrder(String priority) {
        return switch (priority) {
            case "P1" -> 1;
            case "P2" -> 2;
            case "P3" -> 3;
            default -> 4;
        };
    }

    private double calculateEstimatedImprovement(List<OptimizationAction> actions) {
        double improvement = 0.0;
        for (OptimizationAction action : actions) {
            improvement += switch (action.getType()) {
                case "ADD_UNIT_TESTS" -> 15.0;
                case "DEDUPLICATE" -> 10.0;
                case "PARALLELIZE" -> 20.0;
                case "COMPLETE_TESTS" -> 8.0;
                case "REPRIORITIZE" -> 5.0;
                default -> 3.0;
            };
        }
        return Math.min(50.0, improvement);
    }

    private AgentResult buildOptimizationResult(OptimizationPlan plan, UUID projectId) {
        return resultBuilder()
                .projectId(projectId)
                .data("optimizedAt", OffsetDateTime.now().toString())
                .data("current", Map.of(
                        "totalTestCases", plan.getAnalysis().getTotalTestCases(),
                        "efficiency", plan.getAnalysis().getCurrentEfficiency(),
                        "issues", plan.getAnalysis().getIssues()
                ))
                .data("actions", plan.getActions())
                .data("estimatedImprovement", plan.getEstimatedImprovement())
                .data("summary", Map.of(
                        "totalActions", plan.getActions().size(),
                        "highPriorityActions", plan.getActions().stream()
                                .filter(a -> "P1".equals(a.getPriority())).count(),
                        "estimatedEffort", plan.getActions().stream()
                                .map(a -> switch (a.getEstimatedEffort()) {
                                    case "HIGH" -> 3;
                                    case "MEDIUM" -> 2;
                                    default -> 1;
                                })
                                .mapToInt(Integer::intValue).sum()
                ))
                .analyzedAt()
                .metric("currentEfficiency", plan.getAnalysis().getCurrentEfficiency())
                .metric("estimatedImprovement", plan.getEstimatedImprovement())
                .metric("issueCount", plan.getAnalysis().getIssues().size())
                .buildWithTiming();
    }

    @lombok.Data
    public static class SuiteAnalysis {
        private int totalTestCases;
        private String optimizationGoal;
        private Map<Priority, Long> byPriority;
        private Map<TestType, Long> byType;
        private Map<TestCaseStatus, Long> byStatus;
        private List<SuiteIssue> issues;
        private double currentEfficiency;
    }

    @lombok.Data
    public static class SuiteIssue {
        private String type;
        private String description;
        private String severity;
        private int affectedCount;
    }

    @lombok.Data
    public static class OptimizationPlan {
        private SuiteAnalysis analysis;
        private List<OptimizationAction> actions;
        private double estimatedImprovement;
    }

    @lombok.Data
    public static class OptimizationAction {
        private String type;
        private String issueType;
        private String priority;
        private String description;
        private String details;
        private String estimatedEffort;
    }
}