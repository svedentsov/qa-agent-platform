package com.svedentsov.qa.orchestration.journal;

import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/** Owner-scoped public replay plus an explicit trusted projector/recovery read boundary. */
@Service
public class TurnJournalQueryService {

    private final TurnJournalRepository repository;

    public TurnJournalQueryService(TurnJournalRepository repository) {
        this.repository = repository;
    }

    public Mono<Replay> replay(
            UUID journalId,
            String ownerUserId,
            long afterSequence,
            int limit
    ) {
        return replay(journalId, requireText(ownerUserId), afterSequence, limit, false);
    }

    /** Trusted internal boundary used by trajectory/SSE projection and recovery workers. */
    public Mono<Replay> replayTrusted(UUID journalId, long afterSequence, int limit) {
        return replay(journalId, null, afterSequence, limit, true);
    }

    /** Resolves an active Last-Event-ID or a retained cursor tombstone (state GONE / HTTP 410). */
    public Mono<Replay> resume(UUID eventId, String ownerUserId, int limit) {
        return resume(eventId, requireText(ownerUserId), limit, false);
    }

    /** Trusted internal Last-Event-ID lookup including INTERNAL events. */
    public Mono<Replay> resumeTrusted(UUID eventId, int limit) {
        return resume(eventId, null, limit, true);
    }

    private Mono<Replay> replay(
            UUID journalId,
            String ownerUserId,
            long afterSequence,
            int limit,
            boolean trusted
    ) {
        UUID id = Objects.requireNonNull(journalId, "journalId");
        validateCursor(afterSequence, limit);
        Mono<TurnJournalHead> active = trusted
                ? repository.findHead(id)
                : repository.findOwnedHead(id, ownerUserId);
        return active.flatMap(head -> repository.eventsAfter(id, afterSequence, limit, trusted)
                        .map(this::event)
                        .collectList()
                        .map(events -> active(head, events)))
                .switchIfEmpty(repository.findTombstone(id, trusted ? null : ownerUserId)
                        .map(this::gone));
    }

    private Mono<Replay> resume(
            UUID eventId,
            String ownerUserId,
            int limit,
            boolean trusted
    ) {
        UUID id = Objects.requireNonNull(eventId, "eventId");
        validateCursor(0, limit);
        String owner = trusted ? null : ownerUserId;
        Function<TurnJournalEventCursor, Mono<Replay>> replay = cursor ->
                replay(cursor.journalId(), owner, cursor.sequence(), limit, trusted);
        return repository.findEventCursor(id, owner)
                .flatMap(replay)
                .switchIfEmpty(repository.findEventTombstone(id, owner)
                        .flatMap(cursor -> repository.findTombstone(cursor.journalId(), owner))
                        .map(this::gone));
    }

    private Replay active(TurnJournalHead head, List<Event> events) {
        return new Replay(
                ReplayState.ACTIVE,
                head.journalId(), head.commandId(), head.sessionId(), head.branchId(), head.turnId(),
                head.taskId(), head.runtimeRunId(), head.assistantMessageId(),
                head.nextSequence() - 1, head.terminalOutcome(), events);
    }

    private Replay gone(TurnJournalTombstone tombstone) {
        return new Replay(
                ReplayState.GONE,
                tombstone.journalId(), tombstone.commandId(), tombstone.sessionId(),
                tombstone.branchId(), tombstone.turnId(), tombstone.taskId(),
                tombstone.runtimeRunId(), tombstone.assistantMessageId(),
                tombstone.lastSequence(), tombstone.terminalOutcome(), List.of());
    }

    private Event event(StoredTurnJournalEvent event) {
        return new Event(
                event.eventId(), event.sequence(), EventKind.valueOf(event.kind().name()), event.outcome(),
                Visibility.valueOf(event.visibility().name()), event.terminal(), event.payloadHash(), event.envelopeJson(),
                event.occurredAt());
    }

    private static void validateCursor(long afterSequence, int limit) {
        if (afterSequence < -1) {
            throw new IllegalArgumentException("afterSequence must be at least -1");
        }
        if (limit < 1 || limit > 1_000) {
            throw new IllegalArgumentException("limit must be between 1 and 1000");
        }
    }

    private static String requireText(String value) {
        String normalized = Objects.requireNonNull(value, "ownerUserId").trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("ownerUserId must not be blank");
        }
        return normalized;
    }

    public enum ReplayState {
        ACTIVE(200),
        GONE(410);

        private final int httpStatusHint;

        ReplayState(int httpStatusHint) {
            this.httpStatusHint = httpStatusHint;
        }

        public int httpStatusHint() {
            return httpStatusHint;
        }
    }

    public enum EventKind {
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

    public record Replay(
            ReplayState state,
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
            List<Event> events
    ) {
        public Replay {
            events = List.copyOf(events);
        }
    }

    public record Event(
            UUID eventId,
            long sequence,
            EventKind kind,
            TurnOutcome outcome,
            Visibility visibility,
            boolean terminal,
            String payloadHash,
            String envelopeJson,
            Instant occurredAt
    ) {
    }
}
