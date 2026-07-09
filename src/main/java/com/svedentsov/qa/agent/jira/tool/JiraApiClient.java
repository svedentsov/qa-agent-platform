package com.svedentsov.qa.agent.jira.tool;

import com.svedentsov.qa.agent.config.JiraProperties;
import com.svedentsov.qa.agent.jira.tool.dto.JiraIssueDto;
import com.svedentsov.qa.shared.resilience.ResilientExternalClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;

@Slf4j
@Service
public class JiraApiClient {

    private static final String SERVICE_NAME = "jira";
    private static final String LOCAL_FIXTURE_SOURCE = "local-fixture";
    private static final String LOCAL_OUTBOX_SOURCE = "local-outbox";
    private final WebClient webClient;
    private final ResilientExternalClient resilientClient;
    private final JiraProperties properties;

    public JiraApiClient(WebClient.Builder webClientBuilder,
                         JiraProperties properties,
                         ResilientExternalClient resilientClient) {
        this.properties = properties;
        this.webClient = webClientBuilder
                .baseUrl(properties.baseUrl())
                .defaultHeaders(h -> h.setBasicAuth(properties.apiUser(), properties.apiToken()))
                .build();
        this.resilientClient = resilientClient;
    }

    public Mono<JiraIssueDto> getIssueDetails(String issueKey) {
        log.debug("Запрос деталей для задачи Jira: {}", issueKey);
        if (usesLocalFixture(issueKey)) {
            return Mono.just(localFixtureIssue(issueKey));
        }
        Mono<JiraIssueDto> request = webClient.get()
                .uri("/rest/api/3/issue/{issueKey}", issueKey)
                .retrieve()
                .bodyToMono(JiraIssueDto.class);

        return resilientClient.execute(SERVICE_NAME, request)
                .doOnError(e -> log.error("Ошибка при запросе деталей задачи {}: {}", issueKey, e.getMessage()));
    }

    public String resolveIssueSource(String issueKey) {
        return usesLocalFixture(issueKey) ? LOCAL_FIXTURE_SOURCE : "jira-api";
    }

    public String resolveCreationSource(String projectKey) {
        return usesLocalCreate(projectKey) ? LOCAL_OUTBOX_SOURCE : "jira-api";
    }

    public Mono<JiraCreatedIssue> createIssue(String projectKey,
                                              String title,
                                              String description,
                                              String issueType,
                                              List<String> labels) {
        String safeProjectKey = normalizeProjectKey(projectKey);
        String safeTitle = title == null || title.isBlank() ? "Untitled Jira issue" : title.trim();
        String safeDescription = description == null ? "" : description.trim();
        String safeIssueType = issueType == null || issueType.isBlank() ? "Task" : issueType.trim();
        List<String> safeLabels = labels == null ? List.of() : labels.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(label -> !label.isBlank())
                .distinct()
                .toList();

        if (usesLocalCreate(safeProjectKey)) {
            return Mono.just(localOutboxIssue(safeProjectKey, safeTitle, safeDescription, safeIssueType, safeLabels));
        }

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("project", Map.of("key", safeProjectKey));
        fields.put("summary", safeTitle);
        fields.put("description", descriptionDocument(safeDescription));
        fields.put("issuetype", Map.of("name", safeIssueType));
        if (!safeLabels.isEmpty()) {
            fields.put("labels", safeLabels);
        }

        Mono<JiraCreatedIssue> request = webClient.post()
                .uri("/rest/api/3/issue")
                .bodyValue(Map.of("fields", fields))
                .retrieve()
                .bodyToMono(JiraCreatedIssue.class)
                .map(issue -> new JiraCreatedIssue(issue.id(), issue.key(), issue.self(), "jira-api"));

        return resilientClient.execute(SERVICE_NAME, request)
                .doOnSuccess(issue -> log.info("Jira issue created: key={}, source=jira-api", issue.key()))
                .doOnError(e -> log.error("Error creating Jira issue '{}': {}", safeTitle, e.getMessage()));
    }

    public Mono<Void> postCommentToIssue(String issueKey, String comment) {
        log.info("Публикация комментария в задачу Jira: {}", issueKey);
        Map<String, Object> body = Map.of(
                "body", Map.of(
                        "type", "doc",
                        "version", 1,
                        "content", List.of(Map.of(
                                "type", "paragraph",
                                "content", List.of(Map.of("type", "text", "text", comment))
                        ))
                )
        );

        Mono<Void> request = webClient.post()
                .uri("/rest/api/3/issue/{issueKey}/comment", issueKey)
                .bodyValue(body)
                .retrieve()
                .bodyToMono(Void.class);

        return resilientClient.execute(SERVICE_NAME, request)
                .doOnSuccess(v -> log.info("Комментарий успешно опубликован в задаче {}", issueKey))
                .doOnError(e -> log.error("Ошибка публикации комментария: {}", e.getMessage()));
    }

    private boolean usesLocalFixture(String issueKey) {
        return (issueKey != null && issueKey.startsWith("LOCAL-"))
                || usesLocalIntegration();
    }

    private boolean usesLocalCreate(String projectKey) {
        return (projectKey != null && projectKey.equalsIgnoreCase("LOCAL"))
                || usesLocalIntegration();
    }

    private boolean usesLocalIntegration() {
        return properties == null
                || properties.baseUrl() == null
                || properties.baseUrl().isBlank()
                || properties.baseUrl().contains("your-domain.atlassian.net")
                || properties.apiToken() == null
                || properties.apiToken().isBlank();
    }

    private JiraIssueDto localFixtureIssue(String issueKey) {
        String safeIssueKey = issueKey == null || issueKey.isBlank() ? "LOCAL-1" : issueKey;
        return new JiraIssueDto(
                safeIssueKey,
                new JiraIssueDto.Fields(
                        "Local Jira fixture: payment refund regression",
                        "Fixture issue for AGENT chat integration tests. The refund flow returns duplicate callbacks after a retry.",
                        new JiraIssueDto.Status("In Progress"),
                        new JiraIssueDto.IssueType("Bug")
                )
        );
    }

    private JiraCreatedIssue localOutboxIssue(String projectKey,
                                              String title,
                                              String description,
                                              String issueType,
                                              List<String> labels) {
        int suffix = Math.floorMod(Objects.hash(projectKey, title, description, issueType, labels), 900000) + 100000;
        String key = normalizeProjectKey(projectKey) + "-" + suffix;
        return new JiraCreatedIssue(
                "local-jira-" + Integer.toHexString(suffix),
                key,
                "local://jira/outbox/" + key,
                LOCAL_OUTBOX_SOURCE
        );
    }

    private String normalizeProjectKey(String projectKey) {
        if (projectKey == null || projectKey.isBlank()) {
            return "LOCAL";
        }
        String normalized = projectKey.trim()
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]", "");
        if (normalized.isBlank()) {
            return "LOCAL";
        }
        return normalized.length() > 10 ? normalized.substring(0, 10) : normalized;
    }

    private Map<String, Object> descriptionDocument(String description) {
        return Map.of(
                "type", "doc",
                "version", 1,
                "content", List.of(Map.of(
                        "type", "paragraph",
                        "content", List.of(Map.of("type", "text", "text", description))
                ))
        );
    }

    public record JiraCreatedIssue(
            String id,
            String key,
            String self,
            String source
    ) {
    }
}
