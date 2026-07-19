package com.svedentsov.qa.orchestration.journal;

import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TurnJournalAppendCommandBoundaryTest {

    @Test
    void validPublicAndTerminalFactsExposeExactTerminality() {
        assertThat(command(TurnJournalAppendCommand.Kind.TURN_ACCEPTED, null,
                null, null, null, null).terminal()).isFalse();
        assertThat(command(TurnJournalAppendCommand.Kind.TURN_TERMINAL, TurnOutcome.SUCCEEDED,
                null, null, null, null).terminal()).isTrue();
    }

    @Test
    void terminalFactRequiresTrueTerminalOutcome() {
        assertInvalid(TurnJournalAppendCommand.Kind.TURN_TERMINAL, null,
                null, null, null, null, "TURN_TERMINAL");
        assertInvalid(TurnJournalAppendCommand.Kind.TURN_TERMINAL, TurnOutcome.PENDING_APPROVAL,
                null, null, null, null, "TURN_TERMINAL");
    }

    @Test
    void nativeRunAndKindCoordinatesAreFailClosed() {
        UUID runId = UUID.randomUUID();
        assertInvalid(TurnJournalAppendCommand.Kind.TURN_ACCEPTED, null,
                runId, null, null, null, "runtimeRunId requires taskId");
        assertInvalid(TurnJournalAppendCommand.Kind.RUN_STARTED, null,
                null, UUID.randomUUID(), null, null, "RUN_STARTED");
        assertInvalid(TurnJournalAppendCommand.Kind.ASSISTANT_COMMITTED, null,
                null, null, null, null, "ASSISTANT_COMMITTED");
        assertInvalid(TurnJournalAppendCommand.Kind.TURN_ACCEPTED, null,
                null, null, UUID.randomUUID(), null, "native event correlation");
        assertInvalid(TurnJournalAppendCommand.Kind.TURN_ACCEPTED, null,
                null, null, null, UUID.randomUUID(), "native event correlation");
    }

    @Test
    void textFieldsAreTrimmedBoundedAndPayloadIsImmutable() {
        TurnJournalAppendCommand command = new TurnJournalAppendCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), null, null, null,
                " owner ", " key ", TurnJournalAppendCommand.Kind.TURN_ACCEPTED, null,
                null, null, TurnJournalAppendCommand.Visibility.PUBLIC,
                Map.of("value", 1), Instant.now());

        assertThat(command.ownerUserId()).isEqualTo("owner");
        assertThat(command.idempotencyKey()).isEqualTo("key");
        assertThatThrownBy(() -> command.payload().put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> new TurnJournalAppendCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), null, null, null,
                " ", "key", TurnJournalAppendCommand.Kind.TURN_ACCEPTED, null,
                null, null, TurnJournalAppendCommand.Visibility.PUBLIC, Map.of(), Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void assertInvalid(
            TurnJournalAppendCommand.Kind kind,
            TurnOutcome outcome,
            UUID runId,
            UUID taskId,
            UUID causation,
            UUID source,
            String message
    ) {
        assertThatThrownBy(() -> command(kind, outcome, runId, taskId, causation, source))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(message);
    }

    private TurnJournalAppendCommand command(
            TurnJournalAppendCommand.Kind kind,
            TurnOutcome outcome,
            UUID runId,
            UUID taskId,
            UUID causation,
            UUID source
    ) {
        return new TurnJournalAppendCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), taskId, runId, null,
                "owner", "key", kind, outcome, causation, source,
                TurnJournalAppendCommand.Visibility.PUBLIC, Map.of(), Instant.now());
    }
}
