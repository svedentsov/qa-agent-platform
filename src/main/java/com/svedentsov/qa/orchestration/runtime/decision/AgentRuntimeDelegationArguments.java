package com.svedentsov.qa.orchestration.runtime.decision;

import java.util.List;

/**
 * Нормализованные аргументы режимов делегирования.
 *
 * <p>Record отделяет сырые {@link AgentRuntimeDecision#arguments()} от исполнителей:
 * флаги фонового/параллельного запуска, {@code inputRefs} и текст подзадачи читаются в
 * одном классе-мосте, а вызывающая логика работает с типизированными методами.</p>
 */
public record AgentRuntimeDelegationArguments(
        AgentRuntimeTaskTextArguments taskText,
        List<?> inputRefs,
        Object inputRefsPayload,
        boolean parallelRequested,
        boolean backgroundRequested
) {

    private static final List<String> PARALLEL_FLAGS = List.of(
            "parallel",
            "parallelDelegation",
            "parallelSubagents",
            "fanOut",
            "fanout"
    );
    private static final List<String> BACKGROUND_FLAGS = List.of(
            "background",
            "async",
            "backgroundResult",
            "lateResult",
            "resultReentry"
    );

    public static AgentRuntimeDelegationArguments from(AgentRuntimeDecision decision) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        Object inputRefsPayload = arguments.contains("inputRefs") ? arguments.value("inputRefs") : List.of();
        return new AgentRuntimeDelegationArguments(
                AgentRuntimeTaskTextArguments.from(decision),
                arguments.listValue("inputRefs"),
                inputRefsPayload,
                hasAnyBooleanFlag(arguments, PARALLEL_FLAGS),
                hasAnyBooleanFlag(arguments, BACKGROUND_FLAGS)
        );
    }

    public String subtaskTaskOrQuery(String fallback, String defaultValue) {
        return taskText.subtaskTaskOrQuery(fallback, defaultValue);
    }

    public String queryOrSubtask(String fallback) {
        return taskText.queryOrSubtask(fallback);
    }

    private static boolean hasAnyBooleanFlag(AgentRuntimeDecisionArgumentsSnapshot arguments, List<String> keys) {
        for (String key : keys) {
            if (arguments.booleanValue(key)) {
                return true;
            }
        }
        return false;
    }
}
