package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.AgentResultText;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Преобразует результаты дочернего агента или агентской среды в наблюдение родительской агентской среды.
 */
final class AgentChildRuntimeResultMapper {

    AgentRuntimeObservation fromChildResult(
            String target,
            AgentResult result,
            UUID parentExecutionId,
            UUID childExecutionId
    ) {
        if (result == null) {
            return failure(
                    "subagent:" + target,
                    "Подагент не вернул результат.",
                    AgentChildRuntimeObservationDetails.missingChildResult(target, parentExecutionId, childExecutionId)
            );
        }
        AgentRuntimeObservation.Status status = AgentRuntimeObservation.Status.FAILURE;
        if (result.status() == AgentResult.Status.SUCCESS) {
            status = AgentRuntimeObservation.Status.SUCCESS;
        } else if (result.status() == AgentResult.Status.PENDING) {
            status = AgentRuntimeObservation.Status.PENDING_APPROVAL;
        }
        Map<String, Object> details = AgentChildRuntimeObservationDetails
                .fromChildResult(target, result, parentExecutionId, childExecutionId)
                .toMap();
        return new AgentRuntimeObservation(
                "subagent:" + target,
                status,
                summaryOrStatus(result),
                details
        );
    }

    AgentRuntimeObservation fromChildRuntimeResult(
            String target,
            AgentRuntimeResult result,
            UUID parentExecutionId,
            UUID childExecutionId
    ) {
        if (result == null) {
            return failure(
                    "subagent:" + target,
                    "Дочерняя среда выполнения не вернула результат.",
                    AgentChildRuntimeObservationDetails.missingChildRuntimeResult(target, parentExecutionId, childExecutionId)
            );
        }
        AgentRuntimeObservation lastObservation = lastObservation(result);
        AgentRuntimeObservation.Status status = childRuntimeStatus(result, lastObservation);
        String summary = childRuntimeSummary(result, lastObservation);
        Map<String, Object> details = AgentChildRuntimeObservationDetails
                .fromChildRuntimeResult(target, result, lastObservation, parentExecutionId, childExecutionId)
                .toMap();
        return new AgentRuntimeObservation(
                "subagent:" + target,
                status,
                summary,
                details
        );
    }

    boolean hasVerifiableHandle(Map<String, Object> details) {
        return AgentChildRuntimeObservationDetails.hasVerifiableHandle(details);
    }

    List<String> verifiableHandleKeys(Map<String, Object> details) {
        return AgentChildRuntimeObservationDetails.verifiableHandleKeys(details);
    }

    private AgentRuntimeObservation.Status childRuntimeStatus(AgentRuntimeResult result, AgentRuntimeObservation lastObservation) {
        if (lastObservation != null && lastObservation.status() == AgentRuntimeObservation.Status.PENDING_APPROVAL) {
            return AgentRuntimeObservation.Status.PENDING_APPROVAL;
        }
        if (!result.completed()) {
            return AgentRuntimeObservation.Status.FAILURE;
        }
        if (lastObservation != null && lastObservation.status() == AgentRuntimeObservation.Status.FAILURE) {
            return AgentRuntimeObservation.Status.FAILURE;
        }
        return AgentRuntimeObservation.Status.SUCCESS;
    }

    private String childRuntimeSummary(AgentRuntimeResult result, AgentRuntimeObservation lastObservation) {
        if (hasText(result.finalAnswer())) {
            return result.finalAnswer();
        }
        if (lastObservation != null && hasText(lastObservation.summary())) {
            return lastObservation.summary();
        }
        if (result.incomplete()) {
            return "Дочерняя среда выполнения завершилась без полного результата.";
        }
        return "Дочерняя среда выполнения завершилась без пользовательского результата.";
    }

    private AgentRuntimeObservation lastObservation(AgentRuntimeResult result) {
        if (result == null || result.observations().isEmpty()) {
            return null;
        }
        return result.observations().getLast();
    }

    private String summaryOrStatus(AgentResult result) {
        if (result.details() != null) {
            for (String key : List.of("answer", "summary", "result", "message")) {
                String value = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(result.details().get(key));
                if (hasText(value)) {
                    return value;
                }
            }
        }
        return AgentResultText.summaryOrStatus(result);
    }

    private AgentRuntimeObservation failure(String capabilityName, String summary, Map<String, Object> details) {
        return new AgentRuntimeObservation(
                capabilityName,
                AgentRuntimeObservation.Status.FAILURE,
                summary,
                details
        );
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
