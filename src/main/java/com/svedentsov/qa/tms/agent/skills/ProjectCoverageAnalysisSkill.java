package com.svedentsov.qa.tms.agent.skills;

import com.svedentsov.qa.tms.agent.domain.entity.AgentCoverageMatrix;
import com.svedentsov.qa.tms.agent.service.AgentCoverageService;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.agent.tools.QualityMetricsTool;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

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
public class ProjectCoverageAnalysisSkill implements AgentSkill<ProjectCoverageAnalysisSkill.Context> {

    public static final String NAME = "project-coverage-analysis";

    private final AgentCoverageService coverageService;
    private final TestCaseRepository testCaseRepository;

    public ProjectCoverageAnalysisSkill(
            AgentCoverageService coverageService,
            TestCaseRepository testCaseRepository) {
        this.coverageService = coverageService;
        this.testCaseRepository = testCaseRepository;
    }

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
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(AgentSkillResult.failure(NAME, "Отсутствуют необходимые инструменты: " + missing));
        }

        QualityMetricsTool qualityTool = (QualityMetricsTool) tools.get(QualityMetricsTool.NAME);

        return loadTestCases(context)
                .flatMap(testCases -> {
                    if (testCases.isEmpty()) {
                        return Mono.just(AgentSkillResult.failure(NAME, "No test cases provided for coverage analysis"));
                    }
                    return analyzeCoverage(context.withTestCases(testCases), qualityTool);
                });
    }

    private Mono<List<TestCase>> loadTestCases(Context context) {
        if (context.testCases() != null && !context.testCases().isEmpty()) {
            return Mono.just(context.testCases());
        }
        if (context.testCaseIds() != null && !context.testCaseIds().isEmpty()) {
            return testCaseRepository.findAllById(context.testCaseIds()).collectList();
        }
        if (context.projectId() != null) {
            return testCaseRepository
                    .findAllByProjectIdAndStatusNotOrderByCreatedAtDesc(context.projectId(), TestCaseStatus.ARCHIVED)
                    .collectList();
        }
        return Mono.just(List.of());
    }

    private Mono<AgentSkillResult> analyzeCoverage(Context context, QualityMetricsTool qualityTool) {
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

        // Сохранение результатов анализа в БД (если указан projectId и agentName)
        Mono<Void> saveCoverageMono = saveCoverageResults(context, moduleCoverage, priorityCoverage);

        // Выполнение QualityMetricsTool для получения дополнительных метрик
        return saveCoverageMono
                .then(qualityTool.execute(QualityMetricsTool.Input.of(testCases)))
                .map(qualityOutput -> {
                    // Добавляем качественные метрики к результату
                    Map<String, Object> qualityMetrics = qualityOutput.toMap();

                    return AgentSkillResult.success(NAME, Map.of(
                            "testCaseCount", testCases.size(),
                            "analyzedFrom", analyzeSource(context),
                            "moduleCoverage", moduleCoverage,
                            "requirementCoverage", requirementCoverage,
                            "priorityCoverage", priorityCoverage,
                            "coverageGaps", coverageGaps,
                            "metrics", metrics,
                            "qualityMetrics", qualityMetrics
                    ));
                })
                .onErrorResume(e -> {
                    log.warn("Quality metrics calculation failed: {}", e.getMessage());
                    // Возвращаем результат без качественных метрик
                    return Mono.just(AgentSkillResult.success(NAME, Map.of(
                            "testCaseCount", testCases.size(),
                            "analyzedFrom", analyzeSource(context),
                            "moduleCoverage", moduleCoverage,
                            "requirementCoverage", requirementCoverage,
                            "priorityCoverage", priorityCoverage,
                            "coverageGaps", coverageGaps,
                            "metrics", metrics,
                            "qualityMetrics", Collections.emptyMap()
                    )));
                });
    }

    /**
     * Сохраняет результаты анализа покрытия в БД.
     */
    private String analyzeSource(Context context) {
        if (context.testCaseIds() != null && !context.testCaseIds().isEmpty()) {
            return "test-case-ids";
        }
        if (context.projectId() != null) {
            return "project";
        }
        if (context.testCases() != null && !context.testCases().isEmpty()) {
            return "provided-test-cases";
        }
        return "empty";
    }

    private Mono<Void> saveCoverageResults(
            Context context,
            Map<String, ModuleCoverage> moduleCoverage,
            Map<Priority, PriorityCoverage> priorityCoverage) {

        // Если нет projectId или agentName, пропускаем сохранение
        if (context.projectId() == null || context.agentName() == null) {
            log.debug("Skipping coverage save: projectId={}, agentName={}", context.projectId(), context.agentName());
            return Mono.empty();
        }

        String agentName = context.agentName();
        UUID projectId = context.projectId();

        log.debug("Saving coverage results for agent={}, project={}", agentName, projectId);

        // Подготовка данных по модулям (COMPONENT coverage type)
        Map<String, AgentCoverageService.CoverageData> componentData = moduleCoverage.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        e -> AgentCoverageService.CoverageData.of(
                                e.getValue().totalTests(),
                                e.getValue().automationPercent()
                        )
                ));

        // Подготовка данных по приоритетам (TEST_TYPE coverage type)
        Map<String, AgentCoverageService.CoverageData> priorityData = priorityCoverage.entrySet().stream()
                .collect(Collectors.toMap(
                        e -> e.getKey().name(),
                        e -> AgentCoverageService.CoverageData.of(
                                e.getValue().totalTests(),
                                e.getValue().automationPercent()
                        )
                ));

        // Сохраняем оба типа покрытия параллельно
        return Mono.when(
                coverageService.saveBatchCoverage(agentName, projectId, AgentCoverageMatrix.CoverageType.COMPONENT, componentData),
                coverageService.saveBatchCoverage(agentName, projectId, AgentCoverageMatrix.CoverageType.TEST_TYPE, priorityData)
        ).then();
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
            UUID projectId,
            String agentName,
            List<UUID> testCaseIds
    ) {
        public static Context of(List<TestCase> testCases) {
            return new Context(testCases, null, null, null, null);
        }

        public static Context of(List<TestCase> testCases, Map<String, Integer> requirements) {
            return new Context(testCases, requirements, null, null, null);
        }

        public static Context of(List<TestCase> testCases, UUID projectId) {
            return new Context(testCases, null, projectId, null, null);
        }

        public static Context of(List<TestCase> testCases, UUID projectId, String agentName) {
            return new Context(testCases, null, projectId, agentName, null);
        }

        public static Context of(List<TestCase> testCases, Map<String, Integer> requirements, UUID projectId, String agentName) {
            return new Context(testCases, requirements, projectId, agentName, null);
        }

        public static Context forProject(UUID projectId, Map<String, Integer> requirements, String agentName) {
            return new Context(null, requirements, projectId, agentName, null);
        }

        public static Context forTestCaseIds(List<UUID> testCaseIds, Map<String, Integer> requirements, UUID projectId, String agentName) {
            return new Context(null, requirements, projectId, agentName, testCaseIds);
        }

        public Context withTestCases(List<TestCase> testCases) {
            return new Context(testCases, requirements, projectId, agentName, testCaseIds);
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
    ) {
    }

    /**
     * Покрытие требования.
     */
    public record RequirementCoverage(
            String requirementId,
            int requiredTests,
            int actualTests,
            double coveragePercent,
            boolean isCovered
    ) {
    }

    /**
     * Покрытие по приоритету.
     */
    public record PriorityCoverage(
            Priority priority,
            int totalTests,
            int automatedTests,
            double automationPercent
    ) {
    }

    /**
     * Пробел в покрытии.
     */
    public record CoverageGap(
            String type,
            String entityId,
            String title,
            String description,
            Priority recommendedPriority
    ) {
    }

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
    ) {
    }
}
