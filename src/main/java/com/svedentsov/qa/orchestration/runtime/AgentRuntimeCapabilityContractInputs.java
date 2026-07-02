package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Эффективный снимок входных данных для проверки контракта возможности.
 *
 * <p>Сохраняет прежний порядок источников: полезная нагрузка контекста агентской среды, запрос,
 * аргументы решения без перезаписи уже найденных значений. После этого применяются типизированные
 * значения по умолчанию для канонических полей {@code question/context}.</p>
 */
record AgentRuntimeCapabilityContractInputs(Map<String, Object> values) {

    AgentRuntimeCapabilityContractInputs {
        values = AgentRuntimeImmutableMaps.copyNestedNullableValues(values);
    }

    static AgentRuntimeCapabilityContractInputs from(AgentRuntimeDecision decision, AgentRuntimeState state) {
        Map<String, Object> inputs = new LinkedHashMap<>();
        if (state != null && state.context() != null && state.context().payload() != null) {
            inputs.putAll(state.context().payload());
        }
        if (state != null && state.request() != null && state.request().query() != null) {
            inputs.putIfAbsent("query", state.request().query());
        }
        AgentRuntimeDecisionArgumentsSnapshot.from(decision).values().forEach(inputs::putIfAbsent);
        AgentRuntimeRequestPayloadDefaults.applyTypedRequestDefaults(inputs, decision);
        return new AgentRuntimeCapabilityContractInputs(inputs);
    }

    Object value(String field) {
        return values.get(field);
    }
}
