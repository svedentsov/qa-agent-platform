package com.example.ragollama.tms.application.service.statistics;

import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.model.Priority;
import com.example.ragollama.tms.domain.model.TestCaseStatus;
import com.example.ragollama.tms.domain.model.TestType;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Утилитный класс для сбора статистики по тест-кейсам.
 * Унифицирует сбор метрик, используемых в различных AI-агентах.
 */
@Component
public class TestCaseStatisticsCollector {

    /**
     * Собирает полную статистику по списку тест-кейсов.
     */
    public Map<String, Object> collectFullStats(List<TestCase> testCases) {
        Map<String, Object> stats = new HashMap<>();
        
        stats.put("totalTestCases", testCases.size());
        
        // Статус
        stats.put("activeTestCases", countByStatus(testCases, TestCaseStatus.ACTIVE));
        stats.put("draftTestCases", countByStatus(testCases, TestCaseStatus.DRAFT));
        stats.put("archivedTestCases", countByStatus(testCases, TestCaseStatus.ARCHIVED));
        
        // Типы тестов
        stats.put("positiveTests", countByType(testCases, TestType.POSITIVE));
        stats.put("negativeTests", countByType(testCases, TestType.NEGATIVE));
        stats.put("edgeCaseTests", countByType(testCases, TestType.EDGE_CASE));
        stats.put("securityTests", countByType(testCases, TestType.SECURITY));
        stats.put("performanceTests", countByType(testCases, TestType.PERFORMANCE));
        stats.put("integrationTests", countByType(testCases, TestType.INTEGRATION));
        stats.put("unitTests", countByType(testCases, TestType.UNIT));
        stats.put("e2eTests", countByType(testCases, TestType.E2E));
        
        // Приоритеты
        stats.put("highPriorityTests", countByPriority(testCases, Priority.HIGH));
        stats.put("mediumPriorityTests", countByPriority(testCases, Priority.MEDIUM));
        stats.put("lowPriorityTests", countByPriority(testCases, Priority.LOW));
        stats.put("criticalPriorityTests", countByPriority(testCases, Priority.HIGH));
        
        // Автоматизация
        stats.put("automatedTests", testCases.stream().filter(TestCase::isAutomated).count());
        stats.put("manualTests", testCases.stream().filter(tc -> !tc.isAutomated()).count());
        
        // Проценты
        int total = testCases.size();
        if (total > 0) {
            stats.put("automationRate", 
                    (double) testCases.stream().filter(TestCase::isAutomated).count() / total * 100);
            stats.put("positiveTestsPercentage", 
                    (double) countByType(testCases, TestType.POSITIVE) / total * 100);
            stats.put("negativeTestsPercentage", 
                    (double) countByType(testCases, TestType.NEGATIVE) / total * 100);
        } else {
            stats.put("automationRate", 0.0);
            stats.put("positiveTestsPercentage", 0.0);
            stats.put("negativeTestsPercentage", 0.0);
        }
        
        return stats;
    }

    /**
     * Собирает статистику покрытия для анализа coverage.
     */
    public Map<String, Object> collectCoverageStats(List<TestCase> testCases) {
        Map<String, Object> stats = new HashMap<>();
        
        stats.put("totalTestCases", testCases.size());
        stats.put("positiveTests", countByType(testCases, TestType.POSITIVE));
        stats.put("negativeTests", countByType(testCases, TestType.NEGATIVE));
        stats.put("edgeCaseTests", countByType(testCases, TestType.EDGE_CASE));
        stats.put("securityTests", countByType(testCases, TestType.SECURITY));
        stats.put("performanceTests", countByType(testCases, TestType.PERFORMANCE));
        stats.put("automatedTests", testCases.stream().filter(TestCase::isAutomated).count());
        stats.put("highPriorityTests", countByPriority(testCases, Priority.HIGH));
        
        return stats;
    }

    /**
     * Собирает статистику для quality gate анализа.
     */
    public Map<String, Object> collectQualityGateStats(List<TestCase> testCases) {
        Map<String, Object> stats = new HashMap<>();
        
        stats.put("totalTestCases", testCases.size());
        stats.put("activeTestCases", countByStatus(testCases, TestCaseStatus.ACTIVE));
        stats.put("draftTestCases", countByStatus(testCases, TestCaseStatus.DRAFT));
        stats.put("positiveTests", countByType(testCases, TestType.POSITIVE));
        stats.put("negativeTests", countByType(testCases, TestType.NEGATIVE));
        stats.put("edgeCaseTests", countByType(testCases, TestType.EDGE_CASE));
        stats.put("highPriorityTests", countByPriority(testCases, Priority.HIGH));
        stats.put("automatedTests", testCases.stream().filter(TestCase::isAutomated).count());
        
        // Дополнительные метрики для quality gate
        int total = testCases.size();
        if (total > 0) {
            long activeCount = countByStatus(testCases, TestCaseStatus.ACTIVE);
            long automatedCount = testCases.stream().filter(TestCase::isAutomated).count();
            
            stats.put("activePercentage", (double) activeCount / total * 100);
            stats.put("automationPercentage", (double) automatedCount / total * 100);
            stats.put("testTypeBalance", calculateTypeBalance(testCases));
        } else {
            stats.put("activePercentage", 0.0);
            stats.put("automationPercentage", 0.0);
            stats.put("testTypeBalance", 0.0);
        }
        
        return stats;
    }

    /**
     * Собирает распределение по типам тестов.
     */
    public Map<String, Long> collectTypeDistribution(List<TestCase> testCases) {
        Map<String, Long> distribution = new HashMap<>();
        
        for (TestType type : TestType.values()) {
            distribution.put(type.name(), countByType(testCases, type));
        }
        
        return distribution;
    }

    /**
     * Собирает распределение по приоритетам.
     */
    public Map<String, Long> collectPriorityDistribution(List<TestCase> testCases) {
        Map<String, Long> distribution = new HashMap<>();
        
        for (Priority priority : Priority.values()) {
            distribution.put(priority.name(), countByPriority(testCases, priority));
        }
        
        return distribution;
    }

    /**
     * Собирает распределение по статусам.
     */
    public Map<String, Long> collectStatusDistribution(List<TestCase> testCases) {
        Map<String, Long> distribution = new HashMap<>();
        
        for (TestCaseStatus status : TestCaseStatus.values()) {
            distribution.put(status.name(), countByStatus(testCases, status));
        }
        
        return distribution;
    }

    // ==================== Private Helpers ====================

    private long countByType(List<TestCase> testCases, TestType type) {
        return testCases.stream()
                .filter(tc -> tc.getType() == type)
                .count();
    }

    private long countByPriority(List<TestCase> testCases, Priority priority) {
        return testCases.stream()
                .filter(tc -> tc.getPriority() == priority)
                .count();
    }

    private long countByStatus(List<TestCase> testCases, TestCaseStatus status) {
        return testCases.stream()
                .filter(tc -> tc.getStatus() == status)
                .count();
    }

    /**
     * Вычисляет баланс типов тестов (насколько сбалансирован набор).
     * 1.0 = идеально сбалансирован, 0.0 = все тесты одного типа.
     */
    private double calculateTypeBalance(List<TestCase> testCases) {
        if (testCases.isEmpty()) {
            return 1.0;
        }
        
        int total = testCases.size();
        long positive = countByType(testCases, TestType.POSITIVE);
        long negative = countByType(testCases, TestType.NEGATIVE);
        long edgeCase = countByType(testCases, TestType.EDGE_CASE);
        
        // Идеальное распределение: 50% positive, 30% negative, 20% edge case
        double positiveDeviation = Math.abs(positive / (double) total - 0.5);
        double negativeDeviation = Math.abs(negative / (double) total - 0.3);
        double edgeCaseDeviation = Math.abs(edgeCase / (double) total - 0.2);
        
        // Баланс = 1 - среднее отклонение от идеала
        return Math.max(0, 1 - (positiveDeviation + negativeDeviation + edgeCaseDeviation) / 3);
    }
}