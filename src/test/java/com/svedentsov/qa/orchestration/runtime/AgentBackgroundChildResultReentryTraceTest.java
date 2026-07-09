package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentBackgroundChildResultReentryTraceTest {

    @Test
    void payloadBuildsRussianContentAndFallbackSubtask() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.PENDING_APPROVAL,
                "Нужно подтверждение",
                Map.of()
        );

        AgentBackgroundChildResultReentryPayload payload = AgentBackgroundChildResultReentryPayload.from(null, observation);

        assertThat(payload.content()).isEqualTo("Фоновая дочерняя задача ожидает подтверждения: Нужно подтверждение");
        assertThat(payload.subtask()).isEqualTo("Фоновая делегированная дочерняя задача.");
    }

    @Test
    void tracePreservesChildTraceAndAddsTypedReentryEvent() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID asyncDelegationHandleId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("task", "Проверить сложный чек-лист"),
                "background"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Готово",
                Map.of("childTrace", List.of(Map.of("event", "agent_child_runtime_result")))
        );
        AgentBackgroundChildResultReentryPayload payload = AgentBackgroundChildResultReentryPayload.from(decision, observation);

        List<Map<String, Object>> trace = AgentBackgroundChildResultReentryTrace.from(
                decision,
                state(),
                parentExecutionId,
                childExecutionId,
                asyncDelegationHandleId,
                "read-only-checklist",
                observation,
                payload
        ).toTrace();

        assertThat(trace).extracting(item -> item.get("event"))
                .containsExactly("agent_child_runtime_result", AgentRuntimeTraceEvent.AGENT_BACKGROUND_CHILD_RESULT_REENTERED);
        Map<String, Object> details = details(trace);
        assertThat(details)
                .containsEntry("target", "read-only-checklist")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString())
                .containsEntry("asyncDelegationHandleId", asyncDelegationHandleId.toString())
                .containsEntry("parentTraceId", "trace-background-child")
                .containsEntry("status", "SUCCESS")
                .containsEntry("background", true);
        assertThat(details.get("contentLength")).isEqualTo(payload.content().length());
        assertThat(details.get("subtaskLength")).isEqualTo(payload.subtask().length());
    }

    @Test
    void traceDropsMalformedChildTraceItems() {
        Map<String, Object> validChildEvent = new LinkedHashMap<>();
        validChildEvent.put("event", "agent_child_runtime_result");
        Map<String, Object> withoutEvent = new LinkedHashMap<>();
        withoutEvent.put("message", "Нет имени события");
        Map<String, Object> blankEvent = new LinkedHashMap<>();
        blankEvent.put("event", " ");
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Готово",
                Map.of("childTrace", List.of("noise", withoutEvent, blankEvent, validChildEvent))
        );

        List<Map<String, Object>> trace = AgentBackgroundChildResultReentryTrace.from(
                null,
                state(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                observation,
                null
        ).toTrace();

        assertThat(trace).extracting(item -> item.get("event"))
                .containsExactly("agent_child_runtime_result", AgentRuntimeTraceEvent.AGENT_BACKGROUND_CHILD_RESULT_REENTERED);
    }

    @Test
    @SuppressWarnings("unchecked")
    void traceReturnsDeepImmutableSnapshotOfChildTraceItems() {
        Map<String, Object> childDetails = new LinkedHashMap<>();
        childDetails.put("status", "initial");
        Map<String, Object> childEvent = new LinkedHashMap<>();
        childEvent.put("event", "agent_child_runtime_result");
        childEvent.put("details", childDetails);
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Готово",
                Map.of("childTrace", List.of(childEvent))
        );

        List<Map<String, Object>> trace = AgentBackgroundChildResultReentryTrace.from(
                null,
                state(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                observation,
                null
        ).toTrace();
        childDetails.put("status", "mutated");
        childEvent.put("lateMutation", "ignored");

        Map<String, Object> copiedChildEvent = trace.getFirst();
        Map<String, Object> copiedDetails = (Map<String, Object>) copiedChildEvent.get("details");
        assertThat(copiedChildEvent)
                .containsEntry("event", "agent_child_runtime_result")
                .doesNotContainKey("lateMutation");
        assertThat(copiedDetails).containsEntry("status", "initial");
        assertThatThrownBy(() -> trace.add(Map.of("event", "mutation")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedChildEvent.put("event", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> copiedDetails.put("status", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsTargetBeforeExportingReentryTraceDetails() {
        String secret = "TOKEN_SECRET_BACKGROUND_REENTRY_TARGET_20260630";

        List<Map<String, Object>> trace = AgentBackgroundChildResultReentryTrace.from(
                null,
                state(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist token=" + secret,
                new AgentRuntimeObservation("subagent", AgentRuntimeObservation.Status.SUCCESS, "ok", Map.of()),
                null
        ).toTrace();

        assertThat(details(trace).get("target").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void detailsRecordUsesStableFallbacksAndSelfRedactsTarget() {
        String secret = "TOKEN_SECRET_BACKGROUND_REENTRY_DETAILS_20260701";

        Map<String, Object> details = new AgentBackgroundChildResultReentryTraceDetails(
                null,
                null,
                null,
                null,
                "read-only-checklist token=" + secret,
                null,
                null
        ).toMap();

        assertThat(details)
                .containsEntry("parentExecutionId", "")
                .containsEntry("childExecutionId", "")
                .containsEntry("asyncDelegationHandleId", "")
                .containsEntry("parentTraceId", "")
                .containsEntry("status", "")
                .containsEntry("summaryLength", 0)
                .containsEntry("contentLength", 0)
                .containsEntry("background", true)
                .containsEntry("subtaskLength", 0);
        assertThat(details.get("target").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    private AgentRuntimeState state() {
        UUID sessionId = UUID.randomUUID();
        return new AgentRuntimeState(
                new UniversalRequest(
                        "background child result",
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
                new AgentContext(sessionId, "trace-background-child", Map.of()),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> details(List<Map<String, Object>> trace) {
        return (Map<String, Object>) trace.getLast().get("details");
    }
}
