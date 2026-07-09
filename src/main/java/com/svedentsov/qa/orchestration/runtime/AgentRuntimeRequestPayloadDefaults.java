package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Заполняет canonical-поля `question/context` перед проверкой контракта и вызовом агента.
 *
 * <p>Класс не добавляет устаревшие ключи и держит только новый контракт агентской среды. Наружу по-прежнему
 * возвращается JSON-подобная {@code Map}, потому что {@code AgentContext} и аргументы возможностей остаются
 * основанными на {@code Map} границами сериализации.</p>
 */
public final class AgentRuntimeRequestPayloadDefaults {

    private AgentRuntimeRequestPayloadDefaults() {
    }

    public static void applyTypedRequestDefaults(Map<String, Object> payload, AgentRuntimeDecision decision) {
        if (payload == null || decision == null || !supportsToolRequestPayload(decision)) {
            return;
        }
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        String question = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                arguments.stringValue(AgentRuntimeContextKeys.QUESTION),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(payload.get(AgentRuntimeContextKeys.QUESTION)),
                arguments.stringValue(AgentRuntimeContextKeys.QUERY),
                arguments.stringValue(AgentRuntimeContextKeys.SUBTASK),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(payload.get(AgentRuntimeContextKeys.SUBTASK)),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(payload.get(AgentRuntimeContextKeys.QUERY))
        );
        if (hasText(question)) {
            payload.putIfAbsent(AgentRuntimeContextKeys.QUESTION, question);
        }
        if (!payload.containsKey(AgentRuntimeContextKeys.CONTEXT)) {
            payload.put(
                    AgentRuntimeContextKeys.CONTEXT,
                    contextPayload(payload, decision, Map.of())
            );
        }
    }

    public static Map<String, Object> contextPayload(
            Map<String, Object> payload,
            AgentRuntimeDecision decision,
            Map<String, Object> extraMetadata
    ) {
        if (payload == null || decision == null) {
            return Map.of();
        }
        return canonicalContext(
                payload,
                decision,
                AgentRuntimeDecisionArgumentsSnapshot.from(decision),
                extraMetadata == null ? Map.of() : extraMetadata
        );
    }

    private static boolean supportsToolRequestPayload(AgentRuntimeDecision decision) {
        return AgentRuntimeDecisionType.CALL_AGENT.equals(decision.type())
                || AgentRuntimeDecisionType.DELEGATE_TASK.equals(decision.type());
    }

    private static Map<String, Object> canonicalContext(
            Map<String, Object> payload,
            AgentRuntimeDecision decision,
            AgentRuntimeDecisionArgumentsSnapshot arguments,
            Map<String, Object> extraMetadata
    ) {
        Map<String, Object> context = new LinkedHashMap<>();
        copyContextValue(context, payload.get(AgentRuntimeContextKeys.CONTEXT));
        copyContextValue(context, arguments.value(AgentRuntimeContextKeys.CONTEXT));
        if (extraMetadata != null) {
            extraMetadata.forEach(context::putIfAbsent);
        }
        context.putIfAbsent(
                AgentRuntimeContextKeys.ROUTE,
                AgentRuntimeDecisionType.DELEGATE_TASK.equals(decision.type())
                        ? AgentRuntimeContextKeys.ROUTE_AGENT_RUNTIME_DELEGATED_SUBTASK
                        : AgentRuntimeContextKeys.ROUTE_AGENT_RUNTIME_CALL_AGENT
        );
        if (hasText(decision.target())) {
            context.putIfAbsent(AgentRuntimeContextKeys.TARGET, decision.target());
        }
        String subtask = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(payload.get(AgentRuntimeContextKeys.SUBTASK)),
                arguments.stringValue(AgentRuntimeContextKeys.SUBTASK),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(payload.get(AgentRuntimeContextKeys.QUESTION)),
                arguments.stringValue(AgentRuntimeContextKeys.QUESTION),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(payload.get(AgentRuntimeContextKeys.QUERY)),
                arguments.stringValue(AgentRuntimeContextKeys.QUERY)
        );
        if (hasText(subtask)) {
            context.putIfAbsent(AgentRuntimeContextKeys.SUBTASK, subtask);
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(context);
    }

    private static void copyContextValue(Map<String, Object> target, Object value) {
        if (target == null || value == null) {
            return;
        }
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, item) -> {
                if (key != null) {
                    target.putIfAbsent(key.toString(), item);
                }
            });
            return;
        }
        target.putIfAbsent(AgentRuntimeContextKeys.CONTEXT, value);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
