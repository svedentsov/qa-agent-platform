package com.svedentsov.qa.orchestration.runtime.schedule;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonObjectPayload;
import com.svedentsov.qa.schedule.entity.ScheduledJob;

import java.util.Map;

/**
 * Читает и хранит JSON-параметры плановой задачи перед сборкой runtime-запроса.
 */
record ScheduledAgentRuntimeParameters(Map<String, Object> values) {

    ScheduledAgentRuntimeParameters {
        values = AgentRuntimeImmutableMaps.copyNestedNullableValues(values);
    }

    static ScheduledAgentRuntimeParameters fromJob(ScheduledJob job, ObjectMapper objectMapper)
            throws JsonProcessingException {
        if (job == null || job.getParameters() == null || job.getParameters().isBlank()) {
            return new ScheduledAgentRuntimeParameters(Map.of());
        }
        return new ScheduledAgentRuntimeParameters(
                AgentRuntimeJsonObjectPayload.parseOrEmpty(job.getParameters(), objectMapper)
        );
    }

    Map<String, Object> toMap() {
        return values;
    }
}
