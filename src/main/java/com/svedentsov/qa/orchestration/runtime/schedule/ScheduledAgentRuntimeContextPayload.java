package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.schedule.entity.ScheduledJob;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Собирает полезную нагрузку контекста планового запуска агентской среды.
 */
record ScheduledAgentRuntimeContextPayload(
        Map<String, Object> basePayload,
        ScheduledAgentRuntimeContextJobMetadata jobMetadata,
        UUID runId,
        Map<String, Object> parameters,
        Map<String, Object> safetyMetadata,
        Map<String, Object> reliabilityMetadata
) {

    ScheduledAgentRuntimeContextPayload(
            Map<String, Object> basePayload,
            ScheduledJob job,
            UUID runId,
            Map<String, Object> parameters,
            Map<String, Object> safetyMetadata,
            Map<String, Object> reliabilityMetadata
    ) {
        this(
                basePayload,
                ScheduledAgentRuntimeContextJobMetadata.from(job),
                runId,
                parameters,
                safetyMetadata,
                reliabilityMetadata
        );
    }

    ScheduledAgentRuntimeContextPayload {
        basePayload = AgentRuntimeImmutableMaps.copyNestedNullableValues(basePayload);
        parameters = AgentRuntimeImmutableMaps.copyNestedNullableValues(parameters);
        safetyMetadata = AgentRuntimeRedactor.redactNullableMap(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(safetyMetadata)
        );
        reliabilityMetadata = AgentRuntimeRedactor.redactNullableMap(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(reliabilityMetadata)
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> payload = new LinkedHashMap<>(basePayload);
        payload.putAll(safetyMetadata);
        payload.putAll(reliabilityMetadata);
        // Внешние метаданные применяются первыми; нижележащие ключи границы планового запуска являются основными.
        payload.put("requestSource", "scheduled_job");
        payload.put("runtimeRunId", runId == null ? null : runId.toString());
        payload.put("skipMemory", true);
        payload.put("scheduledJobId", jobMetadata.scheduledJobId());
        payload.put("scheduleName", jobMetadata.scheduleName());
        payload.put("scheduleTriggerType", jobMetadata.scheduleTriggerType());
        payload.put("scheduleTargetType", jobMetadata.scheduleTargetType());
        payload.put("scheduleTargetName", jobMetadata.scheduleTargetName());
        payload.put("scheduleParameterKeys", AgentRuntimeRedactor.redactValue(
                "scheduleParameterKeys",
                parameters.keySet().stream().sorted().toList()
        ));
        if (jobMetadata.projectId() != null) {
            payload.put("projectId", jobMetadata.projectId().toString());
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(payload);
    }

}

/**
 * Хранит компактный набор данных Scheduled Agent Runtime Context Job Metadata, передаваемый внутри контура планировщика agent runtime.
 */
record ScheduledAgentRuntimeContextJobMetadata(
        Long scheduledJobId,
        String scheduleName,
        String scheduleTriggerType,
        String scheduleTargetType,
        String scheduleTargetName,
        UUID projectId
) {

    ScheduledAgentRuntimeContextJobMetadata {
        scheduleName = redactNullableText(scheduleName);
        scheduleTargetName = redactNullableText(scheduleTargetName);
    }

    static ScheduledAgentRuntimeContextJobMetadata from(ScheduledJob job) {
        return new ScheduledAgentRuntimeContextJobMetadata(
                job == null ? null : job.getId(),
                job == null ? null : job.getName(),
                job == null || job.getTriggerType() == null ? null : job.getTriggerType().name(),
                job == null || job.getTargetType() == null ? null : job.getTargetType().name(),
                ScheduledAgentRuntimeMetadata.targetName(job),
                job == null ? null : job.getProjectId()
        );
    }

    private static String redactNullableText(String value) {
        return value == null ? null : AgentRuntimeRedactor.redactText(value);
    }
}
