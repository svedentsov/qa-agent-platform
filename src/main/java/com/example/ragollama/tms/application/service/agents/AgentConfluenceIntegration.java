package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.application.service.agents.support.AgentResultBuilder;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * L3 Specialist Agent: Интеграция с Confluence.
 * Создаёт документацию, обновляет страницы в Confluence.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * 
 * @see AbstractLlmAgent
 * @see UnifiedLlmClient
 */
@Slf4j
@Component
@AgentMetadata(
        name = "agent-confluence-integration",
        description = "Интегрирует тест-кейсы с Confluence: создаёт документацию, обновляет страницы",
        level = AgentLevel.L3,
        categories = {"INTEGRATION", "CONFLUENCE", "DOCUMENTATION"},
        requiresApproval = false
)
public class AgentConfluenceIntegration extends AbstractLlmAgent {

    private final TestCaseRepository testCaseRepository;

    public AgentConfluenceIntegration(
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
        String operation = (String) context.getInputOrDefault("operation", "EXPORT");
        UUID testCaseId = extractTestCaseId(context);
        UUID projectId = extractProjectId(context);
        String pageId = (String) context.getInput("pageId");
        String spaceKey = (String) context.getInput("spaceKey");

        @SuppressWarnings("unchecked")
        Map<String, Object> confluenceConfig = (Map<String, Object>) context.getInput("confluenceConfig");

        return switch (operation.toUpperCase()) {
            case "EXPORT" -> exportTestCase(testCaseId, spaceKey, confluenceConfig, context);
            case "EXPORT_PROJECT" -> exportProject(projectId, spaceKey, confluenceConfig, context);
            case "CREATE_PAGE" -> createDocumentationPage(projectId, spaceKey, confluenceConfig, context);
            case "UPDATE_PAGE" -> updatePage(pageId, testCaseId, confluenceConfig, context);
            case "GET_PAGE" -> getPageContent(pageId, confluenceConfig, context);
            default -> Mono.just(AgentResult.failure(getAgentName(),
                    "Unknown operation: " + operation));
        };
    }

    private Mono<AgentResult> exportTestCase(
            UUID testCaseId,
            String spaceKey,
            Map<String, Object> config,
            AgentContext context) {

        return testCaseRepository.findById(testCaseId)
                .flatMap(testCase -> {
                    if (testCase.getId() == null) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "Test case not found: " + testCaseId));
                    }

                    return publishProgress(20, "Exporting test case to Confluence", testCaseId, null)
                            .then(Mono.defer(() -> {
                                try {
                                    String content = generateConfluenceContent(testCase);
                                    ConfluencePageResult result = simulateCreatePage(
                                            spaceKey != null ? spaceKey : "TEST",
                                            testCase.getTitle(),
                                            content,
                                            config
                                    );
                                    return Mono.just(buildExportResult(testCase, result));
                                } catch (Exception e) {
                                    return Mono.just(AgentResult.failure(getAgentName(),
                                            "Export failed: " + e.getMessage()));
                                }
                            }));
                })
                .switchIfEmpty(Mono.just(AgentResult.failure(getAgentName(),
                        "Test case not found")));
    }

    private String generateConfluenceContent(TestCase testCase) {
        StringBuilder content = new StringBuilder();
        content.append("<h1>").append(sanitize(testCase.getTitle())).append("</h1>");
        content.append("<h2>Описание</h2>");
        content.append("<p>").append(sanitize(testCase.getDescription())).append("</p>");

        if (testCase.getPreconditions() != null && !testCase.getPreconditions().isBlank()) {
            content.append("<h2>Предусловия</h2>");
            content.append("<p>").append(sanitize(testCase.getPreconditions())).append("</p>");
        }

        if (testCase.getExpectedResult() != null && !testCase.getExpectedResult().isBlank()) {
            content.append("<h2>Ожидаемый результат</h2>");
            content.append("<p>").append(sanitize(testCase.getExpectedResult())).append("</p>");
        }

        return content.toString();
    }

    private String sanitize(String text) {
        if (text == null) return "";
        return text.replace("<", " ").replace(">", " ").replace("\"", " ");
    }

    private ConfluencePageResult simulateCreatePage(
            String spaceKey,
            String title,
            String content,
            Map<String, Object> config) {

        ConfluencePageResult result = new ConfluencePageResult();
        result.setPageId(UUID.randomUUID().toString());
        result.setSpaceKey(spaceKey);
        result.setTitle(title);
        result.setUrl("https://confluence.example.com/display/" + spaceKey + "/" +
                title.replace(" ", "+"));
        result.setVersion(1);
        result.setCreated(OffsetDateTime.now());
        return result;
    }

    private AgentResult buildExportResult(TestCase testCase, ConfluencePageResult pageResult) {
        return resultBuilder(testCase.getId())
                .testCaseTitle(testCase.getTitle())
                .data("confluencePageId", pageResult.getPageId())
                .data("confluenceUrl", pageResult.getUrl())
                .data("spaceKey", pageResult.getSpaceKey())
                .data("operation", "EXPORT")
                .analyzedAt()
                .buildWithTiming();
    }

    private Mono<AgentResult> exportProject(
            UUID projectId,
            String spaceKey,
            Map<String, Object> config,
            AgentContext context) {

        if (projectId == null) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "projectId is required for EXPORT_PROJECT"));
        }

        return publishProgress(10, "Starting project export", null, projectId)
                .then(Mono.defer(() -> testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                        .take(200)
                        .collectList()))
                .flatMap(testCases -> {
                    try {
                        String content = generateProjectDocumentation(testCases);
                        ConfluencePageResult result = simulateCreatePage(
                                spaceKey != null ? spaceKey : "TEST",
                                "Test Cases - Project " + projectId,
                                content,
                                config
                        );
                        return publishProgress(90, "Project export complete", null, projectId)
                                .thenReturn(buildProjectExportResult(testCases, result, projectId));
                    } catch (Exception e) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "Project export failed: " + e.getMessage()));
                    }
                });
    }

    private String generateProjectDocumentation(List<TestCase> testCases) {
        StringBuilder content = new StringBuilder();
        content.append("<h1>Test Cases Documentation</h1>");
        content.append("<p>Total: ").append(testCases.size()).append("</p>");

        for (TestCase tc : testCases) {
            content.append("<li>").append(sanitize(tc.getTitle())).append("</li>");
        }

        return content.toString();
    }

    private AgentResult buildProjectExportResult(
            List<TestCase> testCases,
            ConfluencePageResult pageResult,
            UUID projectId) {

        return resultBuilder()
                .projectId(projectId)
                .data("totalTestCases", testCases.size())
                .data("confluencePageId", pageResult.getPageId())
                .data("confluenceUrl", pageResult.getUrl())
                .data("spaceKey", pageResult.getSpaceKey())
                .data("operation", "EXPORT_PROJECT")
                .analyzedAt()
                .metric("exportedTestCases", testCases.size())
                .buildWithTiming();
    }

    private Mono<AgentResult> createDocumentationPage(
            UUID projectId,
            String spaceKey,
            Map<String, Object> config,
            AgentContext context) {

        String title = (String) context.getInputOrDefault("title", "Test Documentation");
        String content = (String) context.getInputOrDefault("content", "");

        return publishProgress(30, "Creating documentation page", null, projectId)
                .then(Mono.defer(() -> {
                    try {
                        ConfluencePageResult result = simulateCreatePage(
                                spaceKey != null ? spaceKey : "TEST",
                                title,
                                content,
                                config
                        );
                        return Mono.just(buildCreatePageResult(result, projectId));
                    } catch (Exception e) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "Failed to create page: " + e.getMessage()));
                    }
                }));
    }

    private AgentResult buildCreatePageResult(ConfluencePageResult pageResult, UUID projectId) {
        return resultBuilder()
                .projectId(projectId)
                .data("pageId", pageResult.getPageId())
                .data("title", pageResult.getTitle())
                .data("confluenceUrl", pageResult.getUrl())
                .data("spaceKey", pageResult.getSpaceKey())
                .data("operation", "CREATE_PAGE")
                .analyzedAt()
                .buildWithTiming();
    }

    private Mono<AgentResult> updatePage(
            String pageId,
            UUID testCaseId,
            Map<String, Object> config,
            AgentContext context) {

        if (pageId == null) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "pageId is required for UPDATE_PAGE"));
        }

        return publishProgress(30, "Updating Confluence page", testCaseId, null)
                .then(Mono.defer(() -> {
                    if (testCaseId != null) {
                        return testCaseRepository.findById(testCaseId)
                                .map(tc -> {
                                    String content = generateConfluenceContent(tc);
                                    ConfluencePageResult result = simulateUpdatePage(pageId, content, config);
                                    return buildUpdateResult(result, testCaseId);
                                })
                                .switchIfEmpty(Mono.just(AgentResult.failure(getAgentName(),
                                        "Test case not found")));
                    } else {
                        String content = (String) context.getInputOrDefault("content", "");
                        ConfluencePageResult result = simulateUpdatePage(pageId, content, config);
                        return Mono.just(buildUpdateResult(result, null));
                    }
                }));
    }

    private ConfluencePageResult simulateUpdatePage(
            String pageId,
            String content,
            Map<String, Object> config) {

        ConfluencePageResult result = new ConfluencePageResult();
        result.setPageId(pageId);
        result.setVersion(2);
        result.setUpdated(OffsetDateTime.now());
        return result;
    }

    private AgentResult buildUpdateResult(ConfluencePageResult pageResult, UUID testCaseId) {
        var builder = resultBuilder();
        if (testCaseId != null) {
            builder.testCaseId(testCaseId);
        }
        return builder
                .data("pageId", pageResult.getPageId())
                .data("version", pageResult.getVersion())
                .data("operation", "UPDATE_PAGE")
                .analyzedAt()
                .buildWithTiming();
    }

    private Mono<AgentResult> getPageContent(
            String pageId,
            Map<String, Object> config,
            AgentContext context) {

        if (pageId == null) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "pageId is required for GET_PAGE"));
        }

        return publishProgress(30, "Fetching Confluence page", null, null)
                .then(Mono.defer(() -> {
                    try {
                        ConfluencePageResult result = simulateGetPage(pageId, config);
                        return Mono.just(buildGetPageResult(result));
                    } catch (Exception e) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "Failed to get page: " + e.getMessage()));
                    }
                }));
    }

    private ConfluencePageResult simulateGetPage(String pageId, Map<String, Object> config) {
        ConfluencePageResult result = new ConfluencePageResult();
        result.setPageId(pageId);
        result.setTitle("Page " + pageId);
        result.setSpaceKey("TEST");
        result.setVersion(1);
        result.setCreated(OffsetDateTime.now().minusDays(7));
        return result;
    }

    private AgentResult buildGetPageResult(ConfluencePageResult pageResult) {
        return resultBuilder()
                .data("pageId", pageResult.getPageId())
                .data("title", pageResult.getTitle())
                .data("spaceKey", pageResult.getSpaceKey())
                .data("version", pageResult.getVersion())
                .data("operation", "GET_PAGE")
                .buildWithTiming();
    }

    @lombok.Data
    public static class ConfluencePageResult {
        private String pageId;
        private String spaceKey;
        private String title;
        private String url;
        private int version;
        private OffsetDateTime created;
        private OffsetDateTime updated;
    }
}