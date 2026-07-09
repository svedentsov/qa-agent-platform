package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Детали события трассы, фиксирующего решение планировщика в основном агентском цикле.
 *
 * <p>Контракт отличается от полезной нагрузки контекста: в трассу попадают только ключи аргументов и агрегированная
 * статистика использования провайдера, без самих аргументов и без метаданных инструментов провайдера.</p>
 */
record AgentRuntimeDecisionTraceDetails(
        String type,
        String target,
        String rationale,
        List<String> argumentKeys,
        Map<String, Object> providerUsage
) {

    AgentRuntimeDecisionTraceDetails {
        argumentKeys = argumentKeys == null ? List.of() : List.copyOf(argumentKeys);
        providerUsage = providerUsage == null ? null : AgentRuntimeImmutableMaps.copyNestedNullableValues(providerUsage);
    }

    static AgentRuntimeDecisionTraceDetails from(AgentRuntimeDecision decision) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        return new AgentRuntimeDecisionTraceDetails(
                decision.type().name(),
                decision.target(),
                decision.rationale(),
                arguments.keys(),
                decision.providerUsage() == null ? null : decision.providerUsage().traceSummary()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(AgentRuntimeContextKeys.TYPE, type);
        if (target != null) {
            details.put(AgentRuntimeContextKeys.TARGET, AgentRuntimeTraceTarget.safe(target));
        }
        if (rationale != null) {
            details.put(AgentRuntimeContextKeys.RATIONALE, AgentRuntimeRedactor.redactText(rationale));
        }
        if (!argumentKeys.isEmpty()) {
            details.put("argumentKeys", argumentKeys);
        }
        if (providerUsage != null) {
            details.put("providerUsage", providerUsage);
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }
}
