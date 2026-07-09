package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeMiddleware;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Детали middleware-цепочки, добавляемые к наблюдению без раскрытия внутренней полезной нагрузки.
 */
public final record AgentRuntimeMiddlewareTraceDetails(
        int count,
        List<String> names,
        boolean redacted
) {

    public AgentRuntimeMiddlewareTraceDetails {
        count = Math.max(0, count);
        names = names == null
                ? List.of()
                : names.stream()
                        .map(AgentRuntimeMiddlewareTraceDetails::safeText)
                        .toList();
    }

    public static AgentRuntimeMiddlewareTraceDetails from(List<AgentRuntimeMiddleware> middlewares) {
        List<AgentRuntimeMiddleware> safeMiddlewares = middlewares == null ? List.of() : middlewares;
        return new AgentRuntimeMiddlewareTraceDetails(
                safeMiddlewares.size(),
                safeMiddlewares.stream().map(AgentRuntimeMiddleware::name).toList(),
                true
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("count", count);
        details.put("names", names);
        details.put("redacted", redacted);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String safeText(String value) {
        return value == null ? "" : AgentRuntimeRedactor.redactText(value);
    }
}
