package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Описывает вложенный компонент Agent Workflow Response Composer, используемый в контуре универсального агентского workflow.
 */
final class AgentWorkflowResponseComposer {

    String summarizeResults(List<AgentResult> results) {
        List<AgentResult> userResults = userVisibleResults(results);
        if (userResults.isEmpty()) {
            return "Агентский сценарий завершился без результата.";
        }
        if (userResults.size() == 1) {
            return summaryOrStatus(userResults.getFirst());
        }

        StringBuilder summary = new StringBuilder("Агентский сценарий завершен:\n");
        for (AgentResult result : userResults) {
            String agentName = result.agentName() == null || result.agentName().isBlank()
                    ? "агент"
                    : result.agentName();
            summary.append("- ")
                    .append(agentName)
                    .append(": ")
                    .append(summaryOrStatus(result))
                    .append('\n');
        }
        return summary.toString().trim();
    }

    String errorMessage(Throwable error) {
        if (error == null) {
            return "Неизвестная ошибка";
        }
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    private List<AgentResult> userVisibleResults(List<AgentResult> results) {
        if (results == null || results.isEmpty()) {
            return List.of();
        }
        return results.stream()
                .filter(result -> !AgentPipelineExecutionService.PIPELINE_TRACE_AGENT.equals(result.agentName()))
                .toList();
    }

    private String summaryOrStatus(AgentResult result) {
        String primaryDetailsText = primaryDetailsText(result.details());
        if (primaryDetailsText != null) {
            return primaryDetailsText;
        }
        return AgentResultText.summaryOrStatus(result);
    }

    private String primaryDetailsText(Map<String, Object> details) {
        if (details == null || details.isEmpty()) {
            return null;
        }
        for (String key : List.of("explanation", "response", "answer", "result", "message", "summary")) {
            String value = stringValue(details.get(key));
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        Object data = details.get("data");
        if (data instanceof Map<?, ?> dataMap) {
            Map<String, Object> nested = new LinkedHashMap<>();
            dataMap.forEach((key, value) -> {
                if (key instanceof String stringKey) {
                    nested.put(stringKey, value);
                }
            });
            return primaryDetailsText(nested);
        }
        return null;
    }

    private String stringValue(Object value) {
        return value == null ? null : Objects.toString(value);
    }
}
