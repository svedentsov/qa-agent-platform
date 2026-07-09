package com.svedentsov.qa.agent.autonomy;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.jira.model.JiraTicketRequest;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.optimization.ProjectHealthAggregatorService;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
@Component
@RequiredArgsConstructor
public class AutonomousMaintenanceAgent implements QaAgent {

    private static final List<String> DEFAULT_LABELS = List.of("technical-debt", "qa", "autonomous-maintenance");

    private final ProjectHealthAggregatorService healthAggregatorService;
    private final AgentPipelineExecutionService orchestratorService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "autonomous-maintenance";
    }

    @Override
    public String getDescription() {
        return "Autonomously analyzes project health, triages technical debt and creates Jira tickets.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return true;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        log.info("Starting autonomous maintenance agent");
        if (isDryRun(context)) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run completed. Maintenance analysis was not escalated to Jira ticket creation.",
                    Map.of(
                            "dryRun", true,
                            "wouldAggregateHealthReports", true,
                            "wouldCreateJiraTickets", false,
                            "payloadKeys", context.payload().keySet()
                    )
            ));
        }

        return Mono.fromFuture(healthAggregatorService.aggregateHealthReports(context))
                .flatMap(healthReport -> {
                    if (healthReport.isEmpty()) {
                        return Mono.just(new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "Maintenance analysis completed. No critical technical debt found.",
                                Map.of("triageSource", "empty-health-report")
                        ));
                    }
                    return triagePlan(healthReport, context)
                            .flatMap(plan -> createTickets(plan, context));
                });
    }

    private Mono<MaintenanceTriagePlan> triagePlan(Map<String, Object> healthReport, AgentContext context) {
        List<JiraTicketRequest> suppliedTickets = suppliedTickets(context);
        if (!suppliedTickets.isEmpty()) {
            return Mono.just(new MaintenanceTriagePlan(suppliedTickets, "payload", null));
        }

        try {
            String reportsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(healthReport);
            return promptService.renderAsync("autonomousTriagePrompt", Map.of("reportsJson", reportsJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> new MaintenanceTriagePlan(parseLlmResponse(tuple.getT1()), "llm", null))
                    .onErrorResume(error -> {
                        log.warn("LLM triage failed; using deterministic maintenance fallback: {}", error.getMessage());
                        return Mono.just(new MaintenanceTriagePlan(
                                fallbackTickets(healthReport, error),
                                "health-report-fallback",
                                error.getClass().getSimpleName() + ": " + error.getMessage()
                        ));
                    });
        } catch (JsonProcessingException error) {
            return Mono.error(new ProcessingException("Failed to serialize health reports for maintenance triage", error));
        }
    }

    private Mono<AgentResult> createTickets(MaintenanceTriagePlan plan, AgentContext context) {
        List<JiraTicketRequest> tickets = plan.tickets();
        if (tickets.isEmpty()) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Maintenance analysis completed. No new technical-debt tickets were created.",
                    Map.of("triageSource", plan.source())
            ));
        }

        ComputableGraph graph = buildGraphFromJiraRequests(tickets, context);
        return orchestratorService.runGraph(graph, new AgentContext(Map.of()))
                .map(executionResults -> maintenanceResult(plan, tickets, executionResults));
    }

    private AgentResult maintenanceResult(MaintenanceTriagePlan plan,
                                          List<JiraTicketRequest> tickets,
                                          List<AgentResult> executionResults) {
        List<String> issueKeys = executionResults.stream()
                .filter(result -> "jira-ticket-creator".equals(result.agentName()))
                .map(AgentResult::details)
                .map(details -> details.get("issueKey"))
                .filter(value -> value != null && !String.valueOf(value).isBlank())
                .map(String::valueOf)
                .distinct()
                .toList();
        List<String> failedChildren = executionResults.stream()
                .filter(result -> result.status() == AgentResult.Status.FAILURE)
                .map(result -> result.agentName() + ": " + result.summary())
                .toList();

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("triageSource", plan.source());
        details.put("fallbackReason", plan.fallbackReason());
        details.put("requestedTickets", tickets.size());
        details.put("createdIssueKeys", issueKeys);
        details.put("executionResults", executionResults);
        details.put("failedChildren", failedChildren);

        if (!failedChildren.isEmpty() && issueKeys.isEmpty()) {
            return new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Autonomous maintenance failed while creating Jira tickets: failures=%d, triageSource=%s"
                            .formatted(failedChildren.size(), plan.source()),
                    details
            );
        }

        String summary = "Autonomous maintenance completed: triageSource=%s, requestedTickets=%d, createdIssueKeys=%s"
                .formatted(plan.source(), tickets.size(), issueKeys);
        return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, details);
    }

    private ComputableGraph buildGraphFromJiraRequests(List<JiraTicketRequest> tickets, AgentContext context) {
        AtomicInteger counter = new AtomicInteger(0);
        String projectKey = firstText(context, "projectKey", "project", "jiraProject");
        List<ComputableGraph.Node> nodes = tickets.stream()
                .map(ticket -> {
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("title", blankToDefault(ticket.title(), "Maintenance debt ticket"));
                    payload.put("description", blankToDefault(ticket.description(), "Generated by autonomous maintenance."));
                    payload.put("issueType", blankToDefault(ticket.issueType(), "Task"));
                    payload.put("labels", labels(ticket.labels()));
                    if (projectKey != null) {
                        payload.put("project", projectKey);
                    }
                    if (ticket.priority() != null && !ticket.priority().isBlank()) {
                        payload.put("priority", ticket.priority());
                    }
                    return new ComputableGraph.Node(
                            "create_ticket_" + counter.getAndIncrement(),
                            "jira-ticket-creator",
                            payload,
                            List.of()
                    );
                })
                .toList();
        return new ComputableGraph(nodes);
    }

    private List<JiraTicketRequest> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new ProcessingException("LLM returned invalid JSON for Jira ticket creation.", e);
        }
    }

    private List<JiraTicketRequest> suppliedTickets(AgentContext context) {
        Object raw = firstPayloadValue(context, "maintenanceTickets", "jiraTickets", "ticketsToCreate");
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        try {
            return objectMapper.convertValue(list, new TypeReference<>() {
            });
        } catch (IllegalArgumentException error) {
            throw new ProcessingException("Invalid supplied maintenance ticket payload.", error);
        }
    }

    private List<JiraTicketRequest> fallbackTickets(Map<String, Object> healthReport, Throwable reason) {
        List<JiraTicketRequest> tickets = new ArrayList<>();
        collectFallbackTickets(tickets, healthReport.get("testDebtReport"), "items", "Task", reason);
        collectFallbackTickets(tickets, healthReport.get("bugPatternReport"), "patterns", "Bug", reason);
        return tickets.stream()
                .filter(ticket -> ticket.title() != null && !ticket.title().isBlank())
                .limit(3)
                .toList();
    }

    @SuppressWarnings("unchecked")
    private void collectFallbackTickets(List<JiraTicketRequest> tickets,
                                        Object report,
                                        String listKey,
                                        String issueType,
                                        Throwable reason) {
        if (!(report instanceof Map<?, ?> reportMap)) {
            return;
        }
        Object rawItems = reportMap.get(listKey);
        if (!(rawItems instanceof List<?> items)) {
            return;
        }
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> itemMap) || !isHighSeverity(itemMap.get("severity"))) {
                continue;
            }
            String component = text(itemMap.get("component"), "general-maintenance");
            String type = text(itemMap.get("type"), listKey.equals("patterns") ? "BUG_PATTERN" : "TECH_DEBT");
            String rationale = text(itemMap.get("rationale"), "Critical maintenance signal found in project health report.");
            String source = text(reportMap.get("source"), "health-report");
            String title = "Stabilize " + component + ": " + type;
            String description = """
                    Source: %s
                    Severity: %s
                    Component: %s
                    Signal: %s
                    Rationale: %s
                    Fallback reason: %s
                    """.formatted(
                    source,
                    text(itemMap.get("severity"), "HIGH"),
                    component,
                    type,
                    rationale,
                    reason == null ? "none" : reason.getClass().getSimpleName() + ": " + reason.getMessage()
            ).trim();
            tickets.add(new JiraTicketRequest(title, description, issueType, DEFAULT_LABELS, "High"));
        }
    }

    private boolean isDryRun(AgentContext context) {
        return Boolean.TRUE.equals(firstPayloadValue(context, "dryRun"));
    }

    private boolean isHighSeverity(Object value) {
        String severity = text(value, "");
        return "HIGH".equalsIgnoreCase(severity) || "CRITICAL".equalsIgnoreCase(severity)
                || "HIGHEST".equalsIgnoreCase(severity);
    }

    private String firstText(AgentContext context, String... keys) {
        Object value = firstPayloadValue(context, keys);
        return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value).trim();
    }

    private Object firstPayloadValue(AgentContext context, String... keys) {
        if (context == null || context.payload() == null) {
            return null;
        }
        for (String key : keys) {
            Object value = context.payload().get(key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private String text(Object value, String fallback) {
        return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value).trim();
    }

    private List<String> labels(List<String> labels) {
        if (labels == null || labels.isEmpty()) {
            return DEFAULT_LABELS;
        }
        List<String> merged = new ArrayList<>(labels);
        for (String label : DEFAULT_LABELS) {
            if (merged.stream().noneMatch(existing -> existing.equalsIgnoreCase(label))) {
                merged.add(label);
            }
        }
        return merged.stream()
                .filter(label -> label != null && !label.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private record MaintenanceTriagePlan(
            List<JiraTicketRequest> tickets,
            String source,
            String fallbackReason
    ) {
    }
}
