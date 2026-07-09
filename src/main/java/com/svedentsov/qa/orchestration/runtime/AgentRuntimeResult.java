package com.svedentsov.qa.orchestration.runtime;

import java.util.List;
import java.util.Map;

/**
 * Итог одного запуска агентской среды.
 *
 * <p>Содержит финальный ответ, признак завершенности, список наблюдений и только
 * дополняемой трассы. Этот объект сохраняется и отображается в UI, поэтому все
 * элементы трассы должны оставаться отредактированными и понятными пользователю.</p>
 */
public record AgentRuntimeResult(
        String finalAnswer,
        boolean incomplete,
        List<AgentRuntimeObservation> observations,
        List<Map<String, Object>> trace
) {

    public AgentRuntimeResult {
        finalAnswer = finalAnswer == null ? "" : finalAnswer.trim();
        incomplete = incomplete || !hasText(finalAnswer);
        observations = List.copyOf(observations == null ? List.of() : observations);
        trace = traceSnapshot(trace);
    }

    public static AgentRuntimeResult controlledAnswer(String finalAnswer, List<Map<String, Object>> trace) {
        return new AgentRuntimeResult(finalAnswer, false, List.of(), trace);
    }

    public static AgentRuntimeResult incompleteAnswer(
            String finalAnswer,
            List<AgentRuntimeObservation> observations,
            List<Map<String, Object>> trace
    ) {
        return new AgentRuntimeResult(finalAnswer, true, observations, trace);
    }

    public boolean completed() {
        return !incomplete;
    }

    private static List<Map<String, Object>> traceSnapshot(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return List.of();
        }
        return trace.stream()
                .map(AgentRuntimeImmutableMaps::copyNestedNullableValues)
                .toList();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
