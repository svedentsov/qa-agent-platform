package com.svedentsov.qa.orchestration.runtime.checkpoint;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.Map;

/**
 * Типизированная оболочка над JSON details восстанавливаемой контрольной точки.
 *
 * <p>Trace остается внешним map-контрактом, но сервис возобновления читает из него
 * именованные поля через этот boundary, а не через разрозненные строковые ключи.</p>
 */
record AgentRuntimeRecoverableCheckpointPayload(Map<String, Object> values) {

    AgentRuntimeRecoverableCheckpointPayload {
        values = normalize(values);
    }

    static AgentRuntimeRecoverableCheckpointPayload fromDetails(Object details) {
        if (details instanceof Map<?, ?> map) {
            return new AgentRuntimeRecoverableCheckpointPayload(AgentRuntimeImmutableMaps.copyStringKeys(map));
        }
        return new AgentRuntimeRecoverableCheckpointPayload(Map.of());
    }

    boolean recoverable() {
        return Boolean.TRUE.equals(values.get("recoverable"));
    }

    String answerOr(String fallback) {
        return text(values.get("resumeAnswer"), fallback);
    }

    String marker() {
        return text(values.get("marker"), "");
    }

    String checkpointId() {
        return text(values.get("checkpointId"), "");
    }

    private static Map<String, Object> normalize(Map<String, Object> source) {
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(source);
    }

    private static String text(Object value, String fallback) {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(value, fallback);
    }
}
