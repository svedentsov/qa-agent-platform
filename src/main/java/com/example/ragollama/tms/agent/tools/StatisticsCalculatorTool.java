package com.example.ragollama.tms.agent.tools;

import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tool для расчёта статистики тест-кейсов.
 * Атомарная, детерминированная операция без использования LLM.
 * <p>
 * Используется в:
 * - TestReportGenerator
 * - TestCaseQualityGateAgent
 * - TestCoverageAnalyzerAgent
 */
@Slf4j
@Component
public class StatisticsCalculatorTool implements AgentTool<StatisticsCalculatorTool.Input, StatisticsCalculatorTool.Output> {

    public static final String NAME = "statistics-calculator";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Рассчитывает статистику по тест-кейсам: распределение по приоритетам, типам, статусам";
    }

    @Override
    public Mono<Output> execute(Input input) {
        if (input.testCases() == null || input.testCases().isEmpty()) {
            return Mono.just(Output.empty());
        }

        List<TestCase> testCases = input.testCases();

        return Mono.fromCallable(() -> calculateStatistics(testCases, input));
    }

    private Output calculateStatistics(List<TestCase> testCases, Input input) {
        int total = testCases.size();

        // Распределение по приоритетам
        Map<Priority, Long> byPriority = testCases.stream()
                .filter(tc -> tc.getPriority() != null)
                .collect(Collectors.groupingBy(TestCase::getPriority, Collectors.counting()));

        // Распределение по типам
        Map<TestType, Long> byType = testCases.stream()
                .filter(tc -> tc.getType() != null)
                .collect(Collectors.groupingBy(TestCase::getType, Collectors.counting()));

        // Распределение по статусам
        Map<TestCaseStatus, Long> byStatus = testCases.stream()
                .filter(tc -> tc.getStatus() != null)
                .collect(Collectors.groupingBy(TestCase::getStatus, Collectors.counting()));

        // Распределение по проектам (если применимо)
        Map<UUID, Long> byProject = testCases.stream()
                .filter(tc -> tc.getProjectId() != null)
                .collect(Collectors.groupingBy(TestCase::getProjectId, Collectors.counting()));

        // Количество активных тестов
        long activeCount = byStatus.getOrDefault(TestCaseStatus.ACTIVE, 0L);
        long draftCount = byStatus.getOrDefault(TestCaseStatus.DRAFT, 0L);
        long archivedCount = byStatus.getOrDefault(TestCaseStatus.ARCHIVED, 0L);

        // Количество по критичности (CRITICAL не существует в enum, используем HIGH)
        long criticalCount = 0L; // Priority.CRITICAL не определён
        long highCount = byPriority.getOrDefault(Priority.HIGH, 0L);
        long mediumCount = byPriority.getOrDefault(Priority.MEDIUM, 0L);
        long lowCount = byPriority.getOrDefault(Priority.LOW, 0L);

        // Количество по типам тестирования
        long positiveTests = byType.getOrDefault(TestType.POSITIVE, 0L);
        long negativeTests = byType.getOrDefault(TestType.NEGATIVE, 0L);
        long edgeCaseTests = byType.getOrDefault(TestType.EDGE_CASE, 0L);
        long securityTests = byType.getOrDefault(TestType.SECURITY, 0L);
        long integrationTests = byType.getOrDefault(TestType.INTEGRATION, 0L);

        // Баланс типов (отношение позитивных к негативным)
        double testTypeBalance = negativeTests > 0
                ? (double) positiveTests / negativeTests
                : positiveTests;

        // Процент автоматизации (если есть данные)
        long automatedCount = testCases.stream()
                .filter(TestCase::isAutomated)
                .count();
        double automationPercentage = total > 0 ? (double) automatedCount / total * 100 : 0;

        // Процент высокого приоритета
        double highPriorityPercentage = total > 0
                ? (double) (criticalCount + highCount) / total * 100
                : 0;

        return new Output(
                true,
                null,
                total,
                activeCount,
                draftCount,
                archivedCount,
                criticalCount,
                highCount,
                mediumCount,
                lowCount,
                positiveTests,
                negativeTests,
                edgeCaseTests,
                securityTests,
                integrationTests,
                automatedCount,
                automationPercentage,
                testTypeBalance,
                highPriorityPercentage,
                byPriority,
                byType,
                byStatus,
                byProject
        );
    }

    // ==================== Input & Output ====================

    /**
     * Входные данные для расчёта статистики.
     */
    public record Input(
            List<TestCase> testCases,
            boolean includeProjectBreakdown,
            boolean includeAutomationStats
    ) {
        /**
         * Создаёт входные данные для расчёта статистики.
         */
        public static Input of(List<TestCase> testCases) {
            return new Input(testCases, true, true);
        }

        /**
         * Создаёт входные данные без разбивки по проектам.
         */
        public static Input withoutProjects(List<TestCase> testCases) {
            return new Input(testCases, false, true);
        }

        /**
         * Создаёт минимальные входные данные.
         */
        public static Input minimal(List<TestCase> testCases) {
            return new Input(testCases, false, false);
        }
    }

    /**
     * Результат расчёта статистики.
     */
    public record Output(
            boolean success,
            String error,
            int totalTestCases,
            long activeTestCases,
            long draftTestCases,
            long archivedTestCases,
            long criticalPriorityTests,
            long highPriorityTests,
            long mediumPriorityTests,
            long lowPriorityTests,
            long positiveTests,
            long negativeTests,
            long edgeCaseTests,
            long securityTests,
            long integrationTests,
            long automatedTests,
            double automationPercentage,
            double testTypeBalance,
            double highPriorityPercentage,
            Map<Priority, Long> byPriority,
            Map<TestType, Long> byType,
            Map<TestCaseStatus, Long> byStatus,
            Map<UUID, Long> byProject
    ) {
        /**
         * Пустой результат.
         */
        public static Output empty() {
            return new Output(
                    true, null, 0,
                    0, 0, 0,
                    0, 0, 0, 0,
                    0, 0, 0, 0, 0,
                    0, 0, 0, 0,
                    Map.of(), Map.of(), Map.of(), Map.of()
            );
        }

        /**
         * Результат с ошибкой.
         */
        public static Output error(String error) {
            return new Output(
                    false, error, 0,
                    0, 0, 0,
                    0, 0, 0, 0,
                    0, 0, 0, 0, 0,
                    0, 0, 0, 0,
                    Map.of(), Map.of(), Map.of(), Map.of()
            );
        }

        /**
         * Возвращает общее количество тестов высокого и критического приоритета.
         */
        public long highAndCriticalCount() {
            return criticalPriorityTests + highPriorityTests;
        }

        /**
         * Возвращает процент негативных тестов.
         */
        public double negativeTestsPercentage() {
            return totalTestCases > 0
                    ? (double) negativeTests / totalTestCases * 100
                    : 0;
        }

        /**
         * Проверяет, есть ли тесты безопасности.
         */
        public boolean hasSecurityTests() {
            return securityTests > 0;
        }

        /**
         * Проверяет, есть ли негативные тесты.
         */
        public boolean hasNegativeTests() {
            return negativeTests > 0;
        }

        /**
         * Возвращает количество проектов.
         */
        public int projectCount() {
            return byProject != null ? byProject.size() : 0;
        }

        /**
         * Преобразует в Map для удобной сериализации.
         */
        public Map<String, Object> toMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("totalTestCases", totalTestCases);
            result.put("activeTestCases", activeTestCases);
            result.put("draftTestCases", draftTestCases);
            result.put("archivedTestCases", archivedTestCases);
            result.put("criticalPriorityTests", criticalPriorityTests);
            result.put("highPriorityTests", highPriorityTests);
            result.put("mediumPriorityTests", mediumPriorityTests);
            result.put("lowPriorityTests", lowPriorityTests);
            result.put("positiveTests", positiveTests);
            result.put("negativeTests", negativeTests);
            result.put("edgeCaseTests", edgeCaseTests);
            result.put("securityTests", securityTests);
            result.put("integrationTests", integrationTests);
            result.put("automatedTests", automatedTests);
            result.put("automationPercentage", automationPercentage);
            result.put("testTypeBalance", testTypeBalance);
            result.put("highPriorityPercentage", highPriorityPercentage);
            return result;
        }
    }
}