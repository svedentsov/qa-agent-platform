package com.svedentsov.qa.orchestration.runtime.provider;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированное представление над JSON-подобными аргументами нативного вызова инструмента провайдера.
 *
 * <p>Сырая карта остается на JSON-границе, но выбор псевдонимов цели, резервной причины
 * и метаданных провайдера больше не размазан внутри адаптера.</p>
 */
record AgentRuntimeProviderToolDecisionArguments(Map<String, Object> values) {

    AgentRuntimeProviderToolDecisionArguments {
        values = AgentRuntimeImmutableMaps.copyNestedNullableValues(values);
    }

    static AgentRuntimeProviderToolDecisionArguments from(Map<String, Object> values) {
        return new AgentRuntimeProviderToolDecisionArguments(values);
    }

    AgentRuntimeProviderToolDecisionArguments withProviderMetadata(AgentRuntimeProviderToolCallMetadata metadata) {
        Map<String, Object> updated = new LinkedHashMap<>(values);
        if (metadata != null) {
            updated.putAll(metadata.toMap());
        }
        return new AgentRuntimeProviderToolDecisionArguments(updated);
    }

    String target(AgentRuntimeDecisionType type) {
        return switch (type) {
            case CALL_AGENT, DELEGATE_TASK -> firstText("target", "agentName", "agent", "name");
            case CALL_PIPELINE -> firstText("target", "pipelineName", "pipeline", "name");
            case CAPABILITY_DESCRIBE -> firstText("target", "capabilityName", "capability", "name");
            case SKILL_VIEW, SKILL_UPDATE_PROPOSE -> firstText("target", "skillId", "id", "name");
            default -> stringValue("target");
        };
    }

    String rationale(String fallback) {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(stringValue("rationale"), fallback);
    }

    Map<String, Object> toMap() {
        return values;
    }

    private String firstText(String... keys) {
        if (keys == null) {
            return "";
        }
        Object[] candidates = new Object[keys.length];
        for (int index = 0; index < keys.length; index++) {
            candidates[index] = stringValue(keys[index]);
        }
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(candidates);
    }

    private String stringValue(String key) {
        if (key == null) {
            return null;
        }
        return normalized(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(values.get(key)));
    }

    private String normalized(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
