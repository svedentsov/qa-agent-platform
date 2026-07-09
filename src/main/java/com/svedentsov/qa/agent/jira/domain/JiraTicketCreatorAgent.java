package com.svedentsov.qa.agent.jira.domain;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.jira.tool.JiraApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INTEGRATIONS, tags = {"jira", "ticket", "issue-tracking", "task-management"})
public class JiraTicketCreatorAgent implements ToolAgent {

    private final JiraApiClient jiraApiClient;

    @Override
    public String getName() {
        return "jira-ticket-creator";
    }

    @Override
    public String getDescription() {
        return "Creates a Jira ticket with title, description, optional project, issue type and labels.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Map<String, Object> payload = context.payload();
        return hasText(payload, "title", "summary") && hasText(payload, "description");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String title = firstText(payload, "title", "summary");
        String description = firstText(payload, "description");
        String projectKey = firstText(payload, "projectKey", "project", "jiraProject");
        String issueType = firstText(payload, "issueType", "type");
        List<String> labels = labels(payload.get("labels"));

        log.info("Jira ticket creation requested: title={}, project={}", title, projectKey);

        if (isDryRun(payload)) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: Jira ticket creation validated without calling Jira.",
                    Map.of(
                            "dryRun", true,
                            "title", title,
                            "descriptionPreview", description == null ? "" : description
                    )
            ));
        }

        String effectiveProjectKey = projectKey == null || projectKey.isBlank() ? "LOCAL" : projectKey;
        String effectiveIssueType = issueType == null || issueType.isBlank() ? "Task" : issueType;
        String expectedSource = jiraApiClient.resolveCreationSource(effectiveProjectKey);

        return jiraApiClient.createIssue(effectiveProjectKey, title, description, effectiveIssueType, labels)
                .map(issue -> {
                    String source = issue.source() == null ? expectedSource : issue.source();
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("source", source);
                    details.put("issueKey", issue.key());
                    details.put("issueId", issue.id());
                    details.put("self", issue.self());
                    details.put("projectKey", effectiveProjectKey);
                    details.put("issueType", effectiveIssueType);
                    details.put("title", title);
                    details.put("descriptionPreview", description == null ? "" : description);
                    details.put("labels", labels);

                    String summary = "Jira ticket created: source=%s, issueKey=%s, project=%s, issueType=%s, title=%s"
                            .formatted(source, issue.key(), effectiveProjectKey, effectiveIssueType, title);
                    return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, details);
                })
                .onErrorResume(error -> {
                    String message = "Jira ticket creation failed: " + error.getMessage();
                    log.warn(message, error);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            message,
                            Map.of(
                                    "error", error.getMessage(),
                                    "title", title,
                                    "projectKey", effectiveProjectKey
                            )
                    ));
                });
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private boolean hasText(Map<String, Object> payload, String... keys) {
        return firstText(payload, keys) != null;
    }

    private String firstText(Map<String, Object> payload, String... keys) {
        for (String key : keys) {
            Object value = payload.get(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                return String.valueOf(value).trim();
            }
        }
        return null;
    }

    private List<String> labels(Object value) {
        if (value instanceof Iterable<?> iterable) {
            return java.util.stream.StreamSupport.stream(iterable.spliterator(), false)
                    .filter(item -> item != null && !String.valueOf(item).isBlank())
                    .map(item -> String.valueOf(item).trim())
                    .distinct()
                    .toList();
        }
        if (value == null || String.valueOf(value).isBlank()) {
            return List.of();
        }
        return Arrays.stream(String.valueOf(value).split(","))
                .map(String::trim)
                .filter(label -> !label.isBlank())
                .distinct()
                .toList();
    }
}
