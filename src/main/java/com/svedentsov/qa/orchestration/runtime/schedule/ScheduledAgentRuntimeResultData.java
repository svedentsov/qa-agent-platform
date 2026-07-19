package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonTracePayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.schedule.entity.ScheduledJob;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированный контракт data для результата планового запуска агентского runtime.
 */
record ScheduledAgentRuntimeResultData(
        Long scheduledJobId,
        UUID runtimeRunId,
        boolean completed,
        String runtimeStatus,
        int observationCount,
        List<Map<String, Object>> trace,
        Map<String, Object> reliabilityMetadata,
        List<AgentRuntimeObservation> observations
) {

    ScheduledAgentRuntimeResultData {
        trace = AgentRuntimeJsonTracePayload.redactedCopy(trace);
        reliabilityMetadata = AgentRuntimeRedactor.redactNullableMap(
                AgentRuntimeImmutableMaps.copyNullableValues(reliabilityMetadata)
        );
        observations = observations == null ? null : Collections.unmodifiableList(new ArrayList<>(observations));
    }

    static ScheduledAgentRuntimeResultData from(
            ScheduledJob job,
            UUID runId,
            AgentRuntimeResult result,
            Map<String, Object> reliabilityMetadata
    ) {
        List<AgentRuntimeObservation> observations = result == null ? null : result.observations();
        return new ScheduledAgentRuntimeResultData(
                job == null ? null : job.getId(),
                runId,
                result != null && result.completed(),
                result == null || result.status() == null ? null : result.status().name(),
                observations == null ? 0 : observations.size(),
                result == null || result.trace() == null ? List.of() : result.trace(),
                reliabilityMetadata,
                observations
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> data = new LinkedHashMap<>(reliabilityMetadata);
        // Метаданные надежности являются дополнительными; нижележащие ключи результата агентской среды являются основными.
        data.put("scheduledJobId", scheduledJobId);
        data.put("runtimeRunId", runtimeRunId == null ? null : runtimeRunId.toString());
        data.put("completed", completed);
        data.put("runtimeStatus", runtimeStatus);
        data.put("observationCount", observationCount);
        data.put("trace", trace);
        if (observations != null) {
            data.put("observations", observations);
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(data);
    }

}
