package com.svedentsov.qa.assistant.contract;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssistantContractTest {

    @Test
    void commandAndEnvelopeTakeImmutableSnapshots() {
        UUID commandId = UUID.randomUUID();
        AssistantTurnCommand command = new AssistantTurnCommand(
                commandId, UUID.randomUUID(), null, "  verify release  ", null, null, "QA",
                List.of(UUID.randomUUID()), List.of(), Map.of("intent", "release-gate")
        );
        TurnEventEnvelope envelope = new TurnEventEnvelope(
                1, UUID.randomUUID(), 0, UUID.randomUUID(), command.sessionId(), commandId,
                "REAL", "content", Instant.now(), new AssistantEventPayload.Content("ready")
        );

        assertThat(command.text()).isEqualTo("verify release");
        assertThat(command.attachmentIds()).isUnmodifiable();
        assertThat(envelope.correlationId()).isEqualTo(commandId);
        assertThat(envelope.schemaVersion()).isEqualTo(TurnEventEnvelope.CURRENT_SCHEMA_VERSION);
    }

    @Test
    void unsupportedSchemaAndMissingIdentityFailClosed() {
        assertThatThrownBy(() -> new AssistantTurnCommand(
                null, null, null, "query", null, null, null, List.of(), List.of(), Map.of()
        )).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("commandId");

        assertThatThrownBy(() -> new TurnEventEnvelope(
                99, UUID.randomUUID(), 0, null, null, UUID.randomUUID(), "REAL", "content", Instant.now(),
                new AssistantEventPayload.Content("content")
        )).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("schemaVersion");
    }

    @Test
    void errorTaxonomyCarriesStableRetryability() {
        assertThat(new AssistantError(AssistantErrorCode.TIMEOUT, "Timed out.", "diag-1").retryable()).isTrue();
        assertThat(new AssistantError(AssistantErrorCode.INTEGRITY_FAILURE, "Invalid evidence.", "diag-2").retryable()).isFalse();
    }
}
