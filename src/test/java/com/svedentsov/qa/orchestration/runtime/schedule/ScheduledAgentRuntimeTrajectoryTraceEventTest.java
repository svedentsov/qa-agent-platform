package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduledAgentRuntimeTrajectoryTraceEventTest {

    @Test
    void appendsScheduledRuntimeTrajectoryEvent() {
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(42L);
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTriggerType(JobTriggerType.CRON);
        AgentRuntimeResult runtimeResult = new AgentRuntimeResult(
                "Готово",
                false,
                List.of(),
                List.of(Map.of("event", "agent_runtime_started")),
                null,
                java.util.List.of()
        );
        JobExecutionResult executionResult = new JobExecutionResult(
                true,
                "Готово",
                Map.of(),
                1L,
                1L,
                false,
                null
        );

        List<Map<String, Object>> trace = ScheduledAgentRuntimeTrajectoryTraceEvent.from(
                job,
                runId,
                runtimeResult,
                executionResult,
                Map.of("scheduledCatchupPolicy", "skip_late_duplicate_tick")
        ).appendTo(runtimeResult.trace());

        assertThat(trace).hasSize(2);
        assertThat(trace.getLast())
                .containsEntry("event", AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_RESULT)
                .containsKey("details");
        Map<?, ?> details = (Map<?, ?>) trace.getLast().get("details");
        assertThat(details.get("scheduledJobId")).isEqualTo(42L);
        assertThat(details.get("runtimeRunId")).isEqualTo(runId.toString());
        assertThat(details.get("success")).isEqualTo(true);
        assertThat(details.get("completed")).isEqualTo(true);
        assertThat(details.get("runtimeStatus")).isEqualTo("COMPLETED");
        assertThat(details.get("skipMemory")).isEqualTo(true);
        assertThat(details.get("targetType")).isEqualTo(ScheduleTargetType.AGENT.name());
        assertThat(details.get("triggerType")).isEqualTo(JobTriggerType.CRON.name());
        assertThat(details.get("scheduledCatchupPolicy")).isEqualTo("skip_late_duplicate_tick");
    }

    @Test
    void preservesNullableReliabilityMetadata() {
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(43L);
        AgentRuntimeResult runtimeResult = new AgentRuntimeResult(
                "Готово",
                true,
                List.of(),
                List.of(),
                null,
                java.util.List.of()
        );
        JobExecutionResult executionResult = new JobExecutionResult(
                true,
                "Готово",
                Map.of(),
                1L,
                1L,
                false,
                null
        );

        List<Map<String, Object>> trace = ScheduledAgentRuntimeTrajectoryTraceEvent.from(
                job,
                runId,
                runtimeResult,
                executionResult,
                mapWithNull("scheduledHeartbeatAt")
        ).appendTo(runtimeResult.trace());

        Map<?, ?> details = (Map<?, ?>) trace.getLast().get("details");
        assertThat(details.get("scheduledHeartbeatAt")).isNull();
        assertThat(details.get("runtimeStatus")).isEqualTo("INCOMPLETE");
    }

    @Test
    void reliabilityMetadataCannotOverrideTrajectoryEventBoundaryKeys() {
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(44L);
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTriggerType(JobTriggerType.CRON);
        AgentRuntimeResult runtimeResult = new AgentRuntimeResult(
                "Готово",
                false,
                List.of(),
                List.of(),
                null,
                java.util.List.of()
        );
        JobExecutionResult executionResult = new JobExecutionResult(
                true,
                "Готово",
                Map.of(),
                1L,
                1L,
                false,
                null
        );
        Map<String, Object> reliability = new LinkedHashMap<>();
        reliability.put("scheduledJobId", 999L);
        reliability.put("runtimeRunId", "wrong-run");
        reliability.put("success", false);
        reliability.put("completed", false);
        reliability.put("runtimeStatus", "WRONG_STATUS");
        reliability.put("skipMemory", false);
        reliability.put("targetType", "WRONG_TARGET");
        reliability.put("triggerType", "WRONG_TRIGGER");
        reliability.put("scheduledCatchupPolicy", "skip_late_duplicate_tick");

        List<Map<String, Object>> trace = ScheduledAgentRuntimeTrajectoryTraceEvent.from(
                job,
                runId,
                runtimeResult,
                executionResult,
                reliability
        ).appendTo(runtimeResult.trace());

        Map<?, ?> details = (Map<?, ?>) trace.getLast().get("details");
        assertThat(details.get("scheduledJobId")).isEqualTo(44L);
        assertThat(details.get("runtimeRunId")).isEqualTo(runId.toString());
        assertThat(details.get("success")).isEqualTo(true);
        assertThat(details.get("completed")).isEqualTo(true);
        assertThat(details.get("runtimeStatus")).isEqualTo("COMPLETED");
        assertThat(details.get("skipMemory")).isEqualTo(true);
        assertThat(details.get("targetType")).isEqualTo(ScheduleTargetType.AGENT.name());
        assertThat(details.get("triggerType")).isEqualTo(JobTriggerType.CRON.name());
        assertThat(details.get("scheduledCatchupPolicy")).isEqualTo("skip_late_duplicate_tick");
    }

    @Test
    void redactsReliabilityMetadataBeforeAppendingTrajectoryEvent() {
        String secret = "TOKEN_SECRET_SCHEDULED_TRAJECTORY_EVENT_20260630";
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(45L);
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTriggerType(JobTriggerType.CRON);
        AgentRuntimeResult runtimeResult = new AgentRuntimeResult(
                "done",
                false,
                List.of(),
                List.of(),
                null,
                java.util.List.of()
        );
        JobExecutionResult executionResult = new JobExecutionResult(
                true,
                "done",
                Map.of(),
                1L,
                1L,
                false,
                null
        );
        Map<String, Object> reliability = new LinkedHashMap<>();
        reliability.put("scheduledCatchupPolicy", "skip token=" + secret);
        reliability.put("authorization", "Bearer " + secret);
        reliability.put("safeMetricCount", 7);

        List<Map<String, Object>> trace = ScheduledAgentRuntimeTrajectoryTraceEvent.from(
                job,
                runId,
                runtimeResult,
                executionResult,
                reliability
        ).appendTo(runtimeResult.trace());

        assertThat(trace.getLast().toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        Map<?, ?> details = (Map<?, ?>) trace.getLast().get("details");
        assertThat(details.get("scheduledCatchupPolicy").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("authorization")).isEqualTo(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("safeMetricCount")).isEqualTo(7);
        assertThat(details.get("runtimeRunId")).isEqualTo(runId.toString());
        assertThat(details.get("scheduledJobId")).isEqualTo(45L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void appendToReturnsDeepImmutableSnapshotOfExistingTrace() {
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(46L);
        Map<String, Object> startedDetails = new LinkedHashMap<>();
        startedDetails.put("status", "initial");
        Map<String, Object> startedEvent = new LinkedHashMap<>();
        startedEvent.put("event", "agent_runtime_started");
        startedEvent.put("details", startedDetails);
        AgentRuntimeResult runtimeResult = new AgentRuntimeResult(
                "done",
                false,
                List.of(),
                List.of(startedEvent),
                null,
                java.util.List.of()
        );
        JobExecutionResult executionResult = new JobExecutionResult(
                true,
                "done",
                Map.of(),
                1L,
                1L,
                false,
                null
        );

        List<Map<String, Object>> trace = ScheduledAgentRuntimeTrajectoryTraceEvent.from(
                job,
                runId,
                runtimeResult,
                executionResult,
                Map.of()
        ).appendTo(runtimeResult.trace());
        startedDetails.put("status", "mutated");
        startedEvent.put("lateMutation", "ignored");

        Map<String, Object> copiedStartedEvent = trace.getFirst();
        Map<String, Object> copiedStartedDetails = (Map<String, Object>) copiedStartedEvent.get("details");
        assertThat(copiedStartedEvent)
                .containsEntry("event", "agent_runtime_started")
                .doesNotContainKey("lateMutation");
        assertThat(copiedStartedDetails).containsEntry("status", "initial");
        assertThatThrownBy(() -> trace.add(Map.of("event", "mutation")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedStartedEvent.put("event", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedStartedDetails.put("status", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void detailsRecordUsesStableFallbacksAndSelfRedactsReliabilityMetadata() {
        String secret = "TOKEN_SECRET_SCHEDULED_TRAJECTORY_DETAILS_20260701";
        Map<String, Object> reliability = new LinkedHashMap<>();
        reliability.put("scheduledCatchupPolicy", "skip token=" + secret);
        reliability.put("authorization", "Bearer " + secret);
        reliability.put("safeMetricCount", 3);

        Map<String, Object> details = new ScheduledAgentRuntimeTrajectoryTraceDetails(
                null,
                null,
                false,
                false,
                null,
                null,
                reliability
        ).toMap();

        assertThat(details)
                .containsEntry("scheduledJobId", null)
                .containsEntry("runtimeRunId", null)
                .containsEntry("success", false)
                .containsEntry("completed", false)
                .containsEntry("skipMemory", true)
                .containsEntry("targetType", null)
                .containsEntry("triggerType", null)
                .containsEntry("authorization", AgentRuntimeRedactor.REDACTED)
                .containsEntry("safeMetricCount", 3);
        assertThat(details.get("scheduledCatchupPolicy").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void detailsRecordSnapshotsNestedReliabilityMetadataBeforeExportingMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> reliability = new LinkedHashMap<>();
        reliability.put("retention", nested);
        ScheduledAgentRuntimeTrajectoryTraceDetails detailsRecord = new ScheduledAgentRuntimeTrajectoryTraceDetails(
                null,
                null,
                true,
                false,
                null,
                null,
                reliability
        );

        nested.put("status", "mutated");

        Map<String, Object> details = detailsRecord.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> retention = (Map<String, Object>) details.get("retention");
        assertThat(retention).containsEntry("status", "initial");
        assertThatThrownBy(() -> retention.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static Map<String, Object> mapWithNull(String key) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put(key, null);
        return values;
    }
}
