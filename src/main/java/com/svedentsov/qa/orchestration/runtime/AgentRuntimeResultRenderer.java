package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.AgentResultText;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Формирует безопасные пользовательские summaries из результатов агентов.
 *
 * <p>Renderer держит единые правила для одиночного вызова агента и для
 * результатов конвейеров: агент трассы сценария скрывается из пользовательского
 * вывода, а текст результата берется из понятных полей деталей до резервного перехода на
 * summary/status.</p>
 */
final class AgentRuntimeResultRenderer {

    private AgentRuntimeResultRenderer() {
    }

    static AgentRuntimeObservation pipelineObservation(String pipelineName, List<AgentResult> results) {
        List<AgentResult> visibleResults = userVisibleResults(results);
        AgentRuntimeObservation.Status status = visibleResults.stream().anyMatch(result -> result.status() == AgentResult.Status.FAILURE)
                ? AgentRuntimeObservation.Status.FAILURE
                : AgentRuntimeObservation.Status.SUCCESS;
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("pipelineName", pipelineName);
        details.put("stepCount", visibleResults.size());
        details.put("steps", visibleResults.stream().map(AgentRuntimeResultRenderer::resultDetails).toList());
        return new AgentRuntimeObservation(
                pipelineName,
                status,
                summarizeResults(visibleResults),
                AgentRuntimeImmutableMaps.copyNestedNullableValues(details)
        );
    }

    static String summaryOrStatus(AgentResult result) {
        String primaryDetailsText = primaryDetailsText(result.details());
        if (primaryDetailsText != null) {
            return primaryDetailsText;
        }
        return AgentResultText.summaryOrStatus(result);
    }

    private static List<AgentResult> userVisibleResults(List<AgentResult> results) {
        if (results == null || results.isEmpty()) {
            return List.of();
        }
        return results.stream()
                .filter(result -> !AgentOrchestratorService.WORKFLOW_TRACE_AGENT.equals(result.agentName()))
                .toList();
    }

    private static Map<String, Object> resultDetails(AgentResult result) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (result.agentName() != null) {
            details.put("agentName", result.agentName());
        }
        if (result.status() != null) {
            details.put("status", result.status().name());
        }
        if (result.summary() != null) {
            details.put("summary", result.summary());
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static String summarizeResults(List<AgentResult> results) {
        if (results == null || results.isEmpty()) {
            return "Конвейер завершен без пользовательских результатов.";
        }
        if (results.size() == 1) {
            return summaryOrStatus(results.getFirst());
        }
        StringBuilder summary = new StringBuilder("Конвейер завершен:\n");
        for (AgentResult result : results) {
            String agentName = hasText(result.agentName()) ? result.agentName() : "агент";
            summary.append("- ")
                    .append(agentName)
                    .append(": ")
                    .append(summaryOrStatus(result))
                    .append('\n');
        }
        return summary.toString().trim();
    }

    private static String primaryDetailsText(Map<String, Object> details) {
        if (details == null || details.isEmpty()) {
            return null;
        }
        for (String key : List.of("explanation", "response", "answer", "result", "message", "summary")) {
            String value = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(details.get(key));
            if (hasText(value)) {
                return value;
            }
        }
        Object data = details.get("data");
        if (data instanceof Map<?, ?> dataMap) {
            Map<String, Object> nested = new LinkedHashMap<>();
            dataMap.forEach((key, value) -> {
                if (key instanceof String stringKey && value != null) {
                    nested.put(stringKey, value);
                }
            });
            return primaryDetailsText(nested);
        }
        return null;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
