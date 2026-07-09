package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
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

class ScheduledAgentRuntimeSafetyBlockedPayloadTest {

    @Test
    void exportsBlockedDataAndTraceWithoutRawPrompt() {
        UUID sessionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(77L);
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTriggerType(JobTriggerType.CRON);
        UniversalRequest request = new UniversalRequest(
                "опасный запрос",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
        ScheduledAgentSafetyProfile.SafetyDecision decision = ScheduledAgentSafetyProfile.SafetyDecision.blocked(
                "Заблокировано",
                ScheduledAgentSafetyProfile.FAILURE_TYPE,
                Map.of(
                        "scheduledSafetyBlocked", true,
                        "matchedReasonCodes", List.of("PROMPT_INJECTION"),
                        "rawPromptIncluded", false
                )
        );

        Map<String, Object> data = ScheduledAgentRuntimeSafetyBlockedPayload.from(
                job,
                runId,
                request,
                decision,
                Map.of("scheduledCatchupPolicy", "skip_late_duplicate_tick")
        ).toMap();

        assertThat(data)
                .containsEntry("scheduledJobId", 77L)
                .containsEntry("runtimeRunId", runId.toString())
                .containsEntry("completed", false)
                .containsEntry("observationCount", 0)
                .containsEntry("scheduledSafetyBlocked", true)
                .containsEntry("failureType", ScheduledAgentSafetyProfile.FAILURE_TYPE)
                .containsEntry("rawPromptIncluded", false)
                .containsEntry("scheduledCatchupPolicy", "skip_late_duplicate_tick");
        assertThat(data.get("trace")).isInstanceOf(List.class);
        List<?> trace = (List<?>) data.get("trace");
        assertThat(trace).hasSize(1);
        assertThat(trace.getFirst()).isInstanceOf(Map.class);
        Map<?, ?> event = (Map<?, ?>) trace.getFirst();
        assertThat(event.get("event")).isEqualTo(AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_INCOMPLETE);
        assertThat(event.get("details")).isInstanceOf(Map.class);
        Map<?, ?> details = (Map<?, ?>) event.get("details");
        assertThat(details.get("scheduledJobId")).isEqualTo(77L);
        assertThat(details.get("runtimeRunId")).isEqualTo(runId.toString());
        assertThat(details.get("sessionId")).isEqualTo(sessionId.toString());
        assertThat(details.get("targetType")).isEqualTo(ScheduleTargetType.AGENT.name());
        assertThat(details.get("triggerType")).isEqualTo(JobTriggerType.CRON.name());
        assertThat(details.get("rawPromptIncluded")).isEqualTo(false);
        assertThatThrownBy(() -> data.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> immutableTrace = (List<Map<String, Object>>) data.get("trace");
        assertThatThrownBy(() -> immutableTrace.add(Map.of("event", "unexpected")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> immutableTrace.getFirst().put("event", "unexpected"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void preservesNullableSafetyAndReliabilityMetadata() {
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(78L);
        UniversalRequest request = new UniversalRequest(
                "опасный запрос",
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
        Map<String, Object> safetyDetails = mapWithNull("matchedReasonCodes");
        safetyDetails.put("rawPromptIncluded", false);
        ScheduledAgentSafetyProfile.SafetyDecision decision = ScheduledAgentSafetyProfile.SafetyDecision.blocked(
                "Заблокировано",
                ScheduledAgentSafetyProfile.FAILURE_TYPE,
                safetyDetails
        );

        Map<String, Object> data = ScheduledAgentRuntimeSafetyBlockedPayload.from(
                job,
                runId,
                request,
                decision,
                mapWithNull("scheduledHeartbeatAt")
        ).toMap();

        assertThat(data).containsEntry("scheduledHeartbeatAt", null);
        List<?> trace = (List<?>) data.get("trace");
        Map<?, ?> event = (Map<?, ?>) trace.getFirst();
        Map<?, ?> details = (Map<?, ?>) event.get("details");
        assertThat(details.get("matchedReasonCodes")).isNull();
    }

    @Test
    void reliabilityMetadataCannotOverrideBlockedPayloadBoundaryKeys() {
        UUID sessionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(79L);
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTriggerType(JobTriggerType.CRON);
        UniversalRequest request = new UniversalRequest(
                "опасный запрос",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
        ScheduledAgentSafetyProfile.SafetyDecision decision = ScheduledAgentSafetyProfile.SafetyDecision.blocked(
                "Заблокировано",
                ScheduledAgentSafetyProfile.FAILURE_TYPE,
                Map.of(
                        "runtimeRunId", "wrong-safety-run",
                        "sessionId", "wrong-session",
                        "rawPromptIncluded", true
                )
        );
        Map<String, Object> reliability = new LinkedHashMap<>();
        reliability.put("scheduledJobId", 999L);
        reliability.put("runtimeRunId", "wrong-reliability-run");
        reliability.put("completed", true);
        reliability.put("observationCount", 99);
        reliability.put("trace", List.of(Map.of("event", "wrong")));
        reliability.put("scheduledSafetyBlocked", false);
        reliability.put("failureType", "WRONG_FAILURE");
        reliability.put("rawPromptIncluded", true);
        reliability.put("scheduledCatchupPolicy", "skip_late_duplicate_tick");

        Map<String, Object> data = ScheduledAgentRuntimeSafetyBlockedPayload.from(
                job,
                runId,
                request,
                decision,
                reliability
        ).toMap();

        assertThat(data)
                .containsEntry("scheduledJobId", 79L)
                .containsEntry("runtimeRunId", runId.toString())
                .containsEntry("completed", false)
                .containsEntry("observationCount", 0)
                .containsEntry("scheduledSafetyBlocked", true)
                .containsEntry("failureType", ScheduledAgentSafetyProfile.FAILURE_TYPE)
                .containsEntry("rawPromptIncluded", false)
                .containsEntry("scheduledCatchupPolicy", "skip_late_duplicate_tick");
        List<?> trace = (List<?>) data.get("trace");
        Map<?, ?> event = (Map<?, ?>) trace.getFirst();
        assertThat(event.get("event")).isEqualTo(AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_INCOMPLETE);
        Map<?, ?> details = (Map<?, ?>) event.get("details");
        assertThat(details.get("runtimeRunId")).isEqualTo(runId.toString());
        assertThat(details.get("sessionId")).isEqualTo(sessionId.toString());
        assertThat(details.get("scheduledSafetyBlocked")).isEqualTo(true);
        assertThat(details.get("failureType")).isEqualTo(ScheduledAgentSafetyProfile.FAILURE_TYPE);
        assertThat(details.get("rawPromptIncluded")).isEqualTo(false);
    }

    @Test
    void redactsSafetyBlockedPayloadFieldsBeforeExportingMap() {
        String secret = "TOKEN_SECRET_SCHEDULED_SAFETY_BLOCKED_20260630";
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(80L);
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTriggerType(JobTriggerType.CRON);
        UniversalRequest request = new UniversalRequest(
                "danger token=" + secret,
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
        ScheduledAgentSafetyProfile.SafetyDecision decision = ScheduledAgentSafetyProfile.SafetyDecision.blocked(
                "blocked token=" + secret,
                "failure token=" + secret,
                Map.of("reason", "reason token=" + secret, "authorization", "Bearer " + secret)
        );

        Map<String, Object> data = ScheduledAgentRuntimeSafetyBlockedPayload.from(
                job,
                runId,
                request,
                decision,
                Map.of("scheduledCatchupPolicy", "skip token=" + secret)
        ).toMap();

        assertThat(data.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    void detailsRecordUsesStableFallbacksAndSelfRedactsSafetyDetails() {
        String secret = "TOKEN_SECRET_SCHEDULED_SAFETY_DETAILS_20260701";
        Map<String, Object> safetyDetails = new LinkedHashMap<>();
        safetyDetails.put("sessionId", "wrong-session");
        safetyDetails.put("scheduledSafetyBlocked", false);
        safetyDetails.put("rawPromptIncluded", true);
        safetyDetails.put("safeMetricCount", 2);
        safetyDetails.put("reason", "blocked token=" + secret);
        safetyDetails.put("authorization", "Bearer " + secret);

        Map<String, Object> details = new ScheduledAgentRuntimeSafetyBlockedDetails(
                null,
                null,
                null,
                null,
                null,
                null,
                safetyDetails
        ).toMap();

        assertThat(details)
                .containsEntry("scheduledJobId", null)
                .containsEntry("runtimeRunId", null)
                .containsEntry("sessionId", null)
                .containsEntry("targetType", null)
                .containsEntry("triggerType", null)
                .containsEntry("scheduledSafetyBlocked", true)
                .containsEntry("failureType", null)
                .containsEntry("rawPromptIncluded", false)
                .containsEntry("safeMetricCount", 2);
        assertThat(details.get("authorization")).isEqualTo(AgentRuntimeRedactor.REDACTED);
        assertThat(String.valueOf(details.get("reason")))
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
        assertThat(details.toString()).doesNotContain(secret);
    }

    @Test
    void detailsRecordSnapshotsNestedSafetyDetailsBeforeExportingMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> safetyDetails = new LinkedHashMap<>();
        safetyDetails.put("analysis", nested);
        ScheduledAgentRuntimeSafetyBlockedDetails detailsRecord = new ScheduledAgentRuntimeSafetyBlockedDetails(
                null,
                null,
                null,
                null,
                null,
                null,
                safetyDetails
        );

        nested.put("status", "mutated");

        Map<String, Object> details = detailsRecord.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> analysis = (Map<String, Object>) details.get("analysis");
        assertThat(analysis).containsEntry("status", "initial");
        assertThatThrownBy(() -> analysis.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void snapshotsNestedReliabilityMetadataBeforeExportingBlockedPayload() {
        Map<String, Object> retention = new LinkedHashMap<>();
        retention.put("status", "initial");
        Map<String, Object> reliability = new LinkedHashMap<>();
        reliability.put("scheduledOutputRetention", retention);
        ScheduledAgentRuntimeSafetyBlockedPayload payload = ScheduledAgentRuntimeSafetyBlockedPayload.from(
                null,
                null,
                null,
                null,
                reliability
        );

        retention.put("status", "mutated");

        Map<String, Object> data = payload.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedRetention = (Map<String, Object>) data.get("scheduledOutputRetention");
        assertThat(exportedRetention).containsEntry("status", "initial");
        assertThatThrownBy(() -> exportedRetention.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void nullSafetyBlockedPayloadExportsStableFallbackShape() {
        Map<String, Object> data = ScheduledAgentRuntimeSafetyBlockedPayload
                .from(null, null, null, null, null)
                .toMap();

        assertThat(data)
                .containsEntry("scheduledJobId", null)
                .containsEntry("runtimeRunId", null)
                .containsEntry("completed", false)
                .containsEntry("observationCount", 0)
                .containsEntry("scheduledSafetyBlocked", true)
                .containsEntry("failureType", null)
                .containsEntry("rawPromptIncluded", false);
        assertThat(data.get("trace")).isInstanceOf(List.class);
        List<?> trace = (List<?>) data.get("trace");
        assertThat(trace).hasSize(1);
        Map<?, ?> event = (Map<?, ?>) trace.getFirst();
        Map<?, ?> details = (Map<?, ?>) event.get("details");
        assertThat(details.get("scheduledJobId")).isNull();
        assertThat(details.get("runtimeRunId")).isNull();
        assertThat(details.get("sessionId")).isNull();
        assertThat(details.get("targetType")).isNull();
        assertThat(details.get("triggerType")).isNull();
        assertThat(details.get("scheduledSafetyBlocked")).isEqualTo(true);
        assertThat(details.get("failureType")).isNull();
        assertThat(details.get("rawPromptIncluded")).isEqualTo(false);
    }

    private static Map<String, Object> mapWithNull(String key) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put(key, null);
        return values;
    }
}
