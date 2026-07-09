package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Типизированные детали для санитарной правки видимой провайдеру стенограммы.
 */
record AgentRuntimeTranscriptRepairDetails(
        Boolean transcriptRepaired,
        String repairCode,
        Boolean repaired,
        List<String> repairCodes,
        Integer originalObservationCount,
        Integer sanitizedObservationCount,
        Boolean rawContentIncluded
) {

    AgentRuntimeTranscriptRepairDetails {
        repairCode = redactNullableText(repairCode);
        repairCodes = repairCodes == null
                ? null
                : repairCodes.stream()
                        .map(AgentRuntimeTranscriptRepairDetails::redactNullableText)
                        .toList();
    }

    static AgentRuntimeTranscriptRepairDetails nullObservation() {
        return new AgentRuntimeTranscriptRepairDetails(
                true,
                "null_observation",
                null,
                null,
                null,
                null,
                null
        );
    }

    static AgentRuntimeTranscriptRepairDetails traceResult(
            boolean repaired,
            List<String> repairCodes,
            int originalObservationCount,
            int sanitizedObservationCount
    ) {
        return new AgentRuntimeTranscriptRepairDetails(
                null,
                null,
                repaired,
                repairCodes == null ? List.of() : List.copyOf(repairCodes),
                originalObservationCount,
                sanitizedObservationCount,
                false
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "transcriptRepaired", transcriptRepaired);
        putIfPresent(details, "repairCode", repairCode);
        putIfPresent(details, "repaired", repaired);
        putIfPresent(details, "repairCodes", repairCodes);
        putIfPresent(details, "originalObservationCount", originalObservationCount);
        putIfPresent(details, "sanitizedObservationCount", sanitizedObservationCount);
        putIfPresent(details, "rawContentIncluded", rawContentIncluded);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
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
