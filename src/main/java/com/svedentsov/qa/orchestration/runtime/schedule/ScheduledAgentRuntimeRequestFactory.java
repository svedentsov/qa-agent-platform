package com.svedentsov.qa.orchestration.runtime.schedule;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.schedule.entity.ScheduledJob;

import java.util.Map;
import java.util.UUID;

/**
 * Собирает входной запрос агентского runtime из параметров плановой задачи.
 */
final class ScheduledAgentRuntimeRequestFactory {

    private final ObjectMapper objectMapper;

    ScheduledAgentRuntimeRequestFactory(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    Map<String, Object> parameters(ScheduledJob job) throws Exception {
        return ScheduledAgentRuntimeParameters.fromJob(job, objectMapper).toMap();
    }

    UniversalRequest request(ScheduledJob job, Map<String, Object> parameters) {
        return ScheduledAgentRuntimeRequestInput.from(job, parameters, objectMapper).toRequest();
    }

    AgentContext withScheduleMetadata(
            AgentContext context,
            ScheduledJob job,
            UUID runId,
            Map<String, Object> parameters,
            Map<String, Object> safetyMetadata,
            Map<String, Object> reliabilityMetadata
    ) {
        Map<String, Object> payload = new ScheduledAgentRuntimeContextPayload(
                context == null ? Map.of() : context.payload(),
                job,
                runId,
                parameters,
                safetyMetadata,
                reliabilityMetadata
        ).toMap();
        UUID sessionId = context == null ? null : context.sessionId();
        return new AgentContext(sessionId, context == null ? null : context.traceId(), payload);
    }
}
