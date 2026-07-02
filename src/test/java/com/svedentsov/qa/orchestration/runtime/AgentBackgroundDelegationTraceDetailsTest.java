package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentBackgroundDelegationTraceDetailsTest {

    @Test
    void capacityTraceUsesEmptyChildExecutionIdWhenMissing() {
        UUID parentExecutionId = UUID.randomUUID();

        Map<String, Object> details = new AgentBackgroundDelegationCapacityTraceDetails(
                "read-only-checklist",
                parentExecutionId,
                null,
                new AgentAsyncDelegationRegistry.Registration(false, null, "BACKGROUND_CAPACITY_EXCEEDED")
        ).toMap();

        assertThat(details)
                .containsEntry("target", "read-only-checklist")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", "");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void startedTraceUsesEmptyChildExecutionIdWhenMissing() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID handleId = UUID.randomUUID();
        AgentAsyncDelegationRegistry.Entry entry = new AgentAsyncDelegationRegistry.Entry(
                handleId,
                parentExecutionId,
                null,
                "read-only-checklist",
                "Проверить фоновой дочерний запуск",
                AgentAsyncDelegationRegistry.Status.RUNNING,
                Instant.now(),
                Instant.now(),
                Map.of(),
                "",
                ""
        );
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(UUID.randomUUID(), "trace-background", Map.of()),
                null,
                java.util.List.of(),
                0
        );

        Map<String, Object> details = new AgentBackgroundDelegationStartedTraceDetails(
                state,
                "read-only-checklist",
                parentExecutionId,
                null,
                new AgentAsyncDelegationRegistry.Registration(true, entry, ""),
                false,
                null
        ).toMap();

        assertThat(details)
                .containsEntry("target", "read-only-checklist")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", "")
                .containsEntry("parentTraceId", "trace-background");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsTargetInCapacityAndStartedTraceDetails() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID handleId = UUID.randomUUID();
        String secret = "TOKEN_SECRET_BACKGROUND_TRACE_TARGET_20260630";
        String target = "read-only-checklist token=" + secret;
        AgentAsyncDelegationRegistry.Entry entry = new AgentAsyncDelegationRegistry.Entry(
                handleId,
                parentExecutionId,
                null,
                target,
                "background child",
                AgentAsyncDelegationRegistry.Status.RUNNING,
                Instant.now(),
                Instant.now(),
                Map.of(),
                "",
                ""
        );

        Map<String, Object> capacityDetails = new AgentBackgroundDelegationCapacityTraceDetails(
                target,
                parentExecutionId,
                null,
                new AgentAsyncDelegationRegistry.Registration(false, null, "BACKGROUND_CAPACITY_EXCEEDED")
        ).toMap();
        Map<String, Object> startedDetails = new AgentBackgroundDelegationStartedTraceDetails(
                new AgentRuntimeState(null, new AgentContext(UUID.randomUUID(), "trace", Map.of()), null, java.util.List.of(), 0),
                target,
                parentExecutionId,
                null,
                new AgentAsyncDelegationRegistry.Registration(true, entry, ""),
                false,
                null
        ).toMap();

        assertThat(capacityDetails.get("target").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(startedDetails.get("target").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void redactsApprovalAndTraceMetadataBeforeExportingBackgroundDetails() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID handleId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        String secret = "TOKEN_SECRET_BACKGROUND_TRACE_METADATA_20260630";
        AgentAsyncDelegationRegistry.Entry entry = new AgentAsyncDelegationRegistry.Entry(
                handleId,
                parentExecutionId,
                null,
                "read-only-checklist",
                "background child",
                AgentAsyncDelegationRegistry.Status.RUNNING,
                Instant.now(),
                Instant.now(),
                Map.of(),
                "",
                ""
        );
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(sessionId, "trace token=" + secret, Map.of()),
                null,
                java.util.List.of(),
                0
        );

        Map<String, Object> metadata = new AgentBackgroundDelegationMetadataDetails(
                1,
                true,
                2,
                3,
                sessionId,
                "approval token=" + secret
        ).toMap();
        Map<String, Object> startedDetails = new AgentBackgroundDelegationStartedTraceDetails(
                state,
                "read-only-checklist",
                parentExecutionId,
                null,
                new AgentAsyncDelegationRegistry.Registration(true, entry, ""),
                true,
                "approval token=" + secret
        ).toMap();
        Map<String, Object> capacityDetails = new AgentBackgroundDelegationCapacityTraceDetails(
                "read-only-checklist",
                parentExecutionId,
                null,
                new AgentAsyncDelegationRegistry.Registration(false, null, "capacity token=" + secret)
        ).toMap();

        assertThat(metadata.get("sessionId")).isEqualTo(sessionId.toString());
        assertThat(metadata.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThatThrownBy(() -> metadata.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(startedDetails.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(capacityDetails.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void startedTraceHandlesMissingRegistrationEntry() {
        Map<String, Object> details = new AgentBackgroundDelegationStartedTraceDetails(
                null,
                "read-only-checklist",
                null,
                null,
                null,
                false,
                null
        ).toMap();

        assertThat(details)
                .containsEntry("asyncDelegationHandleId", "")
                .containsEntry("asyncDelegationStatus", "")
                .containsEntry("capacityDecision", "ACCEPTED");
    }
}
