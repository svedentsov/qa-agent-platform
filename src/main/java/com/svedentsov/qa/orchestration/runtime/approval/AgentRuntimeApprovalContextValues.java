package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;

import java.util.List;
import java.util.Map;

/**
 * Общие нормализаторы для сохраненного JSON-контекста подтверждения агентской среды.
 */
final class AgentRuntimeApprovalContextValues {

    private AgentRuntimeApprovalContextValues() {
    }

    static String decisionType(AgentRuntimeDecision decision) {
        return decision == null || decision.type() == null ? "" : decision.type().name();
    }

    static String target(AgentRuntimeDecision decision) {
        String target = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(
                decision == null ? null : decision.target()
        );
        return target == null ? "" : target;
    }

    static List<String> argumentKeys(AgentRuntimeDecision decision) {
        return AgentRuntimeDecisionArgumentsSnapshot.from(decision).keys();
    }

    static String argument(AgentRuntimeDecision decision, String key) {
        return AgentRuntimeDecisionArgumentsSnapshot.from(decision).stringValue(key);
    }

    static Object runtimeContextValue(AgentRuntimeState state, String key) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return null;
        }
        return state.context().payload().get(key);
    }

    static AgentRuntimeIsolationEnvelope isolationEnvelope(AgentRuntimeState state) {
        Object raw = runtimeContextValue(state, AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY);
        return raw instanceof AgentRuntimeIsolationEnvelope envelope ? envelope : null;
    }

    static String firstNonBlank(String... values) {
        String value = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank((Object[]) values);
        return value == null || value.isBlank() ? null : value;
    }

    static String firstNonBlankOrEmpty(String... values) {
        String value = firstNonBlank(values);
        return value == null ? "" : value;
    }

    static String stringValue(Object value) {
        return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
    }

    static String stringValueOrEmpty(Object value) {
        String text = stringValue(value);
        return text == null ? "" : text;
    }

    static Map<String, Object> mapValue(Object value) {
        if (value instanceof Map<?, ?> raw) {
            return AgentRuntimeImmutableMaps.copyNestedStringKeys(raw);
        }
        return Map.of();
    }
}
