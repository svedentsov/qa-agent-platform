package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.agent.AgentContext;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeApprovalExecutionDetailsTest {

    @Test
    void addsApprovalAndCheckpointDetailsToBaseObservationDetails() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_PIPELINE",
                AgentRuntimeObservation.Status.SUCCESS,
                "done",
                Map.of("result", "ok")
        );
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(UUID.randomUUID(), "trace-approval", Map.of(
                        "sideEffectCheckpoint", Map.of(
                                "checkpointId", "checkpoint-1",
                                "persistedBeforeMutation", "true",
                                "payloadRedacted", true,
                                "storage", "pending_approvals.context"
                        ),
                        "sideEffectCheckpointId", "fallback-checkpoint",
                        "sideEffectCheckpointSource", "fallback-source"
                )),
                null,
                List.of(),
                0
        );

        Map<String, Object> details = AgentRuntimeApprovalExecutionDetails
                .from(observation, "approval-123", state)
                .toMap();

        assertThat(details)
                .containsEntry("result", "ok")
                .containsEntry("approvalSatisfied", true)
                .containsEntry("approvalId", "approval-123")
                .containsEntry("sideEffectCheckpointPersisted", true)
                .containsEntry("sideEffectCheckpointBeforeMutation", true)
                .containsEntry("sideEffectCheckpointPayloadRedacted", true)
                .containsEntry("sideEffectCheckpointId", "checkpoint-1")
                .containsEntry("sideEffectCheckpointSource", "pending_approvals.context");
    }

    @Test
    void marksCheckpointAsNotPersistedWhenStateHasNoCheckpoint() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_PIPELINE",
                AgentRuntimeObservation.Status.SUCCESS,
                "done",
                Map.of("result", "ok")
        );

        Map<String, Object> details = AgentRuntimeApprovalExecutionDetails
                .from(observation, " ", null)
                .toMap();

        assertThat(details)
                .containsEntry("result", "ok")
                .containsEntry("approvalSatisfied", true)
                .containsEntry("sideEffectCheckpointPersisted", false)
                .doesNotContainKey("approvalId");
    }

    @Test
    void normalizesCheckpointMapKeysBeforeRenderingDetails() {
        Map<Object, Object> checkpoint = new LinkedHashMap<>();
        checkpoint.put(new StringBuilder("checkpointId"), "checkpoint-2");
        checkpoint.put("payloadRedacted", "true");
        checkpoint.put(null, "ignored");
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(UUID.randomUUID(), "trace-approval", Map.of("sideEffectCheckpoint", checkpoint)),
                null,
                List.of(),
                0
        );

        Map<String, Object> details = AgentRuntimeApprovalExecutionDetails
                .from(null, null, state)
                .toMap();

        assertThat(details)
                .containsEntry("approvalSatisfied", true)
                .containsEntry("sideEffectCheckpointPersisted", true)
                .containsEntry("sideEffectCheckpointPayloadRedacted", true)
                .containsEntry("sideEffectCheckpointId", "checkpoint-2")
                .doesNotContainKey(null);
    }

    @Test
    void redactsBaseDetailsApprovalIdAndCheckpointBeforeExportingDetails() {
        String secret = "TOKEN_SECRET_APPROVAL_EXECUTION_20260630";
        Map<String, Object> baseDetails = new LinkedHashMap<>();
        baseDetails.put("approvalSatisfied", false);
        baseDetails.put("answer", "answer token=" + secret);
        baseDetails.put("safeMetricCount", 2);
        Map<String, Object> checkpoint = Map.of(
                "checkpointId", "checkpoint token=" + secret,
                "persistedBeforeMutation", true,
                "payloadRedacted", true,
                "storage", "storage token=" + secret
        );

        Map<String, Object> details = new AgentRuntimeApprovalExecutionDetails(
                baseDetails,
                "approval token=" + secret,
                checkpoint,
                "context-checkpoint token=" + secret,
                "context-source token=" + secret
        ).toMap();

        assertThat(details.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details)
                .containsEntry("approvalSatisfied", true)
                .containsEntry("answer", AgentRuntimeRedactor.REDACTED)
                .containsEntry("safeMetricCount", 2)
                .containsEntry("sideEffectCheckpointPersisted", true)
                .containsEntry("sideEffectCheckpointBeforeMutation", true)
                .containsEntry("sideEffectCheckpointPayloadRedacted", true);
        assertThat(details.get("approvalId").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("sideEffectCheckpointId").toString()).contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("sideEffectCheckpointSource").toString()).contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void snapshotsNestedBaseDetailsAndExportsImmutableMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> baseDetails = new LinkedHashMap<>();
        baseDetails.put("nested", nested);

        AgentRuntimeApprovalExecutionDetails executionDetails = new AgentRuntimeApprovalExecutionDetails(
                baseDetails,
                "approval-123",
                Map.of(),
                null,
                null
        );
        nested.put("status", "mutated");

        Map<String, Object> details = executionDetails.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedNested = (Map<String, Object>) details.get("nested");
        assertThat(exportedNested).containsEntry("status", "initial");
        assertThatThrownBy(() -> details.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedNested.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
