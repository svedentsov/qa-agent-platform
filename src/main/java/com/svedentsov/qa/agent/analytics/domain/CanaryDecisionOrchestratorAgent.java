package com.svedentsov.qa.agent.analytics.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.analytics.model.CanaryAnalysisReport;
import com.svedentsov.qa.agent.integrations.domain.SlackNotifierAgent;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Slf4j
@Component
public class CanaryDecisionOrchestratorAgent implements ToolAgent {

    private final AgentPipelineExecutionService orchestratorService;
    private final ObjectMapper objectMapper;

    public CanaryDecisionOrchestratorAgent(
            @Lazy AgentPipelineExecutionService orchestratorService,
            ObjectMapper objectMapper
    ) {
        this.orchestratorService = orchestratorService;
        this.objectMapper = objectMapper;
    }

    @Override
    public String getName() {
        return "canary-decision-orchestrator";
    }

    @Override
    public String getDescription() {
        return "Plans and executes deterministic canary release actions: rollback, notify, or continue monitoring.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Map<String, Object> payload = context.payload();
        return payload.containsKey("canaryReport")
                && (payload.containsKey("decisionPolicy") || payload.containsKey("policy"));
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        CanaryAnalysisReport report = toCanaryReport(context.payload().get("canaryReport"));
        String policy = firstText(context.payload(), "decisionPolicy", "policy", "policyOverride");
        boolean dryRun = isDryRun(context.payload());

        List<ComputableGraph.Node> plan = decisionPlan(report, policy, context);
        if (plan.isEmpty()) {
            return Mono.just(monitoringResult(report, policy));
        }
        if (dryRun) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Canary decision dry run completed: decision=%s, plannedActions=%s"
                            .formatted(normalizedDecision(report), agentNames(plan)),
                    Map.of(
                            "dryRun", true,
                            "decision", normalizedDecision(report),
                            "decisionPolicy", policy,
                            "plannedActions", plan
                    )
            ));
        }

        return orchestratorService.runGraph(new ComputableGraph(plan), new AgentContext(Map.of()))
                .map(results -> canaryResult(report, policy, plan, results));
    }

    private List<ComputableGraph.Node> decisionPlan(
            CanaryAnalysisReport report,
            String policy,
            AgentContext context
    ) {
        String decision = normalizedDecision(report);
        boolean rollback = shouldRollback(decision, policy);
        boolean notify = rollback || shouldNotify(decision, policy);
        if (!rollback && !notify) {
            return List.of();
        }

        List<ComputableGraph.Node> nodes = new ArrayList<>();
        if (rollback) {
            nodes.add(new ComputableGraph.Node(
                    "rollback_canary_release",
                    "deployment-rollback",
                    rollbackArguments(report, policy, context, decision),
                    List.of()
            ));
        }
        if (notify) {
            nodes.add(new ComputableGraph.Node(
                    "notify_release_team",
                    "slack-notifier",
                    notificationArguments(report, policy, context, decision, rollback),
                    rollback ? List.of("rollback_canary_release") : List.of()
            ));
        }
        return List.copyOf(nodes);
    }

    private Map<String, Object> rollbackArguments(
            CanaryAnalysisReport report,
            String policy,
            AgentContext context,
            String decision
    ) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        String culpritCommitSha = firstText(context.payload(),
                "culpritCommitSha", "commitSha", "suspectCommitSha", "canaryCommitSha", "releaseSha");
        arguments.put("culpritCommitSha", hasText(culpritCommitSha) ? culpritCommitSha : "UNKNOWN-CANARY-COMMIT");
        arguments.put("decision", decision);
        arguments.put("reason", fallbackText(report.executiveSummary(), "Canary policy requires rollback."));
        arguments.put("policy", policy);
        return arguments;
    }

    private Map<String, Object> notificationArguments(
            CanaryAnalysisReport report,
            String policy,
            AgentContext context,
            String decision,
            boolean rollback
    ) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put(SlackNotifierAgent.USER_ID_KEY, text(context.payload().get("userId"),
                text(context.payload().get("releaseUserId"), "LOCAL-CANARY-DECISION")));
        arguments.put(SlackNotifierAgent.CHANNEL_KEY, text(context.payload().get("notifyChannel"),
                text(context.payload().get("channel"), "#release-ops")));
        arguments.put(SlackNotifierAgent.MESSAGE_KEY, canaryMessage(report, policy, decision, rollback));
        return arguments;
    }

    private AgentResult monitoringResult(CanaryAnalysisReport report, String policy) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("decision", normalizedDecision(report));
        details.put("decisionPolicy", policy);
        details.put("canaryReport", report);
        details.put("plannedActions", List.of());
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Canary decision completed: decision=%s, action=monitoring"
                        .formatted(normalizedDecision(report)),
                details
        );
    }

    private AgentResult canaryResult(
            CanaryAnalysisReport report,
            String policy,
            List<ComputableGraph.Node> plan,
            List<AgentResult> results
    ) {
        List<String> rollbackResponses = results.stream()
                .filter(result -> "deployment-rollback".equals(result.agentName()))
                .map(AgentResult::details)
                .map(details -> details.get("ciResponse"))
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .distinct()
                .toList();
        List<String> messageIds = results.stream()
                .filter(result -> "slack-notifier".equals(result.agentName()))
                .map(AgentResult::details)
                .map(details -> details.get("messageId"))
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .distinct()
                .toList();
        List<String> failedChildren = results.stream()
                .filter(result -> result.status() == AgentResult.Status.FAILURE)
                .map(result -> result.agentName() + ": " + result.summary())
                .toList();

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("decision", normalizedDecision(report));
        details.put("decisionPolicy", policy);
        details.put("canaryReport", report);
        details.put("plannedActions", plan);
        details.put("rollbackResponses", rollbackResponses);
        details.put("messageIds", messageIds);
        details.put("failedChildren", failedChildren);
        details.put("workflowResults", results);

        if (!failedChildren.isEmpty()) {
            return new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Canary decision workflow failed: decision=%s, failures=%d, rollbackResponses=%s, messageIds=%s"
                            .formatted(normalizedDecision(report), failedChildren.size(), rollbackResponses, messageIds),
                    details
            );
        }
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Canary decision workflow completed: decision=%s, actions=%s, rollbackResponses=%s, messageIds=%s"
                        .formatted(normalizedDecision(report), agentNames(plan), rollbackResponses, messageIds),
                details
        );
    }

    private CanaryAnalysisReport toCanaryReport(Object rawReport) {
        if (rawReport instanceof CanaryAnalysisReport report) {
            return report;
        }
        CanaryAnalysisReport converted = objectMapper.convertValue(rawReport, CanaryAnalysisReport.class);
        if (hasText(converted.overallDecision()) || !(rawReport instanceof Map<?, ?> rawMap)) {
            return converted;
        }
        String decision = firstText(rawMap, "overallDecision", "decision", "status", "verdict");
        if (!hasText(decision)) {
            return converted;
        }
        String summary = firstText(rawMap, "executiveSummary", "summary", "title");
        return new CanaryAnalysisReport(decision, summary, converted.metricJudgements());
    }

    private boolean shouldRollback(String decision, String policy) {
        return "NO_GO".equals(decision)
                || "ROLLBACK".equals(decision)
                || containsIgnoreCase(policy, "rollback")
                || containsIgnoreCase(policy, "откат");
    }

    private boolean shouldNotify(String decision, String policy) {
        return "WATCH".equals(decision)
                || "NO_GO".equals(decision)
                || containsIgnoreCase(policy, "notify")
                || containsIgnoreCase(policy, "уведом");
    }

    private List<String> agentNames(List<ComputableGraph.Node> plan) {
        return plan.stream()
                .map(ComputableGraph.Node::agentName)
                .distinct()
                .toList();
    }

    private String canaryMessage(CanaryAnalysisReport report, String policy, String decision, boolean rollback) {
        return "Canary decision: decision=%s, action=%s. Summary: %s. Policy: %s"
                .formatted(
                        decision,
                        rollback ? "rollback" : "notify",
                        fallbackText(report.executiveSummary(), "No summary"),
                        fallbackText(policy, "No policy")
                );
    }

    private String normalizedDecision(CanaryAnalysisReport report) {
        String decision = report == null ? "" : report.overallDecision();
        if (!hasText(decision)) {
            return "UNKNOWN";
        }
        return decision.trim().toUpperCase().replace('-', '_');
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private String fallbackText(String value, String fallback) {
        return hasText(value) ? value.trim() : fallback;
    }

    private boolean containsIgnoreCase(String value, String needle) {
        return value != null && needle != null && value.toLowerCase().contains(needle.toLowerCase());
    }

    private String firstText(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            Object value = map.get(key);
            if (value instanceof String text && hasText(text)) {
                return text;
            }
        }
        return "";
    }

    private String text(Object value, String fallback) {
        return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value).trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
