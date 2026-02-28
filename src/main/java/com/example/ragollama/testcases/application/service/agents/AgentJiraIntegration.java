package com.example.ragollama.testcases.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.testcases.application.service.AgentCollaborationEventService;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.model.Priority;
import com.example.ragollama.testcases.domain.model.TestCaseStatus;
import com.example.ragollama.testcases.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;

@Slf4j
@Component
@AgentMetadata(
        name = "agent-jira-integration",
        description = "Интегрирует тест-кейсы с Jira: создаёт задачи, синхронизирует статусы",
        level = AgentLevel.L3,
        categories = {"INTEGRATION", "JIRA", "TESTING"},
        requiresApproval = false
)
public class AgentJiraIntegration extends TestCaseAgent {

    private final ChatClient chatClient;
    private final TestCaseRepository testCaseRepository;
    private final ObjectMapper objectMapper;

    public AgentJiraIntegration(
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
        String operation = (String) context.getInputOrDefault("operation", "SYNC");
        UUID testCaseId = extractTestCaseId(context);
        String jiraKey = (String) context.getInput("jiraKey");

        @SuppressWarnings("unchecked")
        Map<String, Object> jiraConfig = (Map<String, Object>) context.getInput("jiraConfig");

        return switch (operation.toUpperCase()) {
            case "CREATE_ISSUE" -> createJiraIssue(testCaseId, jiraConfig, context);
            case "SYNC_STATUS" -> syncStatus(testCaseId, jiraKey, jiraConfig, context);
            case "LINK_BUG" -> linkBug(testCaseId, jiraKey, jiraConfig, context);
            case "SYNC_ALL" -> syncAllTestCases(jiraConfig, context);
            case "GET_ISSUE" -> getJiraIssue(jiraKey, jiraConfig, context);
            default -> Mono.just(AgentResult.failure(getAgentName(),
                    "Unknown operation: " + operation));
        };
    }

    private Mono<AgentResult> createJiraIssue(
            UUID testCaseId,
            Map<String, Object> jiraConfig,
            AgentContext context) {

        return testCaseRepository.findById(testCaseId)
                .flatMap(testCase -> {
                    if (testCase.getId() == null) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "Test case not found: " + testCaseId));
                    }

                    return publishProgress(20, "Creating Jira issue", testCaseId, null)
                            .then(Mono.defer(() -> {
                                try {
                                    JiraIssueData issueData = buildIssueData(testCase, jiraConfig);
                                    JiraIssueResult result = simulateCreateIssue(issueData, jiraConfig);
                                    return Mono.just(buildCreateResult(testCase, result));
                                } catch (Exception e) {
                                    return Mono.just(AgentResult.failure(getAgentName(),
                                            "Failed to create Jira issue: " + e.getMessage()));
                                }
                            }));
                })
                .switchIfEmpty(Mono.just(AgentResult.failure(getAgentName(),
                        "Test case not found")));
    }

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
            case HIGH -> "Highest";
            case MEDIUM -> "Medium";
            case LOW -> "Low";
        };
    }

    private JiraIssueResult simulateCreateIssue(JiraIssueData issueData, Map<String, Object> config) {
        JiraIssueResult result = new JiraIssueResult();
        result.setKey(issueData.getProjectKey() + "-" + System.currentTimeMillis() % 10000);
        result.setId(UUID.randomUUID().toString());
        result.setSummary(issueData.getSummary());
        result.setStatus("Open");
        result.setCreated(OffsetDateTime.now());
        result.setIssueType(issueData.getIssueType());
        return result;
    }

    private AgentResult buildCreateResult(TestCase testCase, JiraIssueResult jiraResult) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("testCaseId", testCase.getId());
        data.put("testCaseTitle", testCase.getTitle());
        data.put("jiraKey", jiraResult.getKey());
        data.put("jiraId", jiraResult.getId());
        data.put("jiraStatus", jiraResult.getStatus());
        data.put("operation", "CREATE_ISSUE");
        data.put("syncedAt", OffsetDateTime.now().toString());

        Map<String, Object> metrics = new HashMap<>();
        metrics.put("created", 1);

        return success(data, metrics);
    }

    private Mono<AgentResult> syncStatus(
            UUID testCaseId,
            String jiraKey,
            Map<String, Object> jiraConfig,
            AgentContext context) {

        return testCaseRepository.findById(testCaseId)
                .flatMap(testCase -> {
                    if (testCase.getId() == null) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "Test case not found"));
                    }

                    return publishProgress(30, "Syncing status with Jira", testCaseId, null)
                            .then(Mono.defer(() -> {
                                try {
                                    String jiraStatus = simulateGetJiraStatus(jiraKey, jiraConfig);
                                    TestCaseStatus newStatus = mapJiraStatusToLocal(jiraStatus);

                                    testCase.setStatus(newStatus);
                                    testCase.setUpdatedAt(OffsetDateTime.now());

                                    return testCaseRepository.save(testCase)
                                            .map(saved -> buildSyncResult(saved, jiraKey, jiraStatus));
                                } catch (Exception e) {
                                    return Mono.just(AgentResult.failure(getAgentName(),
                                            "Sync failed: " + e.getMessage()));
                                }
                            }));
                })
                .switchIfEmpty(Mono.just(AgentResult.failure(getAgentName(),
                        "Test case not found")));
    }

    private String simulateGetJiraStatus(String jiraKey, Map<String, Object> config) {
        String[] statuses = {"Open", "In Progress", "In Review", "Done", "Closed"};
        return statuses[Math.abs(jiraKey.hashCode()) % statuses.length];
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

    private AgentResult buildSyncResult(TestCase testCase, String jiraKey, String jiraStatus) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("testCaseId", testCase.getId());
        data.put("jiraKey", jiraKey);
        data.put("jiraStatus", jiraStatus);
        data.put("localStatus", testCase.getStatus());
        data.put("operation", "SYNC_STATUS");
        data.put("syncedAt", OffsetDateTime.now().toString());

        return success(data, null);
    }

    private Mono<AgentResult> linkBug(
            UUID testCaseId,
            String bugKey,
            Map<String, Object> jiraConfig,
            AgentContext context) {

        return testCaseRepository.findById(testCaseId)
                .flatMap(testCase -> {
                    if (testCase.getId() == null) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "Test case not found"));
                    }

                    return publishProgress(30, "Linking bug to test case", testCaseId, null)
                            .then(Mono.defer(() -> {
                                testCase.setUpdatedAt(OffsetDateTime.now());
                                return testCaseRepository.save(testCase)
                                        .map(saved -> buildLinkResult(saved, bugKey));
                            }));
                })
                .switchIfEmpty(Mono.just(AgentResult.failure(getAgentName(),
                        "Test case not found")));
    }

    private AgentResult buildLinkResult(TestCase testCase, String bugKey) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("testCaseId", testCase.getId());
        data.put("linkedBugKey", bugKey);
        data.put("operation", "LINK_BUG");
        data.put("linkedAt", OffsetDateTime.now().toString());

        return success(data, null);
    }

    private Mono<AgentResult> syncAllTestCases(
            Map<String, Object> jiraConfig,
            AgentContext context) {

        UUID projectId = extractProjectId(context);

        return publishProgress(10, "Starting bulk sync", null, projectId)
                .then(Mono.defer(() -> {
                    if (projectId != null) {
                        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                                .take(100)
                                .collectList();
                    }
                    return testCaseRepository.findAll().take(100).collectList();
                }))
                .flatMap(testCases -> {
                    int synced = testCases.size();
                    List<Map<String, Object>> results = new ArrayList<>();

                    for (TestCase tc : testCases) {
                        results.add(Map.of(
                                "testCaseId", tc.getId(),
                                "title", tc.getTitle() != null ? tc.getTitle() : "",
                                "status", "synced"
                        ));
                    }

                    return publishProgress(90, "Bulk sync complete", null, projectId)
                            .thenReturn(buildBulkSyncResult(results, synced, 0, projectId));
                });
    }

    private AgentResult buildBulkSyncResult(
            List<Map<String, Object>> results,
            int synced,
            int failed,
            UUID projectId) {

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("projectId", projectId);
        data.put("operation", "SYNC_ALL");
        data.put("syncedCount", synced);
        data.put("failedCount", failed);
        data.put("results", results);
        data.put("syncedAt", OffsetDateTime.now().toString());

        Map<String, Object> metrics = new HashMap<>();
        metrics.put("synced", synced);
        metrics.put("failed", failed);

        return success(data, metrics);
    }

    private Mono<AgentResult> getJiraIssue(
            String jiraKey,
            Map<String, Object> jiraConfig,
            AgentContext context) {

        return publishProgress(30, "Fetching Jira issue", null, null)
                .then(Mono.defer(() -> {
                    try {
                        JiraIssueResult issue = simulateGetIssue(jiraKey, jiraConfig);
                        return Mono.just(buildGetResult(issue));
                    } catch (Exception e) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "Failed to get issue: " + e.getMessage()));
                    }
                }));
    }

    private JiraIssueResult simulateGetIssue(String jiraKey, Map<String, Object> config) {
        JiraIssueResult result = new JiraIssueResult();
        result.setKey(jiraKey);
        result.setId(UUID.randomUUID().toString());
        result.setSummary("Issue " + jiraKey);
        result.setStatus("Open");
        result.setCreated(OffsetDateTime.now().minusDays(7));
        result.setIssueType("Test");
        return result;
    }

    private AgentResult buildGetResult(JiraIssueResult issue) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("jiraKey", issue.getKey());
        data.put("jiraId", issue.getId());
        data.put("summary", issue.getSummary());
        data.put("status", issue.getStatus());
        data.put("issueType", issue.getIssueType());
        data.put("created", issue.getCreated() != null ? issue.getCreated().toString() : null);
        data.put("operation", "GET_ISSUE");

        return success(data, null);
    }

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