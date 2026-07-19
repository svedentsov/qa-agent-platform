package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Описывает вложенный компонент Agent Workflow Response Composer, используемый в контуре универсального агентского workflow.
 */
final class AgentWorkflowResponseComposer {

    static final String WORKFLOW_FAILED_MESSAGE =
        "Не удалось завершить агентский сценарий. Повторите попытку позже.";
    static final String WORKFLOW_INCOMPLETE_MESSAGE =
        "Агентский сценарий приостановлен. Повторите запрос, чтобы продолжить.";
    static final String WORKFLOW_TIMEOUT_MESSAGE =
        "Агентский сценарий превысил лимит времени. Повторите запрос с более узким контекстом.";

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

    String userFacingFailureMessage(Throwable error, AgentRuntimeStatus runtimeStatus) {
        if (error instanceof SourceResolutionException sourceError) {
            return sourceError.publicFailure().message();
        }
        return switch (runtimeStatus) {
            case INCOMPLETE -> WORKFLOW_INCOMPLETE_MESSAGE;
            case TIMEOUT -> WORKFLOW_TIMEOUT_MESSAGE;
            default -> WORKFLOW_FAILED_MESSAGE;
        };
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
