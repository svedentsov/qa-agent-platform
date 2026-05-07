package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class AgentMetricsRecommendationGenerator {

    public List<AgentMetricsDashboardResponse.RecommendedActionDto> mergeStoredActions(
            List<AgentMetricsDashboardResponse.RecommendedActionDto> storedActions
    ) {
        Map<String, AgentMetricsDashboardResponse.RecommendedActionDto> merged = new LinkedHashMap<>();
        for (AgentMetricsDashboardResponse.RecommendedActionDto action : safeActions(storedActions)) {
            merged.putIfAbsent(actionKey(action), action);
        }
        return new ArrayList<>(merged.values()).stream()
                .limit(5)
                .toList();
    }

    public AgentMetricsDashboardResponse.ActionPlanSummaryDto actionPlanSummary(
            List<AgentMetricsDashboardResponse.RecommendedActionDto> actions,
            String url
    ) {
        List<AgentMetricsDashboardResponse.RecommendedActionDto> safeActions = safeActions(actions);
        int total = safeActions.size();
        int open = countStatus(safeActions, "open", "");
        int inProgress = countStatus(safeActions, "in_progress");
        int completed = countStatus(safeActions, "done", "completed", "closed");
        int dismissed = countStatus(safeActions, "dismissed", "rejected");
        BigDecimal completionPercent = total == 0
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(completed + dismissed)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        return AgentMetricsDashboardResponse.ActionPlanSummaryDto.builder()
                .totalActions(total)
                .openActions(open)
                .inProgressActions(inProgress)
                .completedActions(completed)
                .dismissedActions(dismissed)
                .completionPercent(completionPercent)
                .status(actionPlanStatus(total, open, inProgress, completed, dismissed))
                .url(url)
                .build();
    }

    private int countStatus(List<AgentMetricsDashboardResponse.RecommendedActionDto> actions, String... statuses) {
        List<String> expected = List.of(statuses);
        return (int) actions.stream()
                .filter(action -> expected.contains(normalize(action.status())))
                .count();
    }

    private String actionPlanStatus(int total, int open, int inProgress, int completed, int dismissed) {
        if (total == 0) {
            return "empty";
        }
        if (completed + dismissed == total) {
            return "completed";
        }
        if (inProgress > 0) {
            return "in_progress";
        }
        return open > 0 ? "open" : "mixed";
    }

    private List<AgentMetricsDashboardResponse.RecommendedActionDto> safeActions(
            List<AgentMetricsDashboardResponse.RecommendedActionDto> actions
    ) {
        return actions == null ? List.of() : actions;
    }

    private String actionKey(AgentMetricsDashboardResponse.RecommendedActionDto action) {
        return normalize(action.metricCode()) + "|" + normalize(action.agentLevel()) + "|" + normalize(action.title());
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }
}
