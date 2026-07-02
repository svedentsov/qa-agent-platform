package com.svedentsov.qa.orchestration.runtime;

import java.util.List;
import java.util.Map;

/**
 * Итог одного запуска агентской среды.
 *
 * <p>Содержит финальный ответ, признак возврата к старому workflow, список
 * наблюдений и только дополняемой трассы. Этот объект сохраняется и отображается в UI,
 * поэтому все элементы трассы должны оставаться отредактированными и понятными
 * пользователю.</p>
 */
public record AgentRuntimeResult(
        String finalAnswer,
        boolean fallbackToWorkflow,
        List<AgentRuntimeObservation> observations,
        List<Map<String, Object>> trace
) {

    public AgentRuntimeResult {
        finalAnswer = finalAnswer == null ? "" : finalAnswer.trim();
        observations = List.copyOf(observations == null ? List.of() : observations);
        trace = traceSnapshot(trace);
    }

    public static AgentRuntimeResult fallback(List<Map<String, Object>> trace) {
        return new AgentRuntimeResult("", true, List.of(), trace);
    }

    public static AgentRuntimeResult controlledFallback(String finalAnswer, List<Map<String, Object>> trace) {
        return new AgentRuntimeResult(finalAnswer, false, List.of(), trace);
    }

    private static List<Map<String, Object>> traceSnapshot(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return List.of();
        }
        return trace.stream()
                .map(AgentRuntimeImmutableMaps::copyNestedNullableValues)
                .toList();
    }
}
