package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentTaskBoardResultReentryTraceTest {

    @Test
    void appendsTaskBoardReentryEventWithContextReferenceSummary() {
        AgentTask task = task();
        AgentContextReferences references = new AgentContextReferences(List.of(), 2, false, "hash-123");

        List<Map<String, Object>> trace = AgentTaskBoardResultReentryTrace.from(
                List.of(Map.of("event", "agent_runtime_final_answer")),
                task,
                "worker-1",
                payloadWithStatus("FAILED"),
                references
        ).toTrace();

        assertThat(trace).extracting(item -> item.get("event"))
                .containsExactly("agent_runtime_final_answer", AgentRuntimeTraceEvent.AGENT_TASK_BOARD_RESULT_REENTERED);
        Map<?, ?> details = details(trace.getLast());
        assertThat(details.get("taskId")).isEqualTo(task.getId().toString());
        assertThat(details.get("boardId")).isEqualTo(task.getBoardId().toString());
        assertThat(details.get("workerId")).isEqualTo("worker-1");
        assertThat(details.get("status")).isEqualTo("FAILED");
        assertThat(details.get("immutable")).isEqualTo(true);
        assertThat(details.get("contextReferenceSetHash")).isEqualTo("hash-123");
        assertThat(details.get("contextReferenceCount")).isEqualTo(2);
        assertThat(details.get("contextReferencesRawContentIncluded")).isEqualTo(false);
        assertThat(details.get("agentContextReferences")).isInstanceOf(Map.class);
    }

    @Test
    void normalizesNullableTypedResultPayloadStatus() {
        List<Map<String, Object>> trace = AgentTaskBoardResultReentryTrace.from(
                List.of(),
                task(),
                "worker-1",
                payloadWithStatus(null),
                AgentContextReferences.empty()
        ).toTrace();

        assertThat(details(trace.getLast()).get("status")).isEqualTo("SUCCEEDED");
    }

    @Test
    void normalizesBlankTypedResultPayloadStatus() {
        List<Map<String, Object>> trace = AgentTaskBoardResultReentryTrace.from(
                List.of(),
                task(),
                "worker-1",
                payloadWithStatus(" "),
                AgentContextReferences.empty()
        ).toTrace();

        assertThat(details(trace.getLast()).get("status")).isEqualTo("SUCCEEDED");
    }

    @Test
    void defaultsMissingTypedResultPayloadStatusToSucceeded() {
        List<Map<String, Object>> trace = AgentTaskBoardResultReentryTrace.from(
                List.of(),
                task(),
                "worker-1",
                null,
                AgentContextReferences.empty()
        ).toTrace();

        assertThat(details(trace.getLast()).get("status")).isEqualTo("SUCCEEDED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void toTraceReturnsDeepImmutableSnapshotOfExistingTrace() {
        Map<String, Object> startedDetails = new java.util.LinkedHashMap<>();
        startedDetails.put("status", "initial");
        Map<String, Object> startedEvent = new java.util.LinkedHashMap<>();
        startedEvent.put("event", "agent_runtime_started");
        startedEvent.put("details", startedDetails);

        List<Map<String, Object>> trace = AgentTaskBoardResultReentryTrace.from(
                List.of(startedEvent),
                task(),
                "worker-1",
                payloadWithStatus("SUCCEEDED"),
                AgentContextReferences.empty()
        ).toTrace();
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
    void detailsRecordUsesStableFallbacksAndSelfRedactsWorkerId() {
        String secret = "TOKEN_SECRET_TASK_BOARD_REENTRY_DETAILS_20260701";

        Map<String, Object> details = new AgentTaskBoardResultReentryTraceDetails(
                null,
                "worker token=" + secret,
                null,
                null
        ).toMap();

        assertThat(details)
                .containsEntry("taskId", null)
                .containsEntry("boardId", null)
                .containsEntry("status", "SUCCEEDED")
                .containsEntry("immutable", true)
                .containsEntry("contextReferenceSetHash", "")
                .containsEntry("contextReferenceCount", 0)
                .containsEntry("contextReferencesRawContentIncluded", false);
        assertThat(details.get("agentContextReferences")).isInstanceOf(Map.class);
        assertThat(details.get("workerId").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    private Map<?, ?> details(Map<String, Object> event) {
        assertThat(event.get("details")).isInstanceOf(Map.class);
        return (Map<?, ?>) event.get("details");
    }

    private AgentTask task() {
        AgentTask task = new AgentTask();
        task.setId(UUID.randomUUID());
        task.setBoardId(UUID.randomUUID());
        task.setAssignedAgent("root-cause-analyzer");
        task.setCapabilityProfile("AGENT");
        task.setStatus(AgentTaskStatus.CLAIMED);
        task.setTraceId("trace-task-board");
        task.setFailureCount(0);
        task.setCreatedAt(Instant.now());
        task.setUpdatedAt(Instant.now());
        return task;
    }

    private AgentTaskExecutionResultPayload payloadWithStatus(String status) {
        return new AgentTaskExecutionResultPayload(
                null,
                null,
                null,
                null,
                status,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }
}
