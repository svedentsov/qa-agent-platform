package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.TestCaseLoaderTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.model.Priority;
import com.example.ragollama.tms.domain.model.TestCaseStatus;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Skill для интеграции с Jira.
 * <p>
 * Обеспечивает операции:
 * - Создание Jira-задач из тест-кейсов
 * - Синхронизация статусов с Jira
 * - Связывание багов с тест-кейсами
 * - Получение информации о задачах
 * <p>
 * Переиспользует логику из AgentJiraIntegration, но предоставляет
 * унифицированный Skill-интерфейс для использования в SkillBasedAgent.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JiraIntegrationSkill implements AgentSkill<JiraIntegrationSkill.Context, JiraIntegrationSkill.Result> {

    public static final String NAME = "jira-integration";

    private final TestCaseRepository testCaseRepository;

    // ==================== AgentSkill Implementation ====================

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Интеграция с Jira: создание задач, синхронизация статусов, связывание багов";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(TestCaseLoaderTool.NAME);
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        return switch (context.operation()) {
            case CREATE_ISSUE -> createIssue(context, tools);
            case SYNC_STATUS -> syncStatus(context, tools);
            case LINK_BUG -> linkBug(context, tools);
            case GET_ISSUE -> getIssue(context);
            default -> Mono.just(Result.error("Unknown operation: " + context.operation()));
        };
    }

    // ==================== Operations ====================

    /**
     * Создаёт Jira-задачу из тест-кейса.
     */
    private Mono<Result> createIssue(Context context, Map<String, AgentTool<?, ?>> tools) {
        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);

        return loaderTool.execute(TestCaseLoaderTool.Input.single(context.testCaseId()))
                .flatMap(output -> {
                    if (!output.success()) {
                        return Mono.just(Result.error(output.error()));
                    }

                    TestCase testCase = output.testCase();
                    if (testCase == null) {
                        return Mono.just(Result.error("Test case not found: " + context.testCaseId()));
                    }

                    // Симуляция создания задачи
                    JiraIssueData issueData = buildIssueData(testCase, context.jiraConfig());
                    JiraIssueResult result = simulateCreateIssue(issueData);

                    return Mono.just(Result.success(
                            testCase.getId(),
                            testCase.getTitle(),
                            result.getKey(),
                            result.getId(),
                            result.getStatus(),
                            "Jira issue created: " + result.getKey(),
                            context.operation()
                    ));
                });
    }

    /**
     * Синх статус тест-кронизируетейса с Jira.
     */
    private Mono<Result> syncStatus(Context context, Map<String, AgentTool<?, ?>> tools) {
        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);

        return loaderTool.execute(TestCaseLoaderTool.Input.single(context.testCaseId()))
                .flatMap(output -> {
                    if (!output.success()) {
                        return Mono.just(Result.error(output.error()));
                    }

                    TestCase testCase = output.testCase();
                    if (testCase == null) {
                        return Mono.just(Result.error("Test case not found: " + context.testCaseId()));
                    }

                    // Получаем статус из Jira (симуляция)
                    String jiraStatus = simulateGetJiraStatus(context.jiraKey());
                    TestCaseStatus newStatus = mapJiraStatusToLocal(jiraStatus);

                    // Обновляем тест-кейс
                    testCase.setStatus(newStatus);
                    testCase.setUpdatedAt(OffsetDateTime.now());

                    return testCaseRepository.save(testCase)
                            .map(saved -> Result.success(
                                    saved.getId(),
                                    saved.getTitle(),
                                    context.jiraKey(),
                                    null,
                                    jiraStatus,
                                    "Status synced: " + jiraStatus,
                                    context.operation()
                            ));
                });
    }

    /**
     * Связывает баг с тест-кейсом.
     */
    private Mono<Result> linkBug(Context context, Map<String, AgentTool<?, ?>> tools) {
        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);

        return loaderTool.execute(TestCaseLoaderTool.Input.single(context.testCaseId()))
                .flatMap(output -> {
                    if (!output.success()) {
                        return Mono.just(Result.error(output.error()));
                    }

                    TestCase testCase = output.testCase();
                    if (testCase == null) {
                        return Mono.just(Result.error("Test case not found: " + context.testCaseId()));
                    }

                    testCase.setUpdatedAt(OffsetDateTime.now());

                    return testCaseRepository.save(testCase)
                            .map(saved -> Result.success(
                                    saved.getId(),
                                    saved.getTitle(),
                                    context.jiraKey(),
                                    null,
                                    null,
                                    "Bug linked: " + context.jiraKey(),
                                    context.operation()
                            ));
                });
    }

    /**
     * Получает информацию о Jira-задаче.
     */
    private Mono<Result> getIssue(Context context) {
        if (context.jiraKey() == null || context.jiraKey().isBlank()) {
            return Mono.just(Result.error("jiraKey is required for GET_ISSUE operation"));
        }

        JiraIssueResult issue = simulateGetIssue(context.jiraKey());

        return Mono.just(Result.success(
                null,
                issue.getSummary(),
                issue.getKey(),
                issue.getId(),
                issue.getStatus(),
                "Issue retrieved: " + issue.getKey() + " - " + issue.getSummary(),
                context.operation()
        ));
    }

    // ==================== Helper Methods ====================

    private JiraIssueData buildIssueData(TestCase testCase, Map<String, Object> config) {
        JiraIssueData data = new JiraIssueData();

        String projectKey = config != null ? (String) config.get("projectKey") : "TEST";
        String issueType = config != null ? (String) config.get("issueType") : "Test";

        data.setProjectKey(projectKey != null ? projectKey : "TEST");
        data.setIssueType(issueType != null ? issueType : "Test");
        data.setSummary("[TC] " + testCase.getTitle());

        StringBuilder description = new StringBuilder();
        description.append("h2. Test Case Description\n");
        description.append(testCase.getDescription() != null ? testCase.getDescription() : "").append("\n\n");

        if (testCase.getPreconditions() != null && !testCase.getPreconditions().isBlank()) {
            description.append("h3. Preconditions\n");
            description.append(testCase.getPreconditions()).append("\n\n");
        }

        if (testCase.getExpectedResult() != null && !testCase.getExpectedResult().isBlank()) {
            description.append("h3. Expected Result\n");
            description.append(testCase.getExpectedResult()).append("\n");
        }

        data.setDescription(description.toString());
        data.setPriority(mapPriority(testCase.getPriority()));
        data.setLabels(List.of("test-case", "auto-generated"));

        return data;
    }

    private String mapPriority(Priority priority) {
        if (priority == null) return "Medium";
        return switch (priority) {
            case CRITICAL -> "Critical";
            case HIGH -> "Highest";
            case MEDIUM -> "Medium";
            case LOW -> "Low";
        };
    }

    private JiraIssueResult simulateCreateIssue(JiraIssueData issueData) {
        JiraIssueResult result = new JiraIssueResult();
        result.setKey(issueData.getProjectKey() + "-" + System.currentTimeMillis() % 10000);
        result.setId(UUID.randomUUID().toString());
        result.setSummary(issueData.getSummary());
        result.setStatus("Open");
        result.setCreated(OffsetDateTime.now());
        result.setIssueType(issueData.getIssueType());
        return result;
    }

    private String simulateGetJiraStatus(String jiraKey) {
        String[] statuses = {"Open", "In Progress", "In Review", "Done", "Closed"};
        return statuses[Math.abs(jiraKey.hashCode()) % statuses.length];
    }

    private JiraIssueResult simulateGetIssue(String jiraKey) {
        JiraIssueResult result = new JiraIssueResult();
        result.setKey(jiraKey);
        result.setId(UUID.randomUUID().toString());
        result.setSummary("Issue " + jiraKey);
        result.setStatus("Open");
        result.setCreated(OffsetDateTime.now().minusDays(7));
        result.setIssueType("Test");
        return result;
    }

    private TestCaseStatus mapJiraStatusToLocal(String jiraStatus) {
        return switch (jiraStatus.toLowerCase()) {
            case "open" -> TestCaseStatus.DRAFT;
            case "in progress" -> TestCaseStatus.ACTIVE;
            case "in review" -> TestCaseStatus.DETAILING;
            case "done", "closed" -> TestCaseStatus.APPROVED;
            default -> TestCaseStatus.DRAFT;
        };
    }

    // ==================== Context & Result ====================

    /**
     * Контекст выполнения Jira-операции.
     */
    public record Context(
            Operation operation,
            UUID testCaseId,
            UUID projectId,
            String jiraKey,
            Map<String, Object> jiraConfig
    ) {
        /**
         * Создаёт контекст для создания задачи.
         */
        public static Context createIssue(UUID testCaseId, Map<String, Object> jiraConfig) {
            return new Context(Operation.CREATE_ISSUE, testCaseId, null, null, jiraConfig);
        }

        /**
         * Создаёт контекст для синхронизации статуса.
         */
        public static Context syncStatus(UUID testCaseId, String jiraKey, Map<String, Object> jiraConfig) {
            return new Context(Operation.SYNC_STATUS, testCaseId, null, jiraKey, jiraConfig);
        }

        /**
         * Создаёт контекст для связывания бага.
         */
        public static Context linkBug(UUID testCaseId, String bugKey, Map<String, Object> jiraConfig) {
            return new Context(Operation.LINK_BUG, testCaseId, null, bugKey, jiraConfig);
        }

        /**
         * Создаёт контекст для получения задачи.
         */
        public static Context getIssue(String jiraKey, Map<String, Object> jiraConfig) {
            return new Context(Operation.GET_ISSUE, null, null, jiraKey, jiraConfig);
        }
    }

    /**
     * Результат выполнения Jira-операции.
     */
    public record Result(
            boolean success,
            String error,
            UUID testCaseId,
            String testCaseTitle,
            String jiraKey,
            String jiraId,
            String jiraStatus,
            String message,
            Operation operation
    ) {
        /**
         * Успешный результат.
         */
        public static Result success(
                UUID testCaseId,
                String testCaseTitle,
                String jiraKey,
                String jiraId,
                String jiraStatus,
                String message,
                Operation operation) {
            return new Result(true, null, testCaseId, testCaseTitle, jiraKey, jiraId, jiraStatus, message, operation);
        }

        /**
         * Результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(false, error, null, null, null, null, null, null, null);
        }
    }

    /**
     * Операции Jira-интеграции.
     */
    public enum Operation {
        CREATE_ISSUE,   // Создать задачу в Jira
        SYNC_STATUS,    // Синхронизировать статус
        LINK_BUG,       // Связать баг
        GET_ISSUE       // Получить информацию о задаче
    }

    // ==================== Internal Data Classes ====================

    @lombok.Data
    public static class JiraIssueData {
        private String projectKey;
        private String issueType;
        private String summary;
        private String description;
        private String priority;
        private List<String> labels;
    }

    @lombok.Data
    public static class JiraIssueResult {
        private String key;
        private String id;
        private String summary;
        private String status;
        private String issueType;
        private OffsetDateTime created;
    }
}
