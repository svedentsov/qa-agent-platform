package com.svedentsov.qa.agent.jira.domain;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.jira.tool.JiraApiClient;
import com.svedentsov.qa.agent.jira.tool.dto.JiraIssueDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INTEGRATIONS, tags = {"jira", "issue-fetcher", "task-details", "api"})
@RequiredArgsConstructor
public class JiraFetcherAgent implements ToolAgent {

    public static final String JIRA_ISSUE_KEY = "jiraIssueKey";

    private final JiraApiClient jiraApiClient;

    @Override
    public String getName() {
        return "jira-fetcher";
    }

    @Override
    public String getDescription() {
        return "Извлекает детали задачи (summary, description, status) из Jira по ее ключу.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Object issueKey = context.payload().get(JIRA_ISSUE_KEY);
        return issueKey instanceof String && !((String) issueKey).isBlank();
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String issueKey = (String) context.payload().get(JIRA_ISSUE_KEY);
        log.info("JiraFetcherAgent: запуск извлечения данных для задачи {}", issueKey);
        if (isDryRun(context.payload())) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: Jira issue fetch validated without calling Jira.",
                    Map.of(
                            "jiraIssueKey", issueKey,
                            "issueSummary", "Demo issue for agent debug",
                            "issueStatus", "DRY_RUN",
                            "bugReportText", "Demo issue for agent debug\n\nNo Jira request was sent.",
                            "dryRun", true
                    )
            ));
        }

        return jiraApiClient.getIssueDetails(issueKey)
                .map(issueDto -> {
                    JiraIssueDto.Fields fields = issueDto.fields();
                    String bugReportText = fields.summary() + "\n\n" + fields.description();
                    String summary = String.format("Успешно извлечены данные для задачи %s (Статус: %s)",
                            issueKey, fields.status().name());

                    log.info("JiraFetcherAgent: данные для {} успешно извлечены.", issueKey);
                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "bugReportText", bugReportText,
                                    "issueSummary", fields.summary(),
                                    "issueStatus", fields.status().name()
                            )
                    );
                });
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
