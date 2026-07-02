package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированные метаданные действия агентской среды.
 */
record AgentCapabilityRuntimeActionMetadata(
        String source,
        boolean workerOnly,
        boolean hiddenFromNormalChat,
        boolean requiresClaimedWorkerLease
) {

    AgentCapabilityRuntimeActionMetadata {
        source = AgentRuntimeRedactor.redactText(source);
    }

    static AgentCapabilityRuntimeActionMetadata runtimeCore() {
        return new AgentCapabilityRuntimeActionMetadata("runtime-core", false, false, false);
    }

    static AgentCapabilityRuntimeActionMetadata taskBoardWorker() {
        return new AgentCapabilityRuntimeActionMetadata("task-board-worker", true, true, true);
    }

    Map<String, Object> toMap() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source", source);
        if (workerOnly) {
            metadata.put("workerOnly", true);
        }
        if (hiddenFromNormalChat) {
            metadata.put("hiddenFromNormalChat", true);
        }
        if (requiresClaimedWorkerLease) {
            metadata.put("requiresClaimedWorkerLease", true);
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(metadata);
    }
}
