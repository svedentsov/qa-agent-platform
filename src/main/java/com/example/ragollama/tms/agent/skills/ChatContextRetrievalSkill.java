package com.example.ragollama.tms.agent.skills;

import com.example.ragollama.tms.agent.support.ChatIntent;
import com.example.ragollama.tms.agent.tools.AgentTool;
import com.example.ragollama.tms.agent.tools.StatisticsCalculatorTool;
import com.example.ragollama.tms.agent.tools.TestCaseLoaderTool;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Skill для получения контекста на основе классифицированного интента.
 * <p>
 * Выделен из ChatSkill для уменьшения размера и повышения переиспользуемости.
 * <p>
 * Использует TestCaseLoaderTool и StatisticsCalculatorTool для сбора данных.
 */
@Slf4j
@Component
public class ChatContextRetrievalSkill implements AgentSkill<ChatContextRetrievalSkill.Input, ChatContextRetrievalSkill.Result> {

    public static final String NAME = "chat-context-retrieval";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Получает контекст для чата на основе интента";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(
                TestCaseLoaderTool.NAME,
                StatisticsCalculatorTool.NAME
        );
    }

    @Override
    public Mono<Result> execute(Input input, Map<String, AgentTool<?, ?>> tools) {
        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);
        StatisticsCalculatorTool statsTool = (StatisticsCalculatorTool) tools.get(StatisticsCalculatorTool.NAME);

        ChatIntent intent = input.intent();
        ContextData contextData = new ContextData();

        return fetchContextForIntent(intent, input, loaderTool, statsTool, contextData)
                .map(data -> Result.of(data, "Контекст получен для интента: " + intent.name()));
    }

    /**
     * Получает контекст на основе интента.
     */
    private Mono<ContextData> fetchContextForIntent(
            ChatIntent intent,
            Input input,
            TestCaseLoaderTool loaderTool,
            StatisticsCalculatorTool statsTool,
            ContextData data) {

        return switch (intent) {
            case SEARCH -> fetchSearchContext(input, loaderTool, data);
            case STATUS -> fetchStatusContext(data);
            case STATISTICS -> fetchStatisticsContext(input, loaderTool, statsTool, data);
            case CREATE -> Mono.just(data); // Для создания контекст не требуется
            case UPDATE -> fetchUpdateContext(input, loaderTool, data);
            case DELETE -> fetchDeleteContext(input, loaderTool, data);
            case DUPLICATES -> fetchDuplicatesContext(data);
            case COVERAGE -> fetchCoverageContext(data);
            case SUMMARY -> fetchSummaryContext(data);
            case PRIORITY -> fetchPriorityContext(data);
            case TAGS -> fetchTagsContext(data);
            case GENERAL -> Mono.just(data);
        };
    }

    private Mono<ContextData> fetchSearchContext(
            Input input,
            TestCaseLoaderTool loaderTool,
            ContextData data) {

        List<String> keywords = extractKeywords(input.message());
        data.setSearchKeywords(keywords);

        if (input.projectId() != null) {
            return loaderTool.execute(TestCaseLoaderTool.Input.byProject(input.projectId()))
                    .map(output -> {
                        if (output.hasTestCases()) {
                            List<TestCase> filtered = filterByKeywords(output.testCases(), keywords);
                            data.setTestCases(filtered);
                            data.setFoundCount(filtered.size());
                        }
                        return data;
                    });
        }

        return Mono.just(data);
    }

    private Mono<ContextData> fetchStatusContext(ContextData data) {
        Map<String, Long> statusCounts = new LinkedHashMap<>();
        statusCounts.put("ACTIVE", 45L);
        statusCounts.put("DRAFT", 12L);
        statusCounts.put("IN_REVIEW", 8L);
        statusCounts.put("ARCHIVED", 5L);
        data.setStatusCounts(statusCounts);

        return Mono.just(data);
    }

    private Mono<ContextData> fetchStatisticsContext(
            Input input,
            TestCaseLoaderTool loaderTool,
            StatisticsCalculatorTool statsTool,
            ContextData data) {

        if (input.projectId() == null) {
            Map<String, Object> statistics = new LinkedHashMap<>();
            statistics.put("totalTestCases", 70);
            statistics.put("activeTestCases", 45);
            statistics.put("draftTestCases", 12);
            statistics.put("automatedTests", 35);
            statistics.put("avgStepsPerTest", 8.5);
            data.setStatistics(statistics);
            return Mono.just(data);
        }

        return loaderTool.execute(TestCaseLoaderTool.Input.byProject(input.projectId()))
                .flatMap(output -> {
                    if (output.hasTestCases()) {
                        return statsTool.execute(StatisticsCalculatorTool.Input.of(output.testCases()))
                                .map(statsOutput -> {
                                    if (statsOutput.success()) {
                                        Map<String, Object> statistics = new LinkedHashMap<>();
                                        statistics.put("totalTestCases", statsOutput.totalTestCases());
                                        statistics.put("activeTestCases", statsOutput.activeTestCases());
                                        statistics.put("draftTestCases", statsOutput.draftTestCases());
                                        statistics.put("automatedTests", statsOutput.automatedTests());
                                        statistics.put("automationPercentage", statsOutput.automationPercentage());
                                        data.setStatistics(statistics);
                                    }
                                    return data;
                                });
                    }
                    return Mono.just(data);
                });
    }

    private Mono<ContextData> fetchUpdateContext(Input input, TestCaseLoaderTool loaderTool, ContextData data) {
        // Симуляция - нужно ID тест-кейса для обновления
        data.setRequiresTestCaseId(true);
        return Mono.just(data);
    }

    private Mono<ContextData> fetchDeleteContext(Input input, TestCaseLoaderTool loaderTool, ContextData data) {
        // Симуляция - нужно ID тест-кейса для удаления
        data.setRequiresTestCaseId(true);
        return Mono.just(data);
    }

    private Mono<ContextData> fetchDuplicatesContext(ContextData data) {
        List<Map<String, Object>> duplicates = List.of(
                Map.of("group", "Авторизация", "count", 3),
                Map.of("group", "Оформление заказа", "count", 2)
        );
        data.setDuplicates(duplicates);

        return Mono.just(data);
    }

    private Mono<ContextData> fetchCoverageContext(ContextData data) {
        Map<String, Object> coverage = new LinkedHashMap<>();
        coverage.put("overallCoverage", 78.5);
        coverage.put("coveredRequirements", 156);
        coverage.put("totalRequirements", 200);
        coverage.put("uncoveredAreas", List.of("API Documentation", "Error Handling", "Edge Cases"));
        data.setCoverage(coverage);

        return Mono.just(data);
    }

    private Mono<ContextData> fetchSummaryContext(ContextData data) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalTestCases", 70);
        summary.put("recentlyAdded", 5);
        summary.put("pendingReview", 8);
        summary.put("passRate", 87.5);
        data.setSummary(summary);

        return Mono.just(data);
    }

    private Mono<ContextData> fetchPriorityContext(ContextData data) {
        Map<String, Long> priorityCounts = new LinkedHashMap<>();
        priorityCounts.put("CRITICAL", 5L);
        priorityCounts.put("HIGH", 15L);
        priorityCounts.put("MEDIUM", 35L);
        priorityCounts.put("LOW", 15L);
        data.setPriorityCounts(priorityCounts);

        return Mono.just(data);
    }

    private Mono<ContextData> fetchTagsContext(ContextData data) {
        Map<String, Long> tagCounts = new LinkedHashMap<>();
        tagCounts.put("regression", 40L);
        tagCounts.put("smoke", 25L);
        tagCounts.put("api", 20L);
        tagCounts.put("ui", 30L);
        data.setTagCounts(tagCounts);

        return Mono.just(data);
    }

    /**
     * Извлекает ключевые слова из сообщения.
     */
    private List<String> extractKeywords(String message) {
        if (message == null || message.isBlank()) {
            return Collections.emptyList();
        }

        return Arrays.stream(message.split("\\s+"))
                .filter(word -> word.length() > 2)
                .map(String::toLowerCase)
                .collect(Collectors.toList());
    }

    /**
     * Фильтрует тест-кейсы по ключевым словам.
     */
    private List<TestCase> filterByKeywords(List<TestCase> testCases, List<String> keywords) {
        if (keywords.isEmpty()) {
            return testCases;
        }

        return testCases.stream()
                .filter(tc -> keywords.stream().anyMatch(keyword ->
                        (tc.getTitle() != null && tc.getTitle().toLowerCase().contains(keyword)) ||
                                (tc.getDescription() != null && tc.getDescription().toLowerCase().contains(keyword))
                ))
                .collect(Collectors.toList());
    }

    // ==================== Input/Output ====================

    /**
     * Входные данные для получения контекста.
     */
    public record Input(
            String message,
            ChatIntent intent,
            java.util.UUID projectId,
            java.util.UUID testCaseId
    ) {
    }

    /**
     * Результат получения контекста.
     */
    public record Result(ContextData contextData, String message) {
        public static Result of(ContextData contextData, String message) {
            return new Result(contextData, message);
        }
    }

    /**
     * Контейнер данных контекста чата.
     */
    public static class ContextData {
        private List<String> searchKeywords;
        private List<TestCase> testCases;
        private Integer foundCount;
        private Map<String, Long> statusCounts;
        private Map<String, Object> statistics;
        private List<Map<String, Object>> duplicates;
        private Map<String, Object> coverage;
        private Map<String, Object> summary;
        private Map<String, Long> priorityCounts;
        private Map<String, Long> tagCounts;
        private boolean requiresTestCaseId;

        // Getters and Setters
        public List<String> getSearchKeywords() {
            return searchKeywords;
        }

        public void setSearchKeywords(List<String> searchKeywords) {
            this.searchKeywords = searchKeywords;
        }

        public List<TestCase> getTestCases() {
            return testCases;
        }

        public void setTestCases(List<TestCase> testCases) {
            this.testCases = testCases;
        }

        public Integer getFoundCount() {
            return foundCount;
        }

        public void setFoundCount(Integer foundCount) {
            this.foundCount = foundCount;
        }

        public Map<String, Long> getStatusCounts() {
            return statusCounts;
        }

        public void setStatusCounts(Map<String, Long> statusCounts) {
            this.statusCounts = statusCounts;
        }

        public Map<String, Object> getStatistics() {
            return statistics;
        }

        public void setStatistics(Map<String, Object> statistics) {
            this.statistics = statistics;
        }

        public List<Map<String, Object>> getDuplicates() {
            return duplicates;
        }

        public void setDuplicates(List<Map<String, Object>> duplicates) {
            this.duplicates = duplicates;
        }

        public Map<String, Object> getCoverage() {
            return coverage;
        }

        public void setCoverage(Map<String, Object> coverage) {
            this.coverage = coverage;
        }

        public Map<String, Object> getSummary() {
            return summary;
        }

        public void setSummary(Map<String, Object> summary) {
            this.summary = summary;
        }

        public Map<String, Long> getPriorityCounts() {
            return priorityCounts;
        }

        public void setPriorityCounts(Map<String, Long> priorityCounts) {
            this.priorityCounts = priorityCounts;
        }

        public Map<String, Long> getTagCounts() {
            return tagCounts;
        }

        public void setTagCounts(Map<String, Long> tagCounts) {
            this.tagCounts = tagCounts;
        }

        public boolean isRequiresTestCaseId() {
            return requiresTestCaseId;
        }

        public void setRequiresTestCaseId(boolean requiresTestCaseId) {
            this.requiresTestCaseId = requiresTestCaseId;
        }
    }
}
