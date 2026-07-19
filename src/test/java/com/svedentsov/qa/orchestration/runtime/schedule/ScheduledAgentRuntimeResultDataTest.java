package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduledAgentRuntimeResultDataTest {

    @Test
    void exportsRuntimeResultDataWithLegacyKeys() {
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(42L);
        Map<String, Object> reliability = new LinkedHashMap<>();
        reliability.put("scheduledHeartbeatAt", null);
        reliability.put("scheduledCatchupPolicy", "skip_late_duplicate_tick");
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Готово",
                false,
                List.of(new AgentRuntimeObservation(
                        "CALL_RAG",
                        AgentRuntimeObservation.Status.SUCCESS,
                        "Найдены факты",
                        Map.of()
                )),
                List.of(Map.of("event", "agent_runtime_started")),
                null,
                java.util.List.of()
        );

        Map<String, Object> data = ScheduledAgentRuntimeResultData.from(job, runId, result, reliability).toMap();

        assertThat(data)
                .containsEntry("scheduledJobId", 42L)
                .containsEntry("runtimeRunId", runId.toString())
                .containsEntry("completed", true)
                .containsEntry("runtimeStatus", "COMPLETED")
                .containsEntry("observationCount", 1)
                .containsEntry("scheduledHeartbeatAt", null)
                .containsEntry("scheduledCatchupPolicy", "skip_late_duplicate_tick")
                .containsKeys("trace", "observations");
    }

    @Test
    void reliabilityMetadataCannotOverrideRuntimeResultBoundaryKeys() {
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(43L);
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "Найдены факты",
                Map.of()
        );
        List<Map<String, Object>> runtimeTrace = List.of(Map.of("event", "agent_runtime_started"));
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Готово",
                false,
                List.of(observation),
                runtimeTrace,
                null,
                java.util.List.of()
        );
        Map<String, Object> reliability = new LinkedHashMap<>();
        reliability.put("scheduledJobId", 999L);
        reliability.put("runtimeRunId", "wrong-run");
        reliability.put("completed", false);
        reliability.put("observationCount", 99);
        reliability.put("trace", List.of(Map.of("event", "wrong")));
        reliability.put("observations", List.of("wrong"));
        reliability.put("scheduledCatchupPolicy", "skip_late_duplicate_tick");

        Map<String, Object> data = ScheduledAgentRuntimeResultData.from(job, runId, result, reliability).toMap();

        assertThat(data)
                .containsEntry("scheduledJobId", 43L)
                .containsEntry("runtimeRunId", runId.toString())
                .containsEntry("completed", true)
                .containsEntry("observationCount", 1)
                .containsEntry("trace", runtimeTrace)
                .containsEntry("observations", List.of(observation))
                .containsEntry("scheduledCatchupPolicy", "skip_late_duplicate_tick");
    }

    @Test
    void redactsObservationFieldsBeforeExportingScheduledResultData() {
        String secret = "TOKEN_SECRET_SCHEDULED_RESULT_OBSERVATION_20260630";
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(44L);
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG token=" + secret,
                AgentRuntimeObservation.Status.SUCCESS,
                "summary token=" + secret,
                Map.of("answer", "answer token=" + secret),
                "tool token=" + secret,
                "CALL_RAG token=" + secret,
                "content token=" + secret
        );
        AgentRuntimeResult result = new AgentRuntimeResult(
                "done token=" + secret,
                false,
                List.of(observation),
                List.of(Map.of("event", "agent_runtime_started", "details", Map.of("authorization", "Bearer " + secret))),
                null,
                java.util.List.of()
        );

        Map<String, Object> data = ScheduledAgentRuntimeResultData
                .from(job, runId, result, Map.of("scheduledCatchupPolicy", "skip token=" + secret))
                .toMap();

        assertThat(data.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    void redactsReliabilityMetadataInsideRecordState() {
        String secret = "TOKEN_SECRET_SCHEDULED_RESULT_RELIABILITY_STATE_20260630";
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(45L);
        AgentRuntimeResult result = new AgentRuntimeResult(
                "done",
                false,
                List.of(),
                List.of(),
                null,
                java.util.List.of()
        );

        ScheduledAgentRuntimeResultData resultData = ScheduledAgentRuntimeResultData.from(
                job,
                runId,
                result,
                Map.of(
                        "authorization", "Bearer " + secret,
                        "scheduledCatchupPolicy", "skip token=" + secret
                )
        );

        assertThat(resultData.reliabilityMetadata().toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    void exportsDeepImmutableReliabilityMetadataSnapshot() {
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(46L);
        Map<String, Object> retention = new LinkedHashMap<>();
        retention.put("status", "initial");
        Map<String, Object> reliability = new LinkedHashMap<>();
        reliability.put("scheduledOutputRetention", retention);
        AgentRuntimeResult result = new AgentRuntimeResult(
                "done",
                false,
                List.of(),
                List.of(),
                null,
                java.util.List.of()
        );

        ScheduledAgentRuntimeResultData resultData = ScheduledAgentRuntimeResultData.from(
                job,
                runId,
                result,
                reliability
        );
        retention.put("status", "mutated");

        Map<String, Object> data = resultData.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedRetention = (Map<String, Object>) data.get("scheduledOutputRetention");
        assertThat(exportedRetention)
                .containsEntry("status", "initial");
        assertThatThrownBy(() -> exportedRetention.put("later", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsImmutableScheduledResultDataSnapshot() {
        UUID runId = UUID.randomUUID();
        ScheduledJob job = new ScheduledJob();
        job.setId(47L);
        AgentRuntimeResult result = new AgentRuntimeResult(
                "done",
                false,
                List.of(),
                List.of(Map.of("event", "agent_runtime_started")),
                null,
                java.util.List.of()
        );

        Map<String, Object> data = ScheduledAgentRuntimeResultData
                .from(job, runId, result, Map.of("scheduledCatchupPolicy", "skip_late_duplicate_tick"))
                .toMap();

        assertThatThrownBy(() -> data.put("unexpected", true))
                .isInstanceOf(UnsupportedOperationException.class);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> trace = (List<Map<String, Object>>) data.get("trace");
        assertThatThrownBy(() -> trace.add(Map.of("event", "unexpected")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> trace.get(0).put("event", "unexpected"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void nullRuntimeResultExportsStableIncompleteShape() {
        Map<String, Object> data = ScheduledAgentRuntimeResultData
                .from(null, null, null, null)
                .toMap();

        assertThat(data)
                .containsEntry("scheduledJobId", null)
                .containsEntry("runtimeRunId", null)
                .containsEntry("completed", false)
                .containsEntry("runtimeStatus", null)
                .containsEntry("observationCount", 0)
                .containsEntry("trace", List.of())
                .doesNotContainKey("observations");
    }

    @Test
    void preservesTypedNonSuccessRuntimeStatusWithPartialAnswer() {
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Частичный ответ",
                true,
                List.of(),
                List.of(),
                AgentRuntimeStatus.TIMEOUT,
                java.util.List.of()
        );

        Map<String, Object> data = ScheduledAgentRuntimeResultData
                .from(null, UUID.randomUUID(), result, Map.of())
                .toMap();

        assertThat(data)
                .containsEntry("completed", false)
                .containsEntry("runtimeStatus", "TIMEOUT");
    }
}
