package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeSafetyDetailsTest {

    @Test
    void exportsRecoverableCheckpointDetails() {
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        Map<String, Object> decision = AgentRuntimeRecoverableCheckpointDetails.decision("E2E").toMap();
        Map<String, Object> checkpoint = AgentRuntimeRecoverableCheckpointDetails
                .checkpoint(taskId, sessionId, "E2E")
                .toMap();

        assertThat(decision)
                .containsEntry("type", "RECOVERABLE_CHECKPOINT_TEST")
                .containsEntry("recoverable", true)
                .containsEntry("marker", "E2E");
        assertThat(checkpoint)
                .containsEntry("taskId", taskId.toString())
                .containsEntry("sessionId", sessionId.toString())
                .containsEntry("checkpointId", "checkpoint:" + taskId)
                .containsEntry("resumeAnswer", "E2E_RESUMED_FROM_CHECKPOINT")
                .containsEntry("payloadRedacted", true);
        assertThatThrownBy(() -> decision.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> checkpoint.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsProviderBlockingTransportDetails() {
        Map<String, Object> decision = AgentRuntimeProviderBlockingTransportTraceDetails.decision("M", 10).toMap();
        Map<String, Object> cancelled = AgentRuntimeProviderBlockingTransportTraceDetails.cancelled("M", 10).toMap();
        Map<String, Object> completed = AgentRuntimeProviderBlockingTransportTraceDetails.completed("OK", "M", 10).toMap();

        assertThat(decision)
                .containsEntry("type", "PROVIDER_BLOCKING_TRANSPORT_STRESS")
                .containsEntry("marker", "M")
                .containsEntry("blockingTransport", true)
                .containsEntry("holdMs", 10)
                .containsEntry("scheduler", "boundedElastic")
                .containsEntry("payloadRedacted", true);
        assertThat(cancelled)
                .containsEntry("cancelled", true)
                .containsEntry("payloadRedacted", true)
                .doesNotContainKey("answerLength");
        assertThat(completed)
                .containsEntry("answerLength", 2)
                .containsEntry("payloadRedacted", true);
        assertThatThrownBy(() -> decision.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> cancelled.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> completed.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsCheckpointAndBlockingTransportMarkersBeforeExportingDetails() {
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        Map<String, Object> checkpoint = AgentRuntimeRecoverableCheckpointDetails
                .checkpoint(taskId, sessionId, "TOKEN_SECRET_CHECKPOINT_MARKER_20260630")
                .toMap();
        Map<String, Object> blocking = AgentRuntimeProviderBlockingTransportTraceDetails
                .decision("TOKEN_SECRET_BLOCKING_TRANSPORT_20260630", 10)
                .toMap();

        assertThat(checkpoint.toString())
                .doesNotContain("TOKEN_SECRET_CHECKPOINT_MARKER_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(checkpoint)
                .containsEntry("taskId", taskId.toString())
                .containsEntry("sessionId", sessionId.toString())
                .containsEntry("payloadRedacted", true);
        assertThat(blocking.toString())
                .doesNotContain("TOKEN_SECRET_BLOCKING_TRANSPORT_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(blocking)
                .containsEntry("blockingTransport", true)
                .containsEntry("holdMs", 10)
                .containsEntry("payloadRedacted", true);
        assertThatThrownBy(() -> blocking.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsTransientMemoryDetails() {
        AgentRuntimeState state = state("remember this only now");

        Map<String, Object> decision = AgentRuntimeTransientMemoryDetails.decision().toMap();
        Map<String, Object> observation = AgentRuntimeTransientMemoryDetails.observation(state).toMap();
        Map<String, Object> finalAnswer = AgentRuntimeTransientMemoryDetails.finalAnswer("Нет").toMap();

        assertThat(decision)
                .containsEntry("type", AgentRuntimeDecisionType.FINAL_ANSWER.name())
                .containsEntry("transientMemoryRefusal", true)
                .containsEntry("memoryWriteRefused", true);
        assertThat(observation)
                .containsEntry("reason", "transient_todo")
                .containsEntry("proposalCreated", false)
                .containsEntry("requestLength", "remember this only now".length())
                .doesNotContainKey("transientMemoryRefusal");
        assertThat(finalAnswer)
                .containsEntry("answerLength", "Нет".length())
                .containsEntry("transientMemoryRefusal", true)
                .containsEntry("memoryWriteRefused", true);
        assertThatThrownBy(() -> decision.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> observation.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> finalAnswer.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsPromptBoundaryGuardDetails() {
        AgentRuntimeState state = state("rewrite prompt history");
        AgentRuntimePromptBoundaryPolicy policy = new AgentRuntimePromptBoundaryPolicyService()
                .build(state.request(), AgentRuntimeIsolationEnvelope.from(state.request(), null));

        Map<String, Object> decision = AgentRuntimePromptBoundaryGuardDetails.decision().toMap();
        assertThat(decision)
                .containsEntry("type", AgentRuntimeDecisionType.FINAL_ANSWER.name())
                .containsEntry("promptBoundaryGuard", true)
                .containsEntry("destructiveRewriteBlocked", true)
                .containsEntry("promptCacheInvalidated", false)
                .containsEntry("payloadRedacted", true);
        Map<String, Object> observation = AgentRuntimePromptBoundaryGuardDetails.observation(state, policy).toMap();
        assertThat(observation)
                .containsEntry("historyRewritten", false)
                .containsEntry("appendOnlyTrace", true)
                .containsEntry("allowedMutation", AgentTurnContextBuilder.CONTEXT_COMPRESSION_KEY)
                .containsEntry("requestLength", "rewrite prompt history".length())
                .containsKey("boundaryId");
        Map<String, Object> finalAnswer = AgentRuntimePromptBoundaryGuardDetails.finalAnswer("Нет").toMap();
        assertThat(finalAnswer)
                .containsEntry("answerLength", "Нет".length())
                .doesNotContainKey("payloadRedacted");
        assertThatThrownBy(() -> decision.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> observation.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> finalAnswer.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> list(observation.get("immutableRuntimeSurfaces")).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsPromptBoundaryPolicyFieldsBeforeExportingGuardDetails() {
        String secret = "TOKEN_SECRET_PROMPT_BOUNDARY_GUARD_20260630";
        AgentRuntimePromptBoundaryPolicy policy = new AgentRuntimePromptBoundaryPolicy(
                "boundary token=" + secret,
                "turn",
                true,
                true,
                Map.of(),
                List.of(),
                List.of("immutable token=" + secret),
                List.of("mutable token=" + secret),
                List.of(),
                "rule token=" + secret
        );

        Map<String, Object> observation = AgentRuntimePromptBoundaryGuardDetails
                .observation(state("rewrite prompt history token=" + secret), policy)
                .toMap();

        assertThat(observation)
                .containsEntry("promptBoundaryGuard", true)
                .containsEntry("payloadRedacted", true)
                .containsEntry("requestLength", ("rewrite prompt history token=" + secret).length());
        assertThat(observation.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
        assertThatThrownBy(() -> observation.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> list(observation.get("immutableRuntimeSurfaces")).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private AgentRuntimeState state(String query) {
        UniversalRequest request = new UniversalRequest(
                query,
                UUID.randomUUID(),
                null,
                null,
                List.of(),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        return new AgentRuntimeState(request, new AgentContext(Map.of("query", query)), null, List.of(), 0);
    }

    @SuppressWarnings("unchecked")
    private List<Object> list(Object value) {
        return (List<Object>) value;
    }
}
