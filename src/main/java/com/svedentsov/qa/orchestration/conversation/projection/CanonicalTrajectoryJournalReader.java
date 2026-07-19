package com.svedentsov.qa.orchestration.conversation.projection;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.journal.TurnJournalQueryService;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonTracePayload;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Strictly correlates a trajectory projection with its canonical turn-journal facts. */
@Component
class CanonicalTrajectoryJournalReader {

    private static final int REPLAY_PAGE_SIZE = 1_000;

    private final TurnJournalQueryService journalQueryService;
    private final ObjectMapper objectMapper;

    CanonicalTrajectoryJournalReader(
            TurnJournalQueryService journalQueryService,
            ObjectMapper objectMapper
    ) {
        this.journalQueryService = Objects.requireNonNull(journalQueryService, "journalQueryService");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    Mono<CanonicalAssistantTurn> read(ConversationProjectionEvent event) {
        return Mono.defer(() -> {
            ProjectionReference reference = projectionReference(event);
            return journalQueryService.replayTrusted(reference.journalId(), -1, REPLAY_PAGE_SIZE)
                    .switchIfEmpty(Mono.error(integrityFailure("canonical journal is missing")))
                    .flatMap(replay -> firstPage(reference, replay));
        });
    }

    private Mono<CanonicalAssistantTurn> firstPage(
            ProjectionReference reference,
            TurnJournalQueryService.Replay replay
    ) {
        validateReplay(reference, replay);
        List<TurnJournalQueryService.Event> events = validatePage(replay, -1, replay.lastSequence());
        if (events.isEmpty() || events.getFirst().sequence() != 0) {
            return Mono.error(integrityFailure("TURN_ACCEPTED sequence zero is missing"));
        }
        AcceptedTurn accepted = acceptedTurn(reference, replay, events.getFirst());
        CanonicalAssistantTurn committed = committedTurn(reference, replay, events);
        if (committed != null) {
            return Mono.just(committed.withAccepted(accepted));
        }
        long observedSequence = events.getLast().sequence();
        if (observedSequence >= replay.lastSequence()) {
            return Mono.error(integrityFailure("referenced ASSISTANT_COMMITTED event is missing"));
        }
        return findCommitted(reference, accepted, observedSequence, replay.lastSequence());
    }

    private Mono<CanonicalAssistantTurn> findCommitted(
            ProjectionReference reference,
            AcceptedTurn accepted,
            long afterSequence,
            long initialLastSequence
    ) {
        return journalQueryService.replayTrusted(reference.journalId(), afterSequence, REPLAY_PAGE_SIZE)
                .switchIfEmpty(Mono.error(integrityFailure("canonical journal disappeared during replay")))
                .flatMap(replay -> {
                    validateReplay(reference, replay);
                    List<TurnJournalQueryService.Event> events = validatePage(
                            replay,
                            afterSequence,
                            initialLastSequence);
                    CanonicalAssistantTurn committed = committedTurn(reference, replay, events);
                    if (committed != null) {
                        return Mono.just(committed.withAccepted(accepted));
                    }
                    long observedSequence = events.getLast().sequence();
                    if (observedSequence >= initialLastSequence) {
                        return Mono.error(integrityFailure(
                                "referenced ASSISTANT_COMMITTED event is missing"));
                    }
                    return findCommitted(reference, accepted, observedSequence, initialLastSequence);
                });
    }

    private List<TurnJournalQueryService.Event> validatePage(
            TurnJournalQueryService.Replay replay,
            long afterSequence,
            long requiredThroughSequence
    ) {
        List<TurnJournalQueryService.Event> events = replay.events();
        if (events.isEmpty()) {
            if (afterSequence < requiredThroughSequence) {
                throw integrityFailure("canonical replay has a sequence gap");
            }
            return events;
        }
        long expected = afterSequence + 1;
        for (TurnJournalQueryService.Event event : events) {
            if (event.sequence() != expected) {
                throw integrityFailure("canonical replay is not gapless at sequence " + expected);
            }
            expected++;
        }
        return events;
    }

    private void validateReplay(
            ProjectionReference reference,
            TurnJournalQueryService.Replay replay
    ) {
        if (replay.state() != TurnJournalQueryService.ReplayState.ACTIVE
                || !Objects.equals(replay.journalId(), reference.journalId())
                || !Objects.equals(replay.sessionId(), reference.sessionId())
                || !Objects.equals(replay.branchId(), reference.branchId())
                || !Objects.equals(replay.turnId(), reference.turnId())
                || !Objects.equals(replay.taskId(), reference.taskId())) {
            throw integrityFailure("canonical journal coordinates do not match the outbox event");
        }
        if (reference.outcome().terminal()
                && (!Objects.equals(replay.assistantMessageId(), reference.assistantMessageId())
                || replay.terminalOutcome() != reference.outcome())) {
            throw integrityFailure("canonical terminal assistant or outcome does not match the outbox event");
        }
    }

    private AcceptedTurn acceptedTurn(
            ProjectionReference reference,
            TurnJournalQueryService.Replay replay,
            TurnJournalQueryService.Event event
    ) {
        if (event.kind() != TurnJournalQueryService.EventKind.TURN_ACCEPTED
                || event.outcome() != null
                || event.visibility() != TurnJournalQueryService.Visibility.PUBLIC
                || event.terminal()) {
            throw integrityFailure("sequence zero is not the canonical public TURN_ACCEPTED event");
        }
        JsonNode envelope = envelope(event);
        validateEnvelopeCoordinates(
                envelope,
                reference,
                replay,
                event,
                TurnJournalQueryService.EventKind.TURN_ACCEPTED,
                null,
                null,
                null,
                TurnJournalQueryService.Visibility.PUBLIC,
                false);
        JsonNode payload = requiredObject(envelope, "payload");
        if (!requiredUuid(payload, "userMessageId").equals(reference.turnId())) {
            throw integrityFailure("TURN_ACCEPTED payload userMessageId is inconsistent");
        }
        String contentHash = requiredText(payload, "contentHash");
        if (!contentHash.matches("[0-9a-f]{64}")) {
            throw integrityFailure("TURN_ACCEPTED contentHash is invalid");
        }
        String rawMode = requiredText(payload, "interactionMode");
        InteractionMode interactionMode;
        try {
            interactionMode = InteractionMode.valueOf(rawMode);
        } catch (IllegalArgumentException error) {
            throw integrityFailure("TURN_ACCEPTED interactionMode is invalid", error);
        }
        return new AcceptedTurn(interactionMode, contentHash);
    }

    private CanonicalAssistantTurn committedTurn(
            ProjectionReference reference,
            TurnJournalQueryService.Replay replay,
            List<TurnJournalQueryService.Event> events
    ) {
        TurnJournalQueryService.Event match = null;
        for (TurnJournalQueryService.Event candidate : events) {
            if (candidate.eventId().equals(reference.journalEventId())) {
                if (match != null) {
                    throw integrityFailure("canonical journal event id is duplicated");
                }
                match = candidate;
            }
        }
        if (match == null) {
            return null;
        }
        if (match.kind() != TurnJournalQueryService.EventKind.ASSISTANT_COMMITTED
                || match.outcome() != reference.outcome()
                || match.visibility() != TurnJournalQueryService.Visibility.INTERNAL
                || match.terminal()) {
            throw integrityFailure("referenced event is not the canonical ASSISTANT_COMMITTED fact");
        }
        JsonNode envelope = envelope(match);
        validateEnvelopeCoordinates(
                envelope,
                reference,
                replay,
                match,
                TurnJournalQueryService.EventKind.ASSISTANT_COMMITTED,
                reference.taskId(),
                reference.assistantMessageId(),
                reference.outcome(),
                TurnJournalQueryService.Visibility.INTERNAL,
                false);
        JsonNode payload = requiredObject(envelope, "payload");
        if (outcome(payload, "outcome") != reference.outcome()) {
            throw integrityFailure("ASSISTANT_COMMITTED payload outcome does not match its envelope");
        }
        String payloadTaskId = requiredText(payload, "taskId");
        String expectedTaskId = reference.taskId() == null ? "" : reference.taskId().toString();
        if (!payloadTaskId.equals(expectedTaskId)) {
            throw integrityFailure("ASSISTANT_COMMITTED payload taskId does not match its envelope");
        }
        String assistantContent = requiredTextAllowEmpty(payload, "content");
        List<Map<String, Object>> trace = workflowTrace(payload);
        return new CanonicalAssistantTurn(
                reference.sessionId(),
                reference.branchId(),
                reference.turnId(),
                reference.turnId(),
                reference.assistantMessageId(),
                reference.taskId(),
                null,
                null,
                assistantContent,
                reference.outcome(),
                trace);
    }

    private void validateEnvelopeCoordinates(
            JsonNode envelope,
            ProjectionReference reference,
            TurnJournalQueryService.Replay replay,
            TurnJournalQueryService.Event event,
            TurnJournalQueryService.EventKind kind,
            UUID taskId,
            UUID assistantMessageId,
            TurnOutcome outcome,
            TurnJournalQueryService.Visibility visibility,
            boolean terminal
    ) {
        if (requiredInt(envelope, "schemaVersion") != 1
                || !requiredUuid(envelope, "eventId").equals(event.eventId())
                || !requiredUuid(envelope, "journalId").equals(reference.journalId())
                || !requiredUuid(envelope, "commandId").equals(replay.commandId())
                || requiredLong(envelope, "sequence") != event.sequence()
                || !requiredText(envelope, "kind").equals(kind.name())
                || !requiredUuid(envelope, "sessionId").equals(reference.sessionId())
                || !requiredUuid(envelope, "branchId").equals(reference.branchId())
                || !requiredUuid(envelope, "turnId").equals(reference.turnId())
                || !Objects.equals(optionalUuid(envelope, "taskId"), taskId)
                || !Objects.equals(optionalUuid(envelope, "assistantMessageId"), assistantMessageId)
                || !Objects.equals(optionalOutcome(envelope, "outcome"), outcome)
                || !requiredText(envelope, "visibility").equals(visibility.name())
                || requiredBoolean(envelope, "terminal") != terminal) {
            throw integrityFailure("canonical journal envelope coordinates are inconsistent");
        }
    }

    private ProjectionReference projectionReference(ConversationProjectionEvent event) {
        ConversationProjectionEvent projection = Objects.requireNonNull(event, "event");
        if (projection.eventType() != ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1
                || projection.assistantMessageId() == null
                || !projection.userMessageId().equals(projection.turnId())
                || !projection.eventKey().equals(
                ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1.name()
                        + ":" + projection.assistantMessageId())) {
            throw integrityFailure("outbox event does not identify one exact assistant turn");
        }
        JsonNode payload;
        try {
            payload = objectMapper.readTree(projection.payloadJson());
        } catch (JsonProcessingException error) {
            throw integrityFailure("outbox payload is malformed", error);
        }
        if (payload == null || !payload.isObject()
                || requiredInt(payload, "schemaVersion") != 1
                || !requiredText(payload, "eventType").equals(projection.eventType().name())
                || !requiredUuid(payload, "sessionId").equals(projection.sessionId())
                || !requiredUuid(payload, "branchId").equals(projection.branchId())
                || !requiredUuid(payload, "turnId").equals(projection.turnId())
                || !requiredUuid(payload, "userMessageId").equals(projection.userMessageId())
                || !requiredUuid(payload, "assistantMessageId").equals(projection.assistantMessageId())
                || !Objects.equals(optionalUuid(payload, "taskId"), projection.taskId())) {
            throw integrityFailure("outbox payload coordinates do not match its durable columns");
        }
        return new ProjectionReference(
                requiredUuid(payload, "canonicalJournalId"),
                requiredUuid(payload, "canonicalJournalEventId"),
                projection.sessionId(),
                projection.branchId(),
                projection.turnId(),
                projection.assistantMessageId(),
                projection.taskId(),
                outcome(payload, "outcome"));
    }

    private JsonNode envelope(TurnJournalQueryService.Event event) {
        try {
            JsonNode envelope = objectMapper.readTree(event.envelopeJson());
            if (envelope == null || !envelope.isObject()) {
                throw integrityFailure("canonical journal envelope must be an object");
            }
            return envelope;
        } catch (JsonProcessingException error) {
            throw integrityFailure("canonical journal envelope is malformed", error);
        }
    }

    private List<Map<String, Object>> workflowTrace(JsonNode payload) {
        JsonNode trace = payload.get("workflowTrace");
        if (trace == null || !trace.isArray()) {
            throw integrityFailure("ASSISTANT_COMMITTED workflowTrace must be an array");
        }
        try {
            return AgentRuntimeJsonTracePayload.parseOrThrow(objectMapper.writeValueAsString(trace), objectMapper);
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw integrityFailure("ASSISTANT_COMMITTED workflowTrace is malformed", error);
        }
    }

    private JsonNode requiredObject(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isObject()) {
            throw integrityFailure(field + " must be an object");
        }
        return value;
    }

    private String requiredText(JsonNode parent, String field) {
        String value = requiredTextAllowEmpty(parent, field).trim();
        if (value.isEmpty()) {
            throw integrityFailure(field + " must not be blank");
        }
        return value;
    }

    private String requiredTextAllowEmpty(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isTextual()) {
            throw integrityFailure(field + " must be textual");
        }
        return value.textValue();
    }

    private UUID requiredUuid(JsonNode parent, String field) {
        String raw = requiredText(parent, field);
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException error) {
            throw integrityFailure(field + " must be a UUID", error);
        }
    }

    private UUID optionalUuid(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        return requiredUuid(parent, field);
    }

    private TurnOutcome outcome(JsonNode parent, String field) {
        TurnOutcome value = optionalOutcome(parent, field);
        if (value == null) {
            throw integrityFailure(field + " is required");
        }
        return value;
    }

    private TurnOutcome optionalOutcome(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String raw = requiredText(parent, field);
        try {
            return TurnOutcome.valueOf(raw);
        } catch (IllegalArgumentException error) {
            throw integrityFailure(field + " is not a canonical turn outcome", error);
        }
    }

    private int requiredInt(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            throw integrityFailure(field + " must be an integer");
        }
        return value.intValue();
    }

    private long requiredLong(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw integrityFailure(field + " must be a long");
        }
        return value.longValue();
    }

    private boolean requiredBoolean(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isBoolean()) {
            throw integrityFailure(field + " must be boolean");
        }
        return value.booleanValue();
    }

    private IllegalStateException integrityFailure(String message) {
        return new IllegalStateException("Canonical trajectory projection rejected: " + message);
    }

    private IllegalStateException integrityFailure(String message, Throwable cause) {
        return new IllegalStateException("Canonical trajectory projection rejected: " + message, cause);
    }

    private record ProjectionReference(
            UUID journalId,
            UUID journalEventId,
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID assistantMessageId,
            UUID taskId,
            TurnOutcome outcome
    ) {
    }

    private record AcceptedTurn(InteractionMode interactionMode, String contentHash) {
    }

    record CanonicalAssistantTurn(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID userMessageId,
            UUID assistantMessageId,
            UUID taskId,
            InteractionMode interactionMode,
            String userContentHash,
            String assistantContent,
            TurnOutcome outcome,
            List<Map<String, Object>> workflowTrace
    ) {
        CanonicalAssistantTurn {
            workflowTrace = List.copyOf(workflowTrace);
        }

        CanonicalAssistantTurn withAccepted(AcceptedTurn accepted) {
            return new CanonicalAssistantTurn(
                    sessionId,
                    branchId,
                    turnId,
                    userMessageId,
                    assistantMessageId,
                    taskId,
                    accepted.interactionMode(),
                    accepted.contentHash(),
                    assistantContent,
                    outcome,
                    workflowTrace);
        }
    }
}
