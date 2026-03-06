package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.QualityMetricsTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.model.Priority;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;
import java.util.Arrays;

/**
 * Skill для анализа покрытия проекта тестами.
 * <p>
 * Базовый аналитический скилл, который:
 * - Принимает список тест-кейсов с связью к требованиям/модулям
 * - Анализирует покрытие по модулям, требованиям, приоритетам
 * - Выявляет пробелы в покрытии
 * <p>
 * Переиспользуется в:
 * - TestCaseRecommendationAgent
 * - TestCoverageAnalyzerAgent
 */
@Slf4j
@Component
public class ProjectCoverageAnalysisSkill implements AgentSkill<ProjectCoverageAnalysisSkill.Context, ProjectCoverageAnalysisSkill.Result> {

    public static final String NAME = "project-coverage-analysis";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Анализирует покрытие проекта тестами по модулям, требованиям и приоритетам, выявляет пробелы";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(QualityMetricsTool.NAME);
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        if (context.testCases() == null || context.testCases().isEmpty()) {
            return Mono.just(Result.error("No test cases provided for coverage analysis"));
        }

        QualityMetricsTool qualityTool = (QualityMetricsTool) tools.get(QualityMetricsTool.NAME);

        return analyzeCoverage(context, qualityTool);
    }

    private Mono<Result> analyzeCoverage(Context context, QualityMetricsTool qualityTool) {
        List<TestCase> testCases = context.testCases();

        // Анализ покрытия по модулям
        Map<String, ModuleCoverage> moduleCoverage = analyzeModuleCoverage(testCases);

        // Анализ покрытия по требованиям
        Map<String, RequirementCoverage> requirementCoverage = analyzeRequirementCoverage(testCases, context.requirements());

        // Анализ покрытия по приоритетам
        Map<Priority, PriorityCoverage> priorityCoverage = analyzePriorityCoverage(testCases);

        // Выявление пробелов в покрытии
        List<CoverageGap> coverageGaps = identifyCoverageGaps(moduleCoverage, requirementCoverage, priorityCoverage);

        // Расчёт общих метрик покрытия
        CoverageMetrics metrics = calculateCoverageMetrics(moduleCoverage, requirementCoverage, priorityCoverage);

        // Выполнение QualityMetricsTool для получения дополнительных метрик
        return qualityTool.execute(QualityMetricsTool.Input.of(testCases))
                .map(qualityOutput -> {
                    // Добавляем качественные метрики к результату
                    Map<String, Object> qualityMetrics = qualityOutput.toMap();
                    
                    return Result.success(
                            moduleCoverage,
                            requirementCoverage,
                            priorityCoverage,
                            coverageGaps,
                            metrics,
                            qualityMetrics
                    );
                })
                .onErrorResume(e -> {
                    log.warn("Quality metrics calculation failed: {}", e.getMessage());
                    // Возвращаем результат без качественных метрик
                    return Mono.just(Result.success(
                            moduleCoverage,
                            requirementCoverage,
                            priorityCoverage,
                            coverageGaps,
                            metrics,
                            Collections.emptyMap()
                    ));
                });
    }

    private Map<String, ModuleCoverage> analyzeModuleCoverage(List<TestCase> testCases) {
        Map<String, List<TestCase>> moduleGroups = testCases.stream()
                .collect(Collectors.groupingBy(tc -> extractModuleName(tc)));

        return moduleGroups.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> {
                            List<TestCase> moduleCases = entry.getValue();
                            int automatedCount = (int) moduleCases.stream().filter(TestCase::isAutomated).count();
                            return new ModuleCoverage(
                                    entry.getKey(),
                                    moduleCases.size(),
                                    automatedCount,
                                    moduleCases.size() > 0 ? (double) automatedCount / moduleCases.size() * 100 : 0
                            );
                        }
                ));
    }

    private String extractModuleName(TestCase tc) {
        // Извлекаем модуль из названия тест-кейса или тегов
        String title = tc.getTitle();
        if (title != null) {
            // Простая эвристика: первое слово до ":" или "_" считается модулем
            String[] parts = title.split("[:_\\s]+");
            if (parts.length > 0) {
                return parts[0].toLowerCase();
            }
        }
        return "unknown";
    }

    private Map<String, RequirementCoverage> analyzeRequirementCoverage(
            List<TestCase> testCases,
            Map<String, Integer> requirements) {

        // Если требования не переданы, создаём пустую карту
        Map<String, Integer> reqsToAnalyze = requirements != null ? requirements : Collections.emptyMap();

        // Группируем тест-кейсы по требованиям
        Map<String, Long> testCountByRequirement = testCases.stream()
                .collect(Collectors.groupingBy(
                        tc -> extractRequirementId(tc),
                        Collectors.counting()
                ));

        // Рассчитываем покрытие для каждого требования
        return reqsToAnalyze.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> {
                            String reqId = entry.getKey();
                            int requiredTests = entry.getValue();
                            int actualTests = testCountByRequirement.getOrDefault(reqId, 0L).intValue();
                            double coveragePercent = requiredTests > 0 ? (double) actualTests / requiredTests * 100 : 0;

                            return new RequirementCoverage(
                                    reqId,
                                    requiredTests,
                                    actualTests,
                                    coveragePercent,
                                    actualTests >= requiredTests
                            );
                        }
                ));
    }

    private String extractRequirementId(TestCase tc) {
        // Извлекаем ID требования из описания или тегов
        String description = tc.getDescription();
        if (description != null && description.contains("REQ-")) {
            int start = description.indexOf("REQ-");
            int end = Math.min(start + 10, description.length());
            return description.substring(start, end);
        }
        return "REQ-" + tc.getId();
    }

    private Map<Priority, PriorityCoverage> analyzePriorityCoverage(List<TestCase> testCases) {
        Map<Priority, List<TestCase>> priorityGroups = testCases.stream()
                .collect(Collectors.groupingBy(tc -> tc.getPriority() != null ? tc.getPriority() : Priority.MEDIUM));

        return Arrays.stream(Priority.values())
                .collect(Collectors.toMap(
                        priority -> priority,
                        priority -> {
                            List<TestCase> priorityCases = priorityGroups.getOrDefault(priority, Collections.emptyList());
                            int automatedCount = (int) priorityCases.stream().filter(TestCase::isAutomated).count();

                            return new PriorityCoverage(
                                    priority,
                                    priorityCases.size(),
                                    automatedCount,
                                    priorityCases.size() > 0 ? (double) automatedCount / priorityCases.size() * 100 : 0
                            );
                        }
                ));
    }

    private List<CoverageGap> identifyCoverageGaps(
            Map<String, ModuleCoverage> moduleCoverage,
            Map<String, RequirementCoverage> requirementCoverage,
            Map<Priority, PriorityCoverage> priorityCoverage) {

        List<CoverageGap> gaps = new ArrayList<>();

        // Находим модули с низким покрытием
        moduleCoverage.forEach((module, coverage) -> {
            if (coverage.totalTests() < 5) {
                gaps.add(new CoverageGap(
                        "MODULE",
                        module,
                        "Low test coverage",
                        "Only " + coverage.totalTests() + " tests for module",
                        Priority.HIGH
                ));
            }
            if (coverage.automationPercent() < 30) {
                gaps.add(new CoverageGap(
                        "MODULE_AUTOMATION",
                        module,
                        "Low automation",
                        "Only " + String.format("%.1f", coverage.automationPercent()) + "% automated",
                        Priority.MEDIUM
                ));
            }
        });

        // Находим требования с недостаточным покрытием
        requirementCoverage.forEach((reqId, coverage) -> {
            if (!coverage.isCovered()) {
                gaps.add(new CoverageGap(
                        "REQUIREMENT",
                        reqId,
                        "Insufficient requirement coverage",
                        "Required: " + coverage.requiredTests() + ", Actual: " + coverage.actualTests(),
                        Priority.HIGH
                ));
            }
        });

        // Находим приоритеты с недостаточным покрытием
        priorityCoverage.forEach((priority, coverage) -> {
            if (priority == Priority.CRITICAL && coverage.totalTests() == 0) {
                gaps.add(new CoverageGap(
                        "PRIORITY",
                        priority.name(),
                        "No critical priority tests",
                        "Critical tests are missing",
                        Priority.HIGH
                ));
            }
            if (priority == Priority.CRITICAL && coverage.automationPercent() < 50) {
                gaps.add(new CoverageGap(
                        "PRIORITY_AUTOMATION",
                        priority.name(),
                        "Low critical tests automation",
                        "Only " + String.format("%.1f", coverage.automationPercent()) + "% automated",
                        Priority.HIGH
                ));
            }
        });

        return gaps;
    }

    private CoverageMetrics calculateCoverageMetrics(
            Map<String, ModuleCoverage> moduleCoverage,
            Map<String, RequirementCoverage> requirementCoverage,
            Map<Priority, PriorityCoverage> priorityCoverage) {

        int totalModules = moduleCoverage.size();
        long modulesWithLowCoverage = moduleCoverage.values().stream()
                .filter(c -> c.totalTests() < 5)
                .count();

        int totalRequirements = requirementCoverage.size();
        long uncoveredRequirements = requirementCoverage.values().stream()
                .filter(c -> !c.isCovered())
                .count();

        int totalPriorities = priorityCoverage.size();
        long criticalGaps = priorityCoverage.entrySet().stream()
                .filter(e -> e.getKey() == Priority.CRITICAL)
                .filter(e -> e.getValue().totalTests() == 0 || e.getValue().automationPercent() < 50)
                .count();

        // Общий процент покрытия требований
        double requirementCoveragePercent = totalRequirements > 0
                ? (double) (totalRequirements - uncoveredRequirements) / totalRequirements * 100
                : 0;

        // Общий процент автоматизации
        double overallAutomationPercent = priorityCoverage.values().stream()
                .mapToDouble(PriorityCoverage::automationPercent)
                .average()
                .orElse(0);

        return new CoverageMetrics(
                totalModules,
                (int) modulesWithLowCoverage,
                totalRequirements,
                (int) uncoveredRequirements,
                requirementCoveragePercent,
                totalPriorities,
                (int) criticalGaps,
                overallAutomationPercent
        );
    }

    /**
     * Контекст выполнения анализа покрытия.
     */
    public record Context(
            List<TestCase> testCases,
            Map<String, Integer> requirements,  // requirementId -> expectedTestCount
            UUID projectId
    ) {
        public static Context of(List<TestCase> testCases) {
            return new Context(testCases, null, null);
        }

        public static Context of(List<TestCase> testCases, Map<String, Integer> requirements) {
            return new Context(testCases, requirements, null);
        }

        public static Context of(List<TestCase> testCases, UUID projectId) {
            return new Context(testCases, null, projectId);
        }
    }

    /**
     * Результат анализа покрытия.
     */
    public record Result(
            boolean success,
            String error,
            Map<String, ModuleCoverage> moduleCoverage,
            Map<String, RequirementCoverage> requirementCoverage,
            Map<Priority, PriorityCoverage> priorityCoverage,
            List<CoverageGap> coverageGaps,
            CoverageMetrics metrics,
            Map<String, Object> qualityMetrics
    ) {
        public static Result success(
                Map<String, ModuleCoverage> moduleCoverage,
                Map<String, RequirementCoverage> requirementCoverage,
                Map<Priority, PriorityCoverage> priorityCoverage,
                List<CoverageGap> coverageGaps,
                CoverageMetrics metrics,
                Map<String, Object> qualityMetrics) {
            return new Result(true, null, moduleCoverage, requirementCoverage, priorityCoverage, coverageGaps, metrics, qualityMetrics);
        }

        public static Result error(String error) {
            return new Result(false, error, null, null, null, null, null, null);
        }
    }

    /**
     * Покрытие модуля.
     */
    public record ModuleCoverage(
            String moduleName,
            int totalTests,
            int automatedTests,
            double automationPercent
    ) {}

    /**
     * Покрытие требования.
     */
    public record RequirementCoverage(
            String requirementId,
            int requiredTests,
            int actualTests,
            double coveragePercent,
            boolean isCovered
    ) {}

    /**
     * Покрытие по приоритету.
     */
    public record PriorityCoverage(
            Priority priority,
            int totalTests,
            int automatedTests,
            double automationPercent
    ) {}

    /**
     * Пробел в покрытии.
     */
    public record CoverageGap(
            String type,
            String entityId,
            String title,
            String description,
            Priority recommendedPriority
    ) {}

    /**
     * Общие метрики покрытия.
     */
    public record CoverageMetrics(
            int totalModules,
            int modulesWithLowCoverage,
            int totalRequirements,
            int uncoveredRequirements,
            double requirementCoveragePercent,
            int totalPriorities,
            int criticalGaps,
            double overallAutomationPercent
    ) {}
}
