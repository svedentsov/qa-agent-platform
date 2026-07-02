package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentBackgroundDelegationContextPayloadTest {

    @Test
    void attachesAsyncHandleMetadataToChildContextPayload() {
        UUID sessionId = UUID.randomUUID();
        UUID handleId = UUID.randomUUID();
        AgentContext context = new AgentContext(sessionId, "trace-background", Map.of(
                "existing", "value",
                AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, CapabilityProfile.AGENT.name()
        ));
        AgentAsyncDelegationRegistry.Entry entry = new AgentAsyncDelegationRegistry.Entry(
                handleId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "read-only-checklist",
                "Run background checklist",
                AgentAsyncDelegationRegistry.Status.RUNNING,
                Instant.now(),
                Instant.now(),
                Map.of(),
                "",
                ""
        );

        AgentContext updated = AgentBackgroundDelegationContextPayload.attachTo(context, entry);

        assertThat(updated).isNotSameAs(context);
        assertThat(updated.sessionId()).isEqualTo(sessionId);
        assertThat(updated.traceId()).isEqualTo("trace-background");
        assertThat(updated.payload())
                .containsEntry("existing", "value")
                .containsEntry("asyncDelegationHandleId", handleId.toString())
                .containsEntry("asyncDelegationStatus", AgentAsyncDelegationRegistry.Status.RUNNING.name())
                .containsEntry("background", true)
                .containsEntry("notificationPolicy", "append_late_result_to_parent_chat");
        assertThat(context.payload()).doesNotContainKeys("asyncDelegationHandleId", "asyncDelegationStatus");
    }

    @Test
    void leavesContextUnchangedWhenEntryIsMissing() {
        AgentContext context = new AgentContext(UUID.randomUUID(), "trace-background", Map.of("existing", "value"));

        AgentContext updated = AgentBackgroundDelegationContextPayload.attachTo(context, null);

        assertThat(updated).isSameAs(context);
    }

    @Test
    void snapshotsNestedBasePayloadAndExportsImmutableMap() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("status", "initial");
        Map<String, Object> basePayload = new LinkedHashMap<>();
        basePayload.put("knowledgeContext", nested);

        AgentBackgroundDelegationContextPayload payload = new AgentBackgroundDelegationContextPayload(
                basePayload,
                UUID.randomUUID(),
                AgentAsyncDelegationRegistry.Status.RUNNING
        );
        nested.put("status", "mutated");

        Map<String, Object> exported = payload.toMap();

        @SuppressWarnings("unchecked")
        Map<String, Object> exportedNested = (Map<String, Object>) exported.get("knowledgeContext");
        assertThat(exportedNested).containsEntry("status", "initial");
        assertThatThrownBy(() -> exported.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedNested.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
