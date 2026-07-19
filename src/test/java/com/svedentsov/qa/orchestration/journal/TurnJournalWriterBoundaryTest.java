package com.svedentsov.qa.orchestration.journal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class TurnJournalWriterBoundaryTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final TurnJournalWriter writer = new TurnJournalWriter(
        mock(TurnJournalRepository.class), mock(TransactionalOperator.class), objectMapper);

    @Test
    void exactRetryRequiresEveryImmutableCoordinateAndPayload() throws Exception {
        TurnJournalAppendCommand command = command(TurnJournalAppendCommand.Kind.ASSISTANT_COMMITTED);
        StoredTurnJournalEvent stored = stored(command, false,
            objectMapper.writeValueAsString(Map.of("payload", command.payload())));
        assertThat(invokeMono("exactRetry", stored, command).block()).isEqualTo(stored);

        for (Mutation mutation : Mutation.values()) {
            TurnJournalAppendCommand changed = copy(command, mutation);
            assertThatThrownBy(() -> invokeMono("exactRetry", stored, changed).block())
                .isInstanceOf(TurnJournalConflictException.class)
                .hasMessageContaining("idempotency key");
        }
        StoredTurnJournalEvent wrongTerminal = stored(command, true, stored.envelopeJson());
        assertThatThrownBy(() -> invokeMono("exactRetry", wrongTerminal, command).block())
            .isInstanceOf(TurnJournalConflictException.class);
        StoredTurnJournalEvent malformed = stored(command, false, "{");
        assertThatThrownBy(() -> invokeMono("exactRetry", malformed, command).block())
            .isInstanceOf(TurnJournalConflictException.class)
            .hasMessageContaining("cannot prove");
    }

    @Test
    void headAndNextEventValidationRejectEveryShortCircuitBoundary() {
        TurnJournalAppendCommand command = command(TurnJournalAppendCommand.Kind.ASSISTANT_COMMITTED);
        TurnJournalHead head = head(command, "ACTIVE", 1,
            command.taskId(), command.runtimeRunId(), command.assistantMessageId());
        invoke("validateHead", head, command);
        invoke("validateNextEvent", head, command);

        for (TurnJournalHead mismatch : Arrays.asList(
            new TurnJournalHead(head.journalId(), UUID.randomUUID(), head.sessionId(), head.branchId(),
                head.turnId(), head.taskId(), head.runtimeRunId(), head.assistantMessageId(),
                head.ownerUserId(), head.status(), head.nextSequence(), 0, null, 1),
            new TurnJournalHead(head.journalId(), head.commandId(), UUID.randomUUID(), head.branchId(),
                head.turnId(), head.taskId(), head.runtimeRunId(), head.assistantMessageId(),
                head.ownerUserId(), head.status(), head.nextSequence(), 0, null, 1),
            new TurnJournalHead(head.journalId(), head.commandId(), head.sessionId(), UUID.randomUUID(),
                head.turnId(), head.taskId(), head.runtimeRunId(), head.assistantMessageId(),
                head.ownerUserId(), head.status(), head.nextSequence(), 0, null, 1),
            new TurnJournalHead(head.journalId(), head.commandId(), head.sessionId(), head.branchId(),
                UUID.randomUUID(), head.taskId(), head.runtimeRunId(), head.assistantMessageId(),
                head.ownerUserId(), head.status(), head.nextSequence(), 0, null, 1),
            new TurnJournalHead(head.journalId(), head.commandId(), head.sessionId(), head.branchId(),
                head.turnId(), head.taskId(), head.runtimeRunId(), head.assistantMessageId(),
                "different-owner", head.status(), head.nextSequence(), 0, null, 1))) {
            assertThatThrownBy(() -> invoke("validateHead", mismatch, command))
                .isInstanceOf(TurnJournalConflictException.class);
        }

        invoke("requireStableCorrelation", "taskId", null, command.taskId());
        invoke("requireStableCorrelation", "taskId", command.taskId(), command.taskId());
        assertThatThrownBy(() -> invoke(
            "requireStableCorrelation", "taskId", UUID.randomUUID(), command.taskId()))
            .isInstanceOf(TurnJournalConflictException.class);

        assertNextRejected(head(command, "TERMINAL", 1,
            command.taskId(), command.runtimeRunId(), command.assistantMessageId()), command);
        assertNextRejected(head(command, "ACTIVE", 0,
            command.taskId(), command.runtimeRunId(), command.assistantMessageId()), command);
        TurnJournalAppendCommand accepted = command(TurnJournalAppendCommand.Kind.TURN_ACCEPTED);
        assertNextRejected(head(accepted, "ACTIVE", 1, null, null, null), accepted);
        assertNextRejected(head(command, "ACTIVE", 1,
            UUID.randomUUID(), command.runtimeRunId(), command.assistantMessageId()), command);
        assertNextRejected(head(command, "ACTIVE", 1,
            command.taskId(), UUID.randomUUID(), command.assistantMessageId()), command);

        TurnJournalAppendCommand terminal = command(TurnJournalAppendCommand.Kind.TURN_TERMINAL);
        assertNextRejected(head(terminal, "ACTIVE", 2,
            terminal.taskId(), terminal.runtimeRunId(), UUID.randomUUID()), terminal);
    }

    private void assertNextRejected(TurnJournalHead head, TurnJournalAppendCommand command) {
        assertThatThrownBy(() -> invoke("validateNextEvent", head, command))
            .isInstanceOf(TurnJournalConflictException.class);
    }

    private TurnJournalAppendCommand command(TurnJournalAppendCommand.Kind kind) {
        UUID taskId = kind == TurnJournalAppendCommand.Kind.TURN_ACCEPTED ? null : UUID.randomUUID();
        UUID runId = taskId == null ? null : UUID.randomUUID();
        UUID assistantId = kind == TurnJournalAppendCommand.Kind.ASSISTANT_COMMITTED
            || kind == TurnJournalAppendCommand.Kind.TURN_TERMINAL ? UUID.randomUUID() : null;
        return new TurnJournalAppendCommand(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), UUID.randomUUID(), taskId, runId, assistantId,
            "owner", "key", kind,
            kind == TurnJournalAppendCommand.Kind.TURN_TERMINAL ? TurnOutcome.SUCCEEDED : TurnOutcome.SUCCEEDED,
            runId == null ? null : UUID.randomUUID(), runId == null ? null : UUID.randomUUID(),
            TurnJournalAppendCommand.Visibility.INTERNAL, Map.of("value", 1),
            Instant.parse("2026-07-14T12:00:00Z"));
    }

    private TurnJournalAppendCommand copy(TurnJournalAppendCommand value, Mutation mutation) {
        return new TurnJournalAppendCommand(
            mutation == Mutation.JOURNAL ? UUID.randomUUID() : value.journalId(),
            mutation == Mutation.EVENT ? UUID.randomUUID() : value.eventId(),
            value.commandId(),
            mutation == Mutation.SESSION ? UUID.randomUUID() : value.sessionId(),
            mutation == Mutation.BRANCH ? UUID.randomUUID() : value.branchId(),
            mutation == Mutation.TURN ? UUID.randomUUID() : value.turnId(),
            mutation == Mutation.TASK ? UUID.randomUUID() : value.taskId(),
            mutation == Mutation.RUN ? UUID.randomUUID() : value.runtimeRunId(),
            mutation == Mutation.ASSISTANT ? UUID.randomUUID() : value.assistantMessageId(),
            value.ownerUserId(),
            mutation == Mutation.KEY ? "different-key" : value.idempotencyKey(),
            mutation == Mutation.KIND ? TurnJournalAppendCommand.Kind.CHECKPOINT_COMMITTED : value.kind(),
            mutation == Mutation.OUTCOME ? TurnOutcome.FAILED : value.outcome(),
            mutation == Mutation.CAUSATION ? UUID.randomUUID() : value.causationNativeEventId(),
            mutation == Mutation.SOURCE ? UUID.randomUUID() : value.sourceNativeEventId(),
            mutation == Mutation.VISIBILITY ? TurnJournalAppendCommand.Visibility.PUBLIC : value.visibility(),
            mutation == Mutation.PAYLOAD ? Map.of("value", 2) : value.payload(),
            value.occurredAt());
    }

    private static StoredTurnJournalEvent stored(
        TurnJournalAppendCommand command,
        boolean terminal,
        String envelopeJson
    ) {
        return new StoredTurnJournalEvent(
            command.eventId(), command.journalId(), 1, command.idempotencyKey(), command.kind(),
            command.sessionId(), command.branchId(), command.turnId(), command.taskId(),
            command.runtimeRunId(), command.assistantMessageId(), command.outcome(),
            command.causationNativeEventId(), command.sourceNativeEventId(), command.visibility(),
            terminal, envelopeJson, "a".repeat(64), command.occurredAt());
    }

    private static TurnJournalHead head(
        TurnJournalAppendCommand command,
        String status,
        long nextSequence,
        UUID taskId,
        UUID runId,
        UUID assistantId
    ) {
        return new TurnJournalHead(
            command.journalId(), command.commandId(), command.sessionId(), command.branchId(),
            command.turnId(), taskId, runId, assistantId, command.ownerUserId(), status,
            nextSequence, 0, null, 1);
    }

    @SuppressWarnings("unchecked")
    private Mono<StoredTurnJournalEvent> invokeMono(String method, Object... arguments) {
        return (Mono<StoredTurnJournalEvent>) ReflectionTestUtils.invokeMethod(writer, method, arguments);
    }

    private Object invoke(String method, Object... arguments) {
        return ReflectionTestUtils.invokeMethod(writer, method, arguments);
    }

    private enum Mutation {
        EVENT, JOURNAL, KEY, KIND, SESSION, BRANCH, TURN, TASK, RUN, ASSISTANT,
        OUTCOME, CAUSATION, SOURCE, VISIBILITY, PAYLOAD
    }
}
