package com.svedentsov.qa.orchestration.journal;

import com.svedentsov.qa.orchestration.runtime.TurnOutcome;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** One immutable, idempotent fact to append to an exact accepted-turn journal. */
record TurnJournalAppendCommand(
        UUID journalId,
        UUID eventId,
        UUID commandId,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID taskId,
        UUID runtimeRunId,
        UUID assistantMessageId,
        String ownerUserId,
        String idempotencyKey,
        Kind kind,
        TurnOutcome outcome,
        UUID causationNativeEventId,
        UUID sourceNativeEventId,
        Visibility visibility,
        Map<String, Object> payload,
        Instant occurredAt
) {
    TurnJournalAppendCommand {
        journalId = Objects.requireNonNull(journalId, "journalId");
        eventId = Objects.requireNonNull(eventId, "eventId");
        commandId = Objects.requireNonNull(commandId, "commandId");
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        branchId = Objects.requireNonNull(branchId, "branchId");
        turnId = Objects.requireNonNull(turnId, "turnId");
        ownerUserId = requireText(ownerUserId, "ownerUserId", 255);
        idempotencyKey = requireText(idempotencyKey, "idempotencyKey", 160);
        kind = Objects.requireNonNull(kind, "kind");
        visibility = Objects.requireNonNull(visibility, "visibility");
        payload = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(payload, "payload")));
        occurredAt = Objects.requireNonNull(occurredAt, "occurredAt")
                .truncatedTo(ChronoUnit.MICROS);
        if (kind == Kind.TURN_TERMINAL && (outcome == null || !outcome.terminal())) {
            throw new IllegalArgumentException("TURN_TERMINAL requires one true terminal outcome");
        }
        if (runtimeRunId != null && taskId == null) {
            throw new IllegalArgumentException("runtimeRunId requires taskId");
        }
        if (kind == Kind.RUN_STARTED && runtimeRunId == null) {
            throw new IllegalArgumentException("RUN_STARTED requires runtimeRunId");
        }
        if (kind == Kind.ASSISTANT_COMMITTED && assistantMessageId == null) {
            throw new IllegalArgumentException("ASSISTANT_COMMITTED requires assistantMessageId");
        }
        if ((causationNativeEventId != null || sourceNativeEventId != null) && runtimeRunId == null) {
            throw new IllegalArgumentException("native event correlation requires runtimeRunId");
        }
    }

    public boolean terminal() {
        return kind == Kind.TURN_TERMINAL;
    }

    private static String requireText(String value, String name, int maxLength) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(name + " must contain 1.." + maxLength + " characters");
        }
        return normalized;
    }

    public enum Kind {
        TURN_ACCEPTED,
        RUN_STARTED,
        CHECKPOINT_COMMITTED,
        RECOVERY_ACTION_REQUIRED,
        ASSISTANT_COMMITTED,
        TURN_TERMINAL
    }

    public enum Visibility {
        PUBLIC,
        INTERNAL
    }
}
