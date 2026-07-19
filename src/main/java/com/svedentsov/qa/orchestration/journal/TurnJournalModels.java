package com.svedentsov.qa.orchestration.journal;

import com.svedentsov.qa.orchestration.runtime.TurnOutcome;

import java.time.Instant;
import java.util.UUID;

record TurnJournalHead(
        UUID journalId,
        UUID commandId,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID taskId,
        UUID runtimeRunId,
        UUID assistantMessageId,
        String ownerUserId,
        String status,
        long nextSequence,
        long fullyProjectedSequence,
        TurnOutcome terminalOutcome,
        long optimisticVersion
) {
}

record TurnJournalReservation(
        long sequence,
        long optimisticVersion,
        UUID taskId,
        UUID runtimeRunId,
        UUID assistantMessageId
) {
}

record StoredTurnJournalEvent(
        UUID eventId,
        UUID journalId,
        long sequence,
        String idempotencyKey,
        TurnJournalAppendCommand.Kind kind,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID taskId,
        UUID runtimeRunId,
        UUID assistantMessageId,
        TurnOutcome outcome,
        UUID causationNativeEventId,
        UUID sourceNativeEventId,
        TurnJournalAppendCommand.Visibility visibility,
        boolean terminal,
        String envelopeJson,
        String payloadHash,
        Instant occurredAt
) {
}

record TurnJournalTombstone(
        UUID journalId,
        UUID commandId,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID taskId,
        UUID runtimeRunId,
        UUID assistantMessageId,
        long lastSequence,
        TurnOutcome terminalOutcome,
        Instant retainedAt,
        Instant expiresAt
) {
}

record TurnJournalEventCursor(UUID journalId, long sequence) {
}

final class TurnJournalConflictException extends IllegalStateException {
    TurnJournalConflictException(String message) {
        super(message);
    }

    TurnJournalConflictException(String message, Throwable cause) {
        super(message, cause);
    }
}

final class TurnJournalCasConflictException extends IllegalStateException {
    TurnJournalCasConflictException() {
        super("turn journal optimistic CAS lost");
    }
}
