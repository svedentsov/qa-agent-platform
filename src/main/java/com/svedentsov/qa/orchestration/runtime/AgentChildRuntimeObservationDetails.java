package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированные детали для наблюдения, которое возвращает дочерний агент или агентская среда.
 *
 * <p>Внешний формат остается основанным на {@code Map}, потому что он попадает в трассу,
 * траекторию и UI, но список ключей и правила проверяемых ссылок теперь сосредоточены
 * в одном контракте вместо ручной сборки внутри маппера.</p>
 */
final record AgentChildRuntimeObservationDetails(
    String target,
    String parentExecutionId,
    String childExecutionId,
    boolean childRuntime,
    String status,
    String summary,
    Map<String, Object> resultDetails,
    boolean completed,
    String runtimeStatus,
    int finalAnswerLength,
    int observationCount,
    int traceEventCount,
    String lastCapabilityName,
    String lastStatus,
    Map<String, Object> verifiableHandles
) {

    AgentChildRuntimeObservationDetails(
        String target,
        String parentExecutionId,
        String childExecutionId,
        boolean childRuntime,
        String status,
        String summary,
        Map<String, Object> resultDetails,
        boolean completed,
        int finalAnswerLength,
        int observationCount,
        int traceEventCount,
        String lastCapabilityName,
        String lastStatus,
        Map<String, Object> verifiableHandles
    ) {
        this(
            target,
            parentExecutionId,
            childExecutionId,
            childRuntime,
            status,
            summary,
            resultDetails,
            completed,
            null,
            finalAnswerLength,
            observationCount,
            traceEventCount,
            lastCapabilityName,
            lastStatus,
            verifiableHandles
        );
    }

    private static final List<String> VERIFIABLE_HANDLE_KEYS = List.of(
        "trajectoryId",
        "trajectoryExecutionId",
        "artifactId",
        "sourceId",
        "url",
        "absolutePath",
        "apiResponseId",
        "testResultId",
        AgentRuntimeContextKeys.TASK_ID,
        "asyncDelegationHandleId",
        AgentRuntimeContextKeys.CHILD_EXECUTION_ID
    );

    AgentChildRuntimeObservationDetails {
        parentExecutionId = parentExecutionId == null ? "" : parentExecutionId;
        childExecutionId = childExecutionId == null ? "" : childExecutionId;
        summary = AgentRuntimeRedactor.redactText(summary);
        resultDetails = resultDetails == null ? null : AgentRuntimeRedactor.redactNullableMap(
            AgentRuntimeImmutableMaps.copyNestedNullableValues(resultDetails)
        );
        lastCapabilityName = AgentRuntimeRedactor.redactText(lastCapabilityName);
        verifiableHandles = AgentRuntimeRedactor.redactNullableMap(
            AgentRuntimeImmutableMaps.copyNestedNullableValues(verifiableHandles)
        );
    }

    static AgentChildRuntimeObservationDetails fromChildResult(
        String target,
        AgentResult result,
        UUID parentExecutionId,
        UUID childExecutionId
    ) {
        Map<String, Object> details = result == null ? null : result.details();
        return new AgentChildRuntimeObservationDetails(
            target,
            id(parentExecutionId),
            id(childExecutionId),
            false,
            result == null || result.status() == null ? "" : result.status().name(),
            result == null ? null : result.summary(),
            details,
            false,
            0,
            0,
            0,
            null,
            null,
            verifiableHandles(details)
        );
    }

    static AgentChildRuntimeObservationDetails fromChildRuntimeResult(
        String target,
        AgentRuntimeResult result,
        AgentRuntimeObservation lastObservation,
        UUID parentExecutionId,
        UUID childExecutionId
    ) {
        Map<String, Object> lastDetails = lastObservation == null ? Map.of() : lastObservation.details();
        return new AgentChildRuntimeObservationDetails(
            target,
            id(parentExecutionId),
            id(childExecutionId),
            true,
            null,
            null,
            null,
            result != null && result.completed(),
            result == null || result.status() == null ? null : result.status().name(),
            result == null ? 0 : length(result.finalAnswer()),
            result == null ? 0 : result.observations().size(),
            result == null ? 0 : result.trace().size(),
            lastObservation == null ? null : lastObservation.capabilityName(),
            lastObservation == null || lastObservation.status() == null ? null : lastObservation.status().name(),
            verifiableHandles(lastDetails)
        );
    }

    static Map<String, Object> missingChildResult(String target, UUID parentExecutionId, UUID childExecutionId) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(AgentRuntimeContextKeys.TARGET, AgentRuntimeTraceTarget.safe(target));
        details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, id(parentExecutionId));
        details.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, id(childExecutionId));
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    static Map<String, Object> missingChildRuntimeResult(String target, UUID parentExecutionId, UUID childExecutionId) {
        Map<String, Object> details = new LinkedHashMap<>(missingChildResult(target, parentExecutionId, childExecutionId));
        details.put("childRuntime", true);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(AgentRuntimeContextKeys.TARGET, AgentRuntimeTraceTarget.safe(target));
        details.put(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, parentExecutionId);
        details.put(AgentRuntimeContextKeys.CHILD_EXECUTION_ID, childExecutionId);
        details.put("trajectoryExecutionId", childExecutionId);
        if (childRuntime) {
            details.put("childRuntime", true);
            details.put("completed", completed);
            putIfPresent(details, "runtimeStatus", runtimeStatus);
            details.put("finalAnswerLength", finalAnswerLength);
            details.put("observationCount", observationCount);
            details.put("traceEventCount", traceEventCount);
            putIfPresent(details, "lastCapabilityName", lastCapabilityName);
            putIfPresent(details, "lastStatus", lastStatus);
        } else {
            details.put("status", status);
            details.put("summary", summary);
            if (resultDetails != null) {
                details.put("resultDetails", resultDetails);
            }
        }
        putVerifiableHandles(details, verifiableHandles);
        putVerifiableHandleMetadata(details);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    static boolean hasVerifiableHandle(Map<String, Object> details) {
        return !verifiableHandleKeys(details).isEmpty();
    }

    static List<String> verifiableHandleKeys(Map<String, Object> details) {
        if (details == null || details.isEmpty()) {
            return List.of();
        }
        return VERIFIABLE_HANDLE_KEYS.stream()
            .filter(key -> hasText(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(details.get(key))))
            .distinct()
            .toList();
    }

    private static Map<String, Object> verifiableHandles(Map<String, Object> source) {
        Map<String, Object> handles = new LinkedHashMap<>();
        if (source == null) {
            return Map.of();
        }
        for (String key : VERIFIABLE_HANDLE_KEYS) {
            Object value = source.get(key);
            if (value != null) {
                handles.put(key, value);
            }
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(handles);
    }

    private static void putVerifiableHandles(Map<String, Object> target, Map<String, Object> handles) {
        for (Map.Entry<String, Object> entry : handles.entrySet()) {
            if (!hasText(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(target.get(entry.getKey())))) {
                target.put(entry.getKey(), entry.getValue());
            }
        }
    }

    private static void putVerifiableHandleMetadata(Map<String, Object> details) {
        List<String> keys = verifiableHandleKeys(details);
        details.put("hasVerifiableHandle", !keys.isEmpty());
        details.put("verifiableHandleKeys", keys);
        details.put("childResultSelfReportOnly", keys.isEmpty());
    }

    private static void putIfPresent(Map<String, Object> details, String key, String value) {
        if (hasText(value)) {
            details.put(key, AgentRuntimeRedactor.redactText(value));
        }
    }

    private static String id(UUID value) {
        return value == null ? "" : value.toString();
    }

    private static int length(String value) {
        return value == null ? 0 : value.length();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
