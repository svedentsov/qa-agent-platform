package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Trace details для стресс-проверки блокирующего транспорта провайдера.
 */
record AgentRuntimeProviderBlockingTransportTraceDetails(
        String type,
        String marker,
        boolean blockingTransport,
        int holdMs,
        String scheduler,
        Boolean cancelled,
        Integer answerLength,
        boolean payloadRedacted
) {

    AgentRuntimeProviderBlockingTransportTraceDetails {
        type = redactNullableText(type);
        marker = redactNullableText(marker);
        scheduler = redactNullableText(scheduler);
    }

    static AgentRuntimeProviderBlockingTransportTraceDetails decision(String marker, int holdMs) {
        return new AgentRuntimeProviderBlockingTransportTraceDetails(
                "PROVIDER_BLOCKING_TRANSPORT_STRESS",
                marker,
                true,
                holdMs,
                "boundedElastic",
                null,
                null,
                true
        );
    }

    static AgentRuntimeProviderBlockingTransportTraceDetails cancelled(String marker, int holdMs) {
        return new AgentRuntimeProviderBlockingTransportTraceDetails(
                null,
                marker,
                true,
                holdMs,
                null,
                true,
                null,
                true
        );
    }

    static AgentRuntimeProviderBlockingTransportTraceDetails completed(String answer, String marker, int holdMs) {
        return new AgentRuntimeProviderBlockingTransportTraceDetails(
                null,
                marker,
                true,
                holdMs,
                null,
                null,
                answer == null ? 0 : answer.length(),
                true
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "type", type);
        putIfPresent(details, "answerLength", answerLength);
        putIfPresent(details, "marker", marker);
        details.put("blockingTransport", blockingTransport);
        details.put("holdMs", holdMs);
        putIfPresent(details, "scheduler", scheduler);
        putIfPresent(details, "cancelled", cancelled);
        details.put("payloadRedacted", payloadRedacted);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }

    private static void putIfPresent(Map<String, Object> details, String key, Object value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    private static String redactNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
