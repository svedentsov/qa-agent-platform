package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestPayloadDefaults;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Эффективный снимок входных данных для проверки контракта возможности.
 *
 * <p>Сохраняет прежний порядок источников: полезная нагрузка контекста агентской среды, запрос,
 * аргументы решения без перезаписи уже найденных значений. После этого применяются типизированные
 * значения по умолчанию для канонических полей {@code question/context}.</p>
 */
public record AgentRuntimeCapabilityContractInputs(Map<String, Object> values) {

    public AgentRuntimeCapabilityContractInputs {
        values = AgentRuntimeImmutableMaps.copyNestedNullableValues(values);
    }

    public static AgentRuntimeCapabilityContractInputs from(AgentRuntimeDecision decision, AgentRuntimeState state) {
        Map<String, Object> inputs = new LinkedHashMap<>();
        if (state != null && state.context() != null && state.context().payload() != null) {
            inputs.putAll(state.context().payload());
        }
        if (state != null && state.request() != null && state.request().query() != null) {
            inputs.putIfAbsent("query", state.request().query());
        }
        AgentRuntimeDecisionArgumentsSnapshot.from(decision).values().forEach(inputs::putIfAbsent);
        AgentRuntimeRequestPayloadDefaults.applyTypedRequestDefaults(inputs, decision);
        applySyntheticAgentDefaults(inputs, decision);
        return new AgentRuntimeCapabilityContractInputs(inputs);
    }

    Object value(String field) {
        return values.get(field);
    }

    private static void applySyntheticAgentDefaults(Map<String, Object> inputs, AgentRuntimeDecision decision) {
        applySprintPlannerDefaults(inputs, decision);
    }

    private static void applySprintPlannerDefaults(Map<String, Object> inputs, AgentRuntimeDecision decision) {
        if (inputs == null || decision == null || !isTarget(decision, "sprint-planner") || hasValue(inputs.get("bugPatternReport"))) {
            return;
        }
        Map<String, Object> report = new LinkedHashMap<>();
        putIfText(report, "summary", inputs.get("summary"));
        putIfNonEmptyList(report, "clusters", inputs.get("clusters"));
        putIfNonEmptyList(report, "recommendedFocus", inputs.get("recommendedFocus"));
        if (!report.isEmpty()) {
            inputs.put("bugPatternReport", report);
        }
    }

    private static void putIfText(Map<String, Object> target, String key, Object value) {
        String text = textValue(value);
        if (!text.isBlank()) {
            target.put(key, text);
        }
    }

    private static void putIfNonEmptyList(Map<String, Object> target, String key, Object value) {
        if (value instanceof List<?> list && !list.isEmpty()) {
            target.put(key, list);
        }
    }

    private static boolean isTarget(AgentRuntimeDecision decision, String expected) {
        return decision.target() != null && decision.target().trim().equalsIgnoreCase(expected);
    }

    private static boolean hasValue(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Map<?, ?> map) {
            return !map.isEmpty();
        }
        if (value instanceof List<?> list) {
            return !list.isEmpty();
        }
        return !textValue(value).isBlank();
    }

    private static String textValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
