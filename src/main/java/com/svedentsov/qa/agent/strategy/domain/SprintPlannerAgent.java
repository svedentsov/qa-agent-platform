package com.svedentsov.qa.agent.strategy.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.analytics.model.BugPattern;
import com.svedentsov.qa.agent.analytics.model.BugPatternReport;
import com.svedentsov.qa.agent.strategy.model.SprintPlan;
import com.svedentsov.qa.agent.strategy.model.SprintTask;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.STRATEGY, tags = {"sprint-planning", "bugs", "planning", "agile"})
@RequiredArgsConstructor
public class SprintPlannerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "sprint-planner";
    }

    @Override
    public String getDescription() {
        return "Анализирует паттерны багов и формирует план на спринт.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("bugPatternReport");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        BugPatternReport bugPatternReport = toBugPatternReport(context.payload().get("bugPatternReport"));

        try {
            String reportJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(bugPatternReport);
            return promptService.renderAsync("sprintPlannerPrompt", Map.of("bug_pattern_report_json", reportJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(plan -> reconcileWithStructuredSeverity(plan, bugPatternReport))
                    .map(plan -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary(plan),
                            Map.of("sprintPlan", plan)
                    ));

        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации отчета о паттернах багов", e));
        }
    }

    private String summary(SprintPlan plan) {
        if (plan == null) {
            return "Sprint plan completed. taskCount=0";
        }
        List<SprintTask> backlog = plan.sprintBacklog() == null ? List.of() : plan.sprintBacklog();
        String tasks = backlog.stream()
                .limit(3)
                .map(task -> "%s(priority=%s)".formatted(
                        stringValue(task.title()),
                        stringValue(task.priority())
                ))
                .filter(value -> !value.equals("(priority=)"))
                .toList()
                .toString();
        return "Sprint plan completed. sprintGoal=%s; taskCount=%d; tasks=%s"
                .formatted(stringValue(plan.sprintGoal()), backlog.size(), tasks);
    }

    private SprintPlan parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, SprintPlan.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Sprint Planner LLM вернул невалидный JSON.", e);
        }
    }

    private BugPatternReport toBugPatternReport(Object value) {
        if (value instanceof BugPatternReport report) {
            return report;
        }
        if (value instanceof Map<?, ?> map) {
            BugPatternReport report = objectMapper.convertValue(value, BugPatternReport.class);
            if (hasPatterns(report)) {
                return report;
            }
            List<BugPattern> clusterPatterns = patternsFromClusters(map);
            if (!clusterPatterns.isEmpty()) {
                return new BugPatternReport(clusterPatterns);
            }
            String summary = stringValue(map.get("summary"));
            if (!summary.isBlank()) {
                return new BugPatternReport(List.of(new BugPattern(
                        "Reported bug pattern",
                        summary,
                        stringValueOrDefault(map.get("severity"), "medium"),
                        recommendedFocus(map),
                        List.of()
                )));
            }
        }
        return objectMapper.convertValue(value, BugPatternReport.class);
    }

    private SprintPlan reconcileWithStructuredSeverity(SprintPlan plan, BugPatternReport report) {
        List<BugPattern> criticalPatterns = criticalPatterns(report);
        if (criticalPatterns.isEmpty()) {
            return plan;
        }

        String goal = plan.sprintGoal() == null ? "" : plan.sprintGoal();
        boolean deniesCriticalInput = goal.toLowerCase(Locale.ROOT).contains("no critical");
        boolean hasBacklog = plan.sprintBacklog() != null && !plan.sprintBacklog().isEmpty();
        if (!deniesCriticalInput && hasBacklog) {
            return plan;
        }

        return deterministicCriticalPlan(criticalPatterns);
    }

    private SprintPlan deterministicCriticalPlan(List<BugPattern> criticalPatterns) {
        List<SprintTask> backlog = criticalPatterns.stream()
                .limit(3)
                .map(pattern -> new SprintTask(
                        "Stabilize " + safeTitle(pattern),
                        safeDescription(pattern),
                        priorityFor(pattern.severity())
                ))
                .toList();

        return new SprintPlan(
                "Reduce the highest severity defect clusters before new feature work.",
                backlog
        );
    }

    private List<BugPattern> patternsFromClusters(Map<?, ?> map) {
        Object clusters = map.get("clusters");
        if (!(clusters instanceof List<?> clusterList)) {
            return List.of();
        }

        List<BugPattern> patterns = new ArrayList<>();
        for (Object item : clusterList) {
            if (!(item instanceof Map<?, ?> cluster)) {
                continue;
            }
            String name = firstNonBlank(cluster, "patternTitle", "name", "title", "component");
            String severity = stringValueOrDefault(cluster.get("severity"), "medium");
            String description = clusterDescription(cluster, map);
            String recommendation = firstNonBlank(cluster, "recommendation", "recommendedAction", "issue");
            if (recommendation.isBlank()) {
                recommendation = recommendedFocus(map);
            }
            patterns.add(new BugPattern(
                    name.isBlank() ? "Unnamed defect cluster" : name,
                    description,
                    severity,
                    recommendation,
                    stringList(cluster.get("exampleBugIds"))
            ));
        }
        return patterns;
    }

    private boolean hasPatterns(BugPatternReport report) {
        return report != null && report.patterns() != null && !report.patterns().isEmpty();
    }

    private List<BugPattern> criticalPatterns(BugPatternReport report) {
        if (!hasPatterns(report)) {
            return List.of();
        }
        return report.patterns().stream()
                .filter(Objects::nonNull)
                .filter(pattern -> {
                    String severity = stringValue(pattern.severity()).toLowerCase(Locale.ROOT);
                    return severity.contains("critical")
                            || severity.contains("blocker")
                            || severity.contains("highest")
                            || severity.contains("high");
                })
                .toList();
    }

    private String clusterDescription(Map<?, ?> cluster, Map<?, ?> parent) {
        String description = firstNonBlank(cluster, "description", "summary", "issue");
        Object count = cluster.get("count");
        if (count != null && !String.valueOf(count).isBlank()) {
            description = (description.isBlank() ? "Defect cluster" : description)
                    + " Occurrences: " + count + ".";
        }
        String parentSummary = stringValue(parent.get("summary"));
        if (!parentSummary.isBlank()) {
            description = parentSummary + " " + description;
        }
        return description.isBlank() ? "Structured defect cluster from agent chat input." : description;
    }

    private String recommendedFocus(Map<?, ?> map) {
        List<String> focus = stringList(map.get("recommendedFocus"));
        return focus.isEmpty() ? "Plan remediation for the highest severity defect cluster." : String.join("; ", focus);
    }

    private String safeTitle(BugPattern pattern) {
        String title = stringValue(pattern.patternTitle());
        return title.isBlank() ? "critical defect cluster" : title;
    }

    private String safeDescription(BugPattern pattern) {
        String description = stringValue(pattern.description());
        String recommendation = stringValue(pattern.recommendation());
        if (!recommendation.isBlank()) {
            description = description.isBlank() ? recommendation : description + " Recommendation: " + recommendation;
        }
        return description.isBlank() ? "Address the high severity defect cluster from the bug pattern report." : description;
    }

    private String priorityFor(String severity) {
        String normalized = stringValue(severity).toLowerCase(Locale.ROOT);
        if (normalized.contains("critical") || normalized.contains("blocker") || normalized.contains("highest")) {
            return "Highest";
        }
        return "High";
    }

    private String firstNonBlank(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            String value = stringValue(map.get(key));
            if (!value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .map(this::stringValue)
                .filter(text -> !text.isBlank())
                .toList();
    }

    private String stringValueOrDefault(Object value, String defaultValue) {
        String text = stringValue(value);
        return text.isBlank() ? defaultValue : text;
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
