package com.svedentsov.qa.agent.incidentresponse.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.incidentresponse.model.IncidentReport;
import com.svedentsov.qa.agent.integrations.domain.SlackNotifierAgent;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L4, category = AgentCategory.INCIDENT_RESPONSE, tags = {"incident", "response", "orchestration", "emergency"})
@RequiredArgsConstructor
public class IncidentCommanderAgent implements ToolAgent {

    private final AgentPipelineExecutionService pipelineExecutionService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "incident-commander";
    }

    @Override
    public String getDescription() {
        return "Plans and executes a deterministic incident response workflow with Jira and Slack actions.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("incidentReport");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        IncidentReport report = toIncidentReport(context.payload().get("incidentReport"));
        String goal = "Respond to incident: create a P1 Jira ticket and notify the incident channel.";
        log.info("IncidentCommander: goal '{}'", goal);

        if (isDryRun(context.payload())) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: incident response workflow planned but not invoked.",
                    Map.of(
                            "incidentReport", report,
                            "workflowGoal", goal,
                            "dryRun", true
                    )
            ));
        }

        ComputableGraph graph = incidentGraph(report, context);
        return pipelineExecutionService.runGraph(graph, new AgentContext(Map.of()))
                .map(results -> incidentResult(report, results));
    }

    private ComputableGraph incidentGraph(IncidentReport report, AgentContext context) {
        String project = text(context.payload().get("project"), text(context.payload().get("projectKey"), "QA"));
        String channel = text(context.payload().get("incidentChannel"), "#qa-dev-incidents");
        String userId = text(context.payload().get("incidentUserId"), "LOCAL-INCIDENT-COMMANDER");

        Map<String, Object> jiraPayload = new LinkedHashMap<>();
        jiraPayload.put("project", project);
        jiraPayload.put("title", "P1 incident: " + text(report.summary(), "Production incident"));
        jiraPayload.put("description", incidentDescription(report));
        jiraPayload.put("issueType", "Bug");
        jiraPayload.put("priority", "Highest");
        jiraPayload.put("labels", List.of("incident", "p1", "qa", "agent-chat"));

        Map<String, Object> slackPayload = new LinkedHashMap<>();
        slackPayload.put(SlackNotifierAgent.USER_ID_KEY, userId);
        slackPayload.put(SlackNotifierAgent.CHANNEL_KEY, channel);
        slackPayload.put(SlackNotifierAgent.MESSAGE_KEY, incidentMessage(report));

        return new ComputableGraph(List.of(
                new ComputableGraph.Node("create_p1_incident_ticket", "jira-ticket-creator", jiraPayload, List.of()),
                new ComputableGraph.Node("notify_incident_channel", "slack-notifier", slackPayload, List.of())
        ));
    }

    private AgentResult incidentResult(IncidentReport report, List<AgentResult> results) {
        List<String> issueKeys = results.stream()
                .filter(result -> "jira-ticket-creator".equals(result.agentName()))
                .map(AgentResult::details)
                .map(details -> details.get("issueKey"))
                .filter(value -> value != null && !String.valueOf(value).isBlank())
                .map(String::valueOf)
                .distinct()
                .toList();
        List<String> messageIds = results.stream()
                .filter(result -> "slack-notifier".equals(result.agentName()))
                .map(AgentResult::details)
                .map(details -> details.get("messageId"))
                .filter(value -> value != null && !String.valueOf(value).isBlank())
                .map(String::valueOf)
                .distinct()
                .toList();
        List<String> failedChildren = results.stream()
                .filter(result -> result.status() == AgentResult.Status.FAILURE)
                .map(result -> result.agentName() + ": " + result.summary())
                .toList();

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("incidentReport", report);
        details.put("issueKeys", issueKeys);
        details.put("messageIds", messageIds);
        details.put("failedChildren", failedChildren);
        details.put("workflowResults", results);

        if (!failedChildren.isEmpty()) {
            return new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Incident response workflow failed: failures=%d, issueKeys=%s, messageIds=%s"
                            .formatted(failedChildren.size(), issueKeys, messageIds),
                    details
            );
        }

        String summary = "Incident response workflow completed: issueKeys=%s, messageIds=%s"
                .formatted(issueKeys, messageIds);
        return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, details);
    }

    private IncidentReport toIncidentReport(Object rawReport) {
        if (rawReport instanceof IncidentReport report) {
            return report;
        }
        return objectMapper.convertValue(rawReport, IncidentReport.class);
    }

    private String incidentDescription(IncidentReport report) {
        return """
                Summary: %s
                Probable cause: %s
                Recent deployments: %s
                Recommendations: %s
                """.formatted(
                text(report.summary(), "Production incident"),
                text(report.probableCause(), "Unknown"),
                report.recentDeployments() == null ? List.of() : report.recentDeployments(),
                report.recommendations() == null ? List.of() : report.recommendations()
        ).trim();
    }

    private String incidentMessage(IncidentReport report) {
        return "P1 incident response started. Summary: %s. Probable cause: %s. Recommendations: %s"
                .formatted(
                        text(report.summary(), "Production incident"),
                        text(report.probableCause(), "Unknown"),
                        report.recommendations() == null ? List.of() : report.recommendations()
                );
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private String text(Object value, String fallback) {
        return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value).trim();
    }
}
