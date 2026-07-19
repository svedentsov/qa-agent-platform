package com.svedentsov.qa.orchestration.journal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.util.Objects;
import java.util.UUID;

/** Sole atomic CAS append path for canonical turn lifecycle facts. */
@Service
class TurnJournalWriter {

    private static final int MAX_CAS_RETRIES = 256;

    private final TurnJournalRepository repository;
    private final TransactionalOperator transactionalOperator;
    private final ObjectMapper objectMapper;

    TurnJournalWriter(
            TurnJournalRepository repository,
            TransactionalOperator transactionalOperator,
            ObjectMapper objectMapper
    ) {
        this.repository = repository;
        this.transactionalOperator = transactionalOperator;
        this.objectMapper = objectMapper;
    }

    public Mono<AppendResult> append(TurnJournalAppendCommand command) {
        TurnJournalAppendCommand requested = Objects.requireNonNull(command, "command");
        Mono<StoredTurnJournalEvent> write = Mono.defer(() -> appendAttempt(requested)
                        .as(transactionalOperator::transactional))
                .retryWhen(Retry.max(MAX_CAS_RETRIES)
                        .filter(TurnJournalCasConflictException.class::isInstance))
                .onErrorResume(DataIntegrityViolationException.class,
                        error -> resolveConcurrentRetry(requested, error));
        return repository.findTombstone(requested.journalId(), requested.ownerUserId())
                .flatMap(tombstone -> Mono.<AppendResult>error(new TurnJournalConflictException(
                        "turn journal cursor is gone and cannot accept another event")))
                .switchIfEmpty(write.map(this::result));
    }

    private Mono<StoredTurnJournalEvent> appendAttempt(TurnJournalAppendCommand command) {
        return repository.ensureHead(command)
                .then(repository.findHead(command.journalId()))
                .switchIfEmpty(Mono.error(new TurnJournalConflictException(
                        "journal identity, command or coordinates are already bound elsewhere")))
                .flatMap(head -> {
                    validateHead(head, command);
                    return repository.findByIdempotency(command.journalId(), command.idempotencyKey())
                            .flatMap(existing -> exactRetry(existing, command))
                            .switchIfEmpty(Mono.defer(() -> {
                                validateNextEvent(head, command);
                                return repository.reserve(command, head.optimisticVersion())
                                        .flatMap(reservation -> serialize(command, reservation.sequence())
                                                .flatMap(envelope -> repository.insert(
                                                        command, reservation, envelope)));
                            }));
                });
    }

    private Mono<StoredTurnJournalEvent> resolveConcurrentRetry(
            TurnJournalAppendCommand command,
            DataIntegrityViolationException error
    ) {
        return repository.findByIdempotency(command.journalId(), command.idempotencyKey())
                .flatMap(existing -> exactRetry(existing, command))
                .switchIfEmpty(Mono.error(new TurnJournalConflictException(
                        "journal event identity conflicts with a different append", error)));
    }

    private Mono<StoredTurnJournalEvent> exactRetry(
            StoredTurnJournalEvent existing,
            TurnJournalAppendCommand command
    ) {
        try {
            JsonNode envelope = objectMapper.readTree(existing.envelopeJson());
            JsonNode expectedPayload = objectMapper.valueToTree(command.payload());
            boolean exact = existing.eventId().equals(command.eventId())
                    && existing.journalId().equals(command.journalId())
                    && existing.idempotencyKey().equals(command.idempotencyKey())
                    && existing.kind() == command.kind()
                    && existing.sessionId().equals(command.sessionId())
                    && existing.branchId().equals(command.branchId())
                    && existing.turnId().equals(command.turnId())
                    && Objects.equals(existing.taskId(), command.taskId())
                    && Objects.equals(existing.runtimeRunId(), command.runtimeRunId())
                    && Objects.equals(existing.assistantMessageId(), command.assistantMessageId())
                    && existing.outcome() == command.outcome()
                    && Objects.equals(existing.causationNativeEventId(), command.causationNativeEventId())
                    && Objects.equals(existing.sourceNativeEventId(), command.sourceNativeEventId())
                    && existing.visibility() == command.visibility()
                    && existing.terminal() == command.terminal()
                    && expectedPayload.equals(envelope.path("payload"));
            if (!exact) {
                return Mono.error(new TurnJournalConflictException(
                        "idempotency key is already bound to a different canonical event"));
            }
            return Mono.just(existing);
        } catch (Exception error) {
            if (error instanceof TurnJournalConflictException conflict) {
                return Mono.error(conflict);
            }
            return Mono.error(new TurnJournalConflictException(
                    "stored journal envelope cannot prove an exact retry", error));
        }
    }

    private void validateHead(TurnJournalHead head, TurnJournalAppendCommand command) {
        if (!head.commandId().equals(command.commandId())
                || !head.sessionId().equals(command.sessionId())
                || !head.branchId().equals(command.branchId())
                || !head.turnId().equals(command.turnId())
                || !head.ownerUserId().equals(command.ownerUserId())) {
            throw new TurnJournalConflictException(
                    "journal head does not match exact command, owner or turn coordinates");
        }
    }

    private void validateNextEvent(TurnJournalHead head, TurnJournalAppendCommand command) {
        requireStableCorrelation("taskId", head.taskId(), command.taskId());
        requireStableCorrelation("runtimeRunId", head.runtimeRunId(), command.runtimeRunId());
        if (command.terminal()) {
            requireStableCorrelation(
                    "assistantMessageId", head.assistantMessageId(), command.assistantMessageId());
        }
        if ("TERMINAL".equals(head.status())) {
            throw new TurnJournalConflictException("turn journal already has its true terminal event");
        }
        if ((head.nextSequence() == 0) != (command.kind() == TurnJournalAppendCommand.Kind.TURN_ACCEPTED)) {
            throw new TurnJournalConflictException(
                    "sequence zero must be the unique TURN_ACCEPTED event");
        }
    }

    private static void requireStableCorrelation(String name, UUID persisted, UUID requested) {
        if (persisted != null && !persisted.equals(requested)) {
            throw new TurnJournalConflictException(name + " is fill-once and must be repeated exactly");
        }
    }

    private Mono<String> serialize(TurnJournalAppendCommand command, long sequence) {
        return Mono.fromCallable(() -> {
            ObjectNode envelope = objectMapper.createObjectNode();
            envelope.put("schemaVersion", 1);
            envelope.put("eventId", command.eventId().toString());
            envelope.put("journalId", command.journalId().toString());
            envelope.put("commandId", command.commandId().toString());
            envelope.put("sequence", sequence);
            envelope.put("idempotencyKey", command.idempotencyKey());
            envelope.put("kind", command.kind().name());
            envelope.put("sessionId", command.sessionId().toString());
            envelope.put("branchId", command.branchId().toString());
            envelope.put("turnId", command.turnId().toString());
            putUuid(envelope, "taskId", command.taskId());
            putUuid(envelope, "runtimeRunId", command.runtimeRunId());
            putUuid(envelope, "assistantMessageId", command.assistantMessageId());
            if (command.outcome() != null) {
                envelope.put("outcome", command.outcome().name());
            }
            putUuid(envelope, "causationNativeEventId", command.causationNativeEventId());
            putUuid(envelope, "sourceNativeEventId", command.sourceNativeEventId());
            envelope.put("visibility", command.visibility().name());
            envelope.put("terminal", command.terminal());
            envelope.put("occurredAt", command.occurredAt().toString());
            envelope.set("payload", objectMapper.valueToTree(command.payload()));
            return objectMapper.writeValueAsString(envelope);
        }).onErrorMap(error -> new IllegalStateException("canonical journal envelope serialization failed", error));
    }

    private static void putUuid(ObjectNode envelope, String field, UUID value) {
        if (value != null) {
            envelope.put(field, value.toString());
        }
    }

    private AppendResult result(StoredTurnJournalEvent event) {
        return new AppendResult(
                event.eventId(), event.journalId(), event.sequence(), event.kind(),
                event.outcome(), event.visibility(), event.terminal(), event.payloadHash(),
                event.occurredAt());
    }

    public record AppendResult(
            UUID eventId,
            UUID journalId,
            long sequence,
            TurnJournalAppendCommand.Kind kind,
            TurnOutcome outcome,
            TurnJournalAppendCommand.Visibility visibility,
            boolean terminal,
            String payloadHash,
            java.time.Instant occurredAt
    ) {
    }
}
