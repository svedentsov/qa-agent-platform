package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeApprovalPayloadBoundaryTest {

    @Test
    void emptyResumePayloadOmitsEveryOptionalSection() {
        Map<String, Object> payload = new AgentRuntimeApprovalResumePayload(
                null, null, null, null, null).toMap();

        assertThat(payload).isEmpty();
    }

    @Test
    void decisionWithLegacyNullTypeUsesSafeEmptyLabel() {
        AgentRuntimeDecision decision = mock(AgentRuntimeDecision.class);
        when(decision.type()).thenReturn(null);
        when(decision.arguments()).thenReturn(Map.of("key", "value"));

        Map<String, Object> payload = new AgentRuntimeApprovalResumePayload(
                null, decision, null, null, Map.of()).toMap();

        assertThat(payload)
                .containsEntry("decisionType", "")
                .containsEntry("target", "")
                .containsEntry("rationale", "")
                .containsEntry("arguments", Map.of("key", "value"));
    }

    @Test
    void stateWithNullRequestAndContextRemainsEmpty() {
        AgentRuntimeState state = new AgentRuntimeState(null, null, null, List.of(), 0);

        assertThat(new AgentRuntimeApprovalResumePayload(
                null, null, state, null, Map.of()).toMap()).isEmpty();
    }

    @Test
    void requestWithoutOptionalSessionAndModePersistsNormalizedTextOnly() {
        UniversalRequest request = new UniversalRequest(
                null, null, null, null, null, null, null,
                null, null, null, null, null, null, UUID.randomUUID());
        AgentRuntimeState state = new AgentRuntimeState(
                request, new AgentContext(Map.of()), null, List.of(), 0);

        Map<String, Object> payload = new AgentRuntimeApprovalResumePayload(
                null, null, state, UUID.randomUUID(), Map.of()).toMap();

        assertThat(payload)
                .containsEntry("query", "")
                .containsEntry("modelName", "")
                .containsKey("taskId")
                .doesNotContainKeys("sessionId", "mode", "traceId", "runtimeCorrelation", "runtimeContext");
    }

    @Test
    void resumedPayloadSupportsAbsentContextCheckpointAndApproval() {
        AgentRuntimeApprovalResumedContextPayload payload =
                AgentRuntimeApprovalResumedContextPayload.from(null, null);

        assertThat(payload.toMap())
                .containsEntry("approvalId", null)
                .containsEntry("approvedBy", null)
                .containsEntry("agentRuntimeApprovalResume", true)
                .doesNotContainKeys(
                        "sideEffectCheckpoint", "sideEffectCheckpointId",
                        "sideEffectCheckpointPersisted", "sideEffectCheckpointSource");

        PendingApproval approval = PendingApproval.builder()
                .id("approval-9")
                .approvedBy("reviewer-9")
                .build();
        assertThat(AgentRuntimeApprovalResumedContextPayload.withApprovalDecision(Map.of(), approval))
                .containsEntry("approvalId", "approval-9")
                .containsEntry("approvedBy", "reviewer-9");
        assertThat(AgentRuntimeApprovalResumedContextPayload.withApprovalDecision(Map.of(), null))
                .containsEntry("approvalId", null)
                .containsEntry("approvedBy", null);
    }

    @Test
    void effectiveRuntimeContextHandlesNullBlankAndNonStringDetails() {
        AgentRuntimeObservation nullDetails = mock(AgentRuntimeObservation.class);
        when(nullDetails.details()).thenReturn(null);
        when(nullDetails.capabilityName()).thenReturn(null);
        assertThat(new AgentRuntimeApprovalEffectiveRuntimeContext(Map.of(), nullDetails).toMap()).isEmpty();

        AgentRuntimeObservation blankCapability = mock(AgentRuntimeObservation.class);
        when(blankCapability.details()).thenReturn(Map.of(
                "parentExecutionId", 42,
                "target", "agent-target"
        ));
        when(blankCapability.capabilityName()).thenReturn(" ");
        assertThat(new AgentRuntimeApprovalEffectiveRuntimeContext(Map.of(), blankCapability).toMap())
                .containsEntry("parentExecutionId", 42)
                .containsEntry("subagentTarget", "agent-target")
                .doesNotContainKey("executionCapabilityName");
    }

    @Test
    void contextValueHelpersCoverNullLegacyAndTypedBoundaries() {
        AgentRuntimeDecision nullType = mock(AgentRuntimeDecision.class);
        when(nullType.type()).thenReturn(null);

        assertThat(AgentRuntimeApprovalContextValues.decisionType(null)).isEmpty();
        assertThat(AgentRuntimeApprovalContextValues.decisionType(nullType)).isEmpty();
        assertThat(AgentRuntimeApprovalContextValues.target(null)).isEmpty();
        assertThat(AgentRuntimeApprovalContextValues.runtimeContextValue(null, "key")).isNull();
        assertThat(AgentRuntimeApprovalContextValues.runtimeContextValue(
                new AgentRuntimeState(null, null, null, List.of(), 0), "key")).isNull();
        assertThat(AgentRuntimeApprovalContextValues.mapValue("not-a-map")).isEmpty();
        assertThat(AgentRuntimeApprovalContextValues.mapValue(Map.of("key", "value")))
                .containsEntry("key", "value");
    }
}
