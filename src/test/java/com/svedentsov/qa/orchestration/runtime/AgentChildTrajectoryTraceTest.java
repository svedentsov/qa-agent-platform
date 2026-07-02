package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentChildTrajectoryTraceTest {

    @Test
    void exportsStartedAndResultEventsWithVerifiableHandleMetadata() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Дочерняя задача завершена",
                Map.of(
                        "trajectoryExecutionId", childExecutionId.toString(),
                        "artifactId", "artifact-1"
                )
        );

        List<Map<String, Object>> trace = AgentChildTrajectoryTrace.from(
                state(),
                parentExecutionId,
                childExecutionId,
                "read-only-checklist",
                observation,
                "Проверить чек-лист после изменения требований",
                2,
                true,
                List.of("trajectoryExecutionId", "artifactId")
        ).toTrace();

        assertThat(trace).hasSize(2);
        assertThat(trace).extracting(item -> item.get("event"))
                .containsExactly(
                        AgentRuntimeTraceEvent.AGENT_CHILD_RUNTIME_STARTED,
                        AgentRuntimeTraceEvent.AGENT_CHILD_RUNTIME_RESULT
                );
        Map<String, Object> startedDetails = details(trace.getFirst());
        assertThat(startedDetails)
                .containsEntry("target", "read-only-checklist")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString())
                .containsEntry("parentTraceId", "trace-child-trajectory")
                .containsEntry("subtaskLength", "Проверить чек-лист после изменения требований".length())
                .containsEntry("inputRefCount", 2)
                .containsEntry("syntheticChildTrajectory", true)
                .containsEntry("childRole", AgentDelegationPolicy.ROLE_LEAF)
                .containsEntry("childToolsetProfile", "read_only_child");

        Map<String, Object> resultDetails = details(trace.getLast());
        assertThat(resultDetails)
                .containsEntry("status", "SUCCESS")
                .containsEntry("summaryLength", "Дочерняя задача завершена".length())
                .containsEntry("hasVerifiableHandle", true)
                .containsEntry("verifiableHandleKeys", List.of("trajectoryExecutionId", "artifactId"));
        assertThat(resultDetails.get("detailKeys").toString())
                .contains("artifactId", "trajectoryExecutionId");
        assertThatThrownBy(() -> trace.getFirst().put("later", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> startedDetails.put("later", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsTargetBeforeExportingChildTrajectoryTrace() {
        String secret = "TOKEN_SECRET_CHILD_TRAJECTORY_TARGET_20260630";

        List<Map<String, Object>> trace = AgentChildTrajectoryTrace.from(
                state(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist token=" + secret,
                new AgentRuntimeObservation("subagent", AgentRuntimeObservation.Status.SUCCESS, "ok", Map.of()),
                "subtask",
                1,
                false,
                List.of()
        ).toTrace();

        assertThat(details(trace.getFirst()).get("target").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details(trace.getLast()).get("target").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void redactsDetailAndVerifiableHandleKeysBeforeExportingChildTrajectoryTrace() {
        String secret = "TOKEN_SECRET_CHILD_TRAJECTORY_KEYS_20260630";

        List<Map<String, Object>> trace = AgentChildTrajectoryTrace.from(
                state(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                new AgentRuntimeObservation(
                        "subagent",
                        AgentRuntimeObservation.Status.SUCCESS,
                        "ok",
                        Map.of(secret, "handle")
                ),
                "subtask",
                1,
                true,
                List.of(secret)
        ).toTrace();

        Map<String, Object> resultDetails = details(trace.getLast());
        assertThat(resultDetails.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(resultDetails.get("detailKeys").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(resultDetails.get("verifiableHandleKeys").toString()).contains(AgentRuntimeRedactor.REDACTED);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> details(Map<String, Object> event) {
        return (Map<String, Object>) event.get("details");
    }

    private AgentRuntimeState state() {
        UUID sessionId = UUID.randomUUID();
        return new AgentRuntimeState(
                new UniversalRequest(
                        "child trajectory",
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
                ),
                new AgentContext(sessionId, "trace-child-trajectory", Map.of()),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );
    }
}
