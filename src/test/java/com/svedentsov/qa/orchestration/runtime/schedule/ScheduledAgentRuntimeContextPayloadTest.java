package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduledAgentRuntimeContextPayloadTest {

    @Test
    void buildsScheduledRuntimeContextPayloadWithStableMetadata() {
        UUID runId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(42L);
        job.setName("Плановый анализ");
        job.setTriggerType(JobTriggerType.CRON);
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTargetName("runtime-agent");
        job.setProjectId(projectId);
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("zeta", "последний");
        parameters.put("alpha", "первый");

        Map<String, Object> payload = new ScheduledAgentRuntimeContextPayload(
                Map.of("existing", "value"),
                job,
                runId,
                parameters,
                Map.of("scheduledSafety", "strict"),
                Map.of("scheduledHeartbeatEnabled", true)
        ).toMap();

        assertThat(payload)
                .containsEntry("existing", "value")
                .containsEntry("requestSource", "scheduled_job")
                .containsEntry("runtimeRunId", runId.toString())
                .containsEntry("skipMemory", true)
                .containsEntry("scheduledJobId", 42L)
                .containsEntry("scheduleName", "Плановый анализ")
                .containsEntry("scheduleTriggerType", "CRON")
                .containsEntry("scheduleTargetType", "AGENT")
                .containsEntry("scheduleTargetName", "runtime-agent")
                .containsEntry("scheduledSafety", "strict")
                .containsEntry("scheduledHeartbeatEnabled", true)
                .containsEntry("projectId", projectId.toString());
        assertThat(payload.get("scheduleParameterKeys")).isEqualTo(List.of("alpha", "zeta"));
    }

    @Test
    void keepsNullableLegacyValuesFromBasePayloadAndMetadata() {
        UUID runId = UUID.randomUUID();

        Map<String, Object> basePayload = new LinkedHashMap<>();
        basePayload.put("legacyNullable", null);
        Map<String, Object> safetyMetadata = new LinkedHashMap<>();
        safetyMetadata.put("nullableSafety", null);

        Map<String, Object> payload = new ScheduledAgentRuntimeContextPayload(
                basePayload,
                (ScheduledJob) null,
                runId,
                null,
                safetyMetadata,
                null
        ).toMap();

        assertThat(payload)
                .containsKey("legacyNullable")
                .containsKey("nullableSafety")
                .containsEntry("runtimeRunId", runId.toString())
                .containsEntry("scheduledJobId", null);
        assertThat(payload.get("scheduleParameterKeys")).isEqualTo(List.of());
    }

    @Test
    void metadataCannotOverrideScheduledRuntimeBoundaryKeys() {
        UUID runId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(42L);
        job.setName("Плановый анализ");
        job.setTriggerType(JobTriggerType.CRON);
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTargetName("runtime-agent");
        job.setProjectId(projectId);
        Map<String, Object> basePayload = new LinkedHashMap<>();
        basePayload.put("requestSource", "manual");
        basePayload.put("runtimeRunId", "wrong-base-run");
        basePayload.put("skipMemory", false);
        Map<String, Object> safetyMetadata = new LinkedHashMap<>();
        safetyMetadata.put("requestSource", "unsafe");
        safetyMetadata.put("scheduledJobId", 999L);
        safetyMetadata.put("scheduleName", "Подмена");
        safetyMetadata.put("scheduleParameterKeys", List.of("wrong"));
        safetyMetadata.put("scheduledSafety", "strict");
        Map<String, Object> reliabilityMetadata = new LinkedHashMap<>();
        reliabilityMetadata.put("runtimeRunId", "wrong-reliability-run");
        reliabilityMetadata.put("skipMemory", false);
        reliabilityMetadata.put("projectId", "wrong-project");
        reliabilityMetadata.put("scheduledHeartbeatEnabled", true);

        Map<String, Object> payload = new ScheduledAgentRuntimeContextPayload(
                basePayload,
                job,
                runId,
                Map.of("alpha", "первый"),
                safetyMetadata,
                reliabilityMetadata
        ).toMap();

        assertThat(payload)
                .containsEntry("requestSource", "scheduled_job")
                .containsEntry("runtimeRunId", runId.toString())
                .containsEntry("skipMemory", true)
                .containsEntry("scheduledJobId", 42L)
                .containsEntry("scheduleName", "Плановый анализ")
                .containsEntry("scheduleTriggerType", "CRON")
                .containsEntry("scheduleTargetType", "AGENT")
                .containsEntry("scheduleTargetName", "runtime-agent")
                .containsEntry("projectId", projectId.toString())
                .containsEntry("scheduledSafety", "strict")
                .containsEntry("scheduledHeartbeatEnabled", true);
        assertThat(payload.get("scheduleParameterKeys")).isEqualTo(List.of("alpha"));
    }

    @Test
    void redactsScheduledMetadataAndDisplayFieldsBeforeExportingContextPayload() {
        String secret = "TOKEN_SECRET_SCHEDULED_CONTEXT_20260630";
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(44L);
        job.setName("schedule token=" + secret);
        job.setTriggerType(JobTriggerType.CRON);
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTargetName("target bearer " + secret);
        Map<String, Object> safetyMetadata = new LinkedHashMap<>();
        safetyMetadata.put("scheduledSafety", "strict token=" + secret);
        safetyMetadata.put("authorization", "Bearer " + secret);
        Map<String, Object> reliabilityMetadata = new LinkedHashMap<>();
        reliabilityMetadata.put("scheduledHeartbeatNote", "token=" + secret);
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put(secret, "unsafe key");

        Map<String, Object> payload = new ScheduledAgentRuntimeContextPayload(
                Map.of("existing", "value"),
                job,
                runId,
                parameters,
                safetyMetadata,
                reliabilityMetadata
        ).toMap();

        assertThat(payload.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(payload)
                .containsEntry("requestSource", "scheduled_job")
                .containsEntry("runtimeRunId", runId.toString())
                .containsEntry("skipMemory", true)
                .containsEntry("scheduledJobId", 44L)
                .containsEntry("authorization", AgentRuntimeRedactor.REDACTED);
        assertThat(payload.get("scheduleName").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(payload.get("scheduleTargetName").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(payload.get("scheduledSafety").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(payload.get("scheduledHeartbeatNote").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(payload.get("scheduleParameterKeys").toString()).contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void exportsImmutableScheduledRuntimeContextPayloadSnapshot() {
        Map<String, Object> payload = new ScheduledAgentRuntimeContextPayload(
                Map.of("existing", "value"),
                (ScheduledJob) null,
                null,
                Map.of("alpha", "first"),
                null,
                null
        ).toMap();

        assertThat(payload)
                .containsEntry("existing", "value")
                .containsEntry("runtimeRunId", null)
                .containsEntry("scheduledJobId", null);
        assertThatThrownBy(() -> payload.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        @SuppressWarnings("unchecked")
        List<String> parameterKeys = (List<String>) payload.get("scheduleParameterKeys");
        assertThatThrownBy(() -> parameterKeys.add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void snapshotsNestedBasePayloadAndParametersBeforeExportingContextPayload() {
        Map<String, Object> nestedBase = new LinkedHashMap<>();
        nestedBase.put("mode", "initial");
        Map<String, Object> basePayload = new LinkedHashMap<>();
        basePayload.put("nested", nestedBase);
        Map<String, Object> parameterLimits = new LinkedHashMap<>();
        parameterLimits.put("topK", 3);
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("limits", parameterLimits);
        ScheduledAgentRuntimeContextPayload contextPayload = new ScheduledAgentRuntimeContextPayload(
                basePayload,
                (ScheduledJob) null,
                null,
                parameters,
                null,
                null
        );

        nestedBase.put("mode", "mutated");
        parameterLimits.put("topK", 99);

        Map<String, Object> payload = contextPayload.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedNestedBase = (Map<String, Object>) payload.get("nested");
        assertThat(exportedNestedBase).containsEntry("mode", "initial");
        assertThatThrownBy(() -> exportedNestedBase.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> capturedLimits = (Map<String, Object>) contextPayload.parameters().get("limits");
        assertThat(capturedLimits).containsEntry("topK", 3);
        assertThatThrownBy(() -> capturedLimits.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void snapshotsNestedSafetyAndReliabilityMetadataBeforeExportingContextPayload() {
        Map<String, Object> safetyNested = new LinkedHashMap<>();
        safetyNested.put("profile", "initial");
        Map<String, Object> safetyMetadata = new LinkedHashMap<>();
        safetyMetadata.put("scheduledSafetyDetails", safetyNested);
        Map<String, Object> reliabilityNested = new LinkedHashMap<>();
        reliabilityNested.put("status", "initial");
        Map<String, Object> reliabilityMetadata = new LinkedHashMap<>();
        reliabilityMetadata.put("scheduledOutputRetention", reliabilityNested);
        ScheduledAgentRuntimeContextPayload contextPayload = new ScheduledAgentRuntimeContextPayload(
                Map.of(),
                (ScheduledJob) null,
                null,
                Map.of(),
                safetyMetadata,
                reliabilityMetadata
        );

        safetyNested.put("profile", "mutated");
        reliabilityNested.put("status", "mutated");

        Map<String, Object> payload = contextPayload.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedSafety = (Map<String, Object>) payload.get("scheduledSafetyDetails");
        @SuppressWarnings("unchecked")
        Map<String, Object> exportedReliability = (Map<String, Object>) payload.get("scheduledOutputRetention");
        assertThat(exportedSafety).containsEntry("profile", "initial");
        assertThat(exportedReliability).containsEntry("status", "initial");
        assertThatThrownBy(() -> exportedSafety.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedReliability.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void snapshotsMutableScheduledJobMetadataBeforeExportingContextPayload() {
        UUID runId = UUID.randomUUID();
        UUID originalProjectId = UUID.randomUUID();
        UUID mutatedProjectId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(45L);
        job.setName("Плановый анализ");
        job.setTriggerType(JobTriggerType.CRON);
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTargetName("runtime-agent");
        job.setProjectId(originalProjectId);
        ScheduledAgentRuntimeContextPayload contextPayload = new ScheduledAgentRuntimeContextPayload(
                Map.of(),
                job,
                runId,
                Map.of(),
                Map.of(),
                Map.of()
        );

        job.setId(999L);
        job.setName("Подмененное имя");
        job.setTargetName("mutated-agent");
        job.setProjectId(mutatedProjectId);

        Map<String, Object> payload = contextPayload.toMap();

        assertThat(payload)
                .containsEntry("scheduledJobId", 45L)
                .containsEntry("scheduleName", "Плановый анализ")
                .containsEntry("scheduleTargetName", "runtime-agent")
                .containsEntry("projectId", originalProjectId.toString())
                .doesNotContainEntry("scheduledJobId", 999L)
                .doesNotContainEntry("projectId", mutatedProjectId.toString());
    }
}
