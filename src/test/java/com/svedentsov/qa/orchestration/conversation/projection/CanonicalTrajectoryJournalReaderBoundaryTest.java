package com.svedentsov.qa.orchestration.conversation.projection;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.journal.TurnJournalQueryService;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CanonicalTrajectoryJournalReaderBoundaryTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final TurnJournalQueryService journalQuery = mock(TurnJournalQueryService.class);
    private final CanonicalTrajectoryJournalReader reader = new CanonicalTrajectoryJournalReader(
        journalQuery, objectMapper);

    @Test
    void validatesEveryPrimitiveCanonicalEnvelopeShape() throws Exception {
        JsonNode valid = objectMapper.readTree("""
            {
              "object": {},
              "text": " value ",
              "blank": "   ",
              "empty": "",
              "uuid": "11111111-1111-1111-1111-111111111111",
              "nullValue": null,
              "outcome": "SUCCEEDED",
              "integer": 1,
              "largeInteger": 9223372036854775807,
              "boolean": true
            }
            """);

        assertThat((JsonNode) invoke("requiredObject", valid, "object")).isEqualTo(valid.get("object"));
        assertRejected("requiredObject", valid, "missing");
        assertRejected("requiredObject", valid, "text");

        assertThat((String) invoke("requiredText", valid, "text")).isEqualTo("value");
        assertRejected("requiredText", valid, "blank");
        assertThat((String) invoke("requiredTextAllowEmpty", valid, "empty")).isEmpty();
        assertRejected("requiredTextAllowEmpty", valid, "missing");
        assertRejected("requiredTextAllowEmpty", valid, "integer");

        UUID expectedUuid = UUID.fromString("11111111-1111-1111-1111-111111111111");
        assertThat((UUID) invoke("requiredUuid", valid, "uuid")).isEqualTo(expectedUuid);
        assertRejected("requiredUuid", objectMapper.readTree("{\"uuid\":\"not-a-uuid\"}"), "uuid");
        assertThat((UUID) invoke("optionalUuid", valid, "missing")).isNull();
        assertThat((UUID) invoke("optionalUuid", valid, "nullValue")).isNull();
        assertThat((UUID) invoke("optionalUuid", valid, "uuid")).isEqualTo(expectedUuid);

        assertThat((TurnOutcome) invoke("outcome", valid, "outcome")).isEqualTo(TurnOutcome.SUCCEEDED);
        assertRejected("outcome", valid, "missing");
        assertThat((TurnOutcome) invoke("optionalOutcome", valid, "missing")).isNull();
        assertThat((TurnOutcome) invoke("optionalOutcome", valid, "nullValue")).isNull();
        assertThat((TurnOutcome) invoke("optionalOutcome", valid, "outcome"))
            .isEqualTo(TurnOutcome.SUCCEEDED);
        assertRejected("optionalOutcome",
            objectMapper.readTree("{\"outcome\":\"NOT_CANONICAL\"}"), "outcome");

        assertThat((int) invoke("requiredInt", valid, "integer")).isEqualTo(1);
        assertRejected("requiredInt", valid, "missing");
        assertRejected("requiredInt", valid, "text");
        assertRejected("requiredInt", valid, "largeInteger");
        assertThat((long) invoke("requiredLong", valid, "largeInteger")).isEqualTo(Long.MAX_VALUE);
        assertRejected("requiredLong", valid, "missing");
        assertRejected("requiredLong", valid, "text");
        JsonNode beyondLong = objectMapper.readTree("{\"value\":9223372036854775808}");
        assertRejected("requiredLong", beyondLong, "value");

        assertThat((boolean) invoke("requiredBoolean", valid, "boolean")).isTrue();
        assertRejected("requiredBoolean", valid, "missing");
        assertRejected("requiredBoolean", valid, "text");
    }

    @Test
    void rejectsMalformedJournalEnvelopesAndWorkflowTraces() {
        TurnJournalQueryService.Event malformed = event("{");
        TurnJournalQueryService.Event array = event("[]");
        TurnJournalQueryService.Event object = event("{}");
        assertRejected("envelope", malformed);
        assertRejected("envelope", array);
        assertThat((JsonNode) invoke("envelope", object)).isEqualTo(objectMapper.createObjectNode());

        assertRejected("workflowTrace", objectMapper.createObjectNode());
        assertRejected("workflowTrace", objectMapper.createObjectNode().set(
            "workflowTrace", objectMapper.createObjectNode()));
        JsonNode malformedTrace = objectMapper.createObjectNode().set(
            "workflowTrace", objectMapper.valueToTree(List.of("not-an-event")));
        assertRejected("workflowTrace", malformedTrace);

        JsonNode validTrace = objectMapper.createObjectNode().set(
            "workflowTrace", objectMapper.valueToTree(List.of(Map.of(
                "event", "agent_finished",
                "details", Map.of("result", "ok")))));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> decoded = (List<Map<String, Object>>) invoke("workflowTrace", validTrace);
        assertThat(decoded).hasSize(1);
    }

    @Test
    void rejectsEveryOutboxIdentityAndPayloadCoordinateMismatch() throws Exception {
        ConversationProjectionEvent valid = projectionEvent();
        assertThatThrownBy(() -> reader.read(null).block())
            .isInstanceOf(NullPointerException.class);

        ConversationProjectionEvent wrongType = copyEvent(
            valid,
            "USER_TURN_ACCEPTED_V1:" + valid.userMessageId(),
            ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
            valid.userMessageId(),
            null,
            valid.payloadJson());
        assertProjectionRejected(wrongType);
        assertProjectionRejected(copyEvent(valid, valid.eventKey(), valid.eventType(),
            UUID.randomUUID(), valid.assistantMessageId(), valid.payloadJson()));
        assertProjectionRejected(copyEvent(valid, "wrong-key", valid.eventType(),
            valid.userMessageId(), valid.assistantMessageId(), valid.payloadJson()));
        assertProjectionRejected(copyEvent(valid, valid.eventKey(), valid.eventType(),
            valid.userMessageId(), valid.assistantMessageId(), "{"));
        assertProjectionRejected(copyEvent(valid, valid.eventKey(), valid.eventType(),
            valid.userMessageId(), valid.assistantMessageId(), "[]"));

        @SuppressWarnings("unchecked")
        Map<String, Object> base = objectMapper.readValue(valid.payloadJson(), LinkedHashMap.class);
        Map<String, Object> invalidValues = new LinkedHashMap<>();
        invalidValues.put("schemaVersion", 2);
        invalidValues.put("eventType", ConversationProjectionEventType.USER_TURN_ACCEPTED_V1.name());
        invalidValues.put("sessionId", UUID.randomUUID());
        invalidValues.put("branchId", UUID.randomUUID());
        invalidValues.put("turnId", UUID.randomUUID());
        invalidValues.put("userMessageId", UUID.randomUUID());
        invalidValues.put("assistantMessageId", UUID.randomUUID());
        invalidValues.put("taskId", UUID.randomUUID());
        for (Map.Entry<String, Object> mutation : invalidValues.entrySet()) {
            Map<String, Object> payload = new LinkedHashMap<>(base);
            payload.put(mutation.getKey(), mutation.getValue());
            assertProjectionRejected(copyEvent(valid, valid.eventKey(), valid.eventType(),
                valid.userMessageId(), valid.assistantMessageId(), objectMapper.writeValueAsString(payload)));
        }
    }

    @Test
    void readsGaplessCanonicalCommitAcrossPagesAndRejectsMissingPages() throws Exception {
        ConversationProjectionEvent projection = projectionEvent();
        TurnJournalQueryService.Event accepted = acceptedEvent(projection);
        TurnJournalQueryService.Event noise = new TurnJournalQueryService.Event(
            UUID.randomUUID(), 1, TurnJournalQueryService.EventKind.CHECKPOINT_COMMITTED,
            null, TurnJournalQueryService.Visibility.INTERNAL, false,
            "noise", "{}", Instant.parse("2026-07-14T12:00:01Z"));
        TurnJournalQueryService.Event committed = committedEvent(projection, 2);
        TurnJournalQueryService.Replay first = replay(projection, 2, List.of(accepted, noise));
        TurnJournalQueryService.Replay second = replay(projection, 2, List.of(committed));
        UUID journalId = journalId(projection);
        when(journalQuery.replayTrusted(journalId, -1, 1_000)).thenReturn(Mono.just(first));
        when(journalQuery.replayTrusted(journalId, 1, 1_000)).thenReturn(Mono.just(second));

        CanonicalTrajectoryJournalReader.CanonicalAssistantTurn result = reader.read(projection).block();
        assertThat(result).isNotNull();
        assertThat(result.assistantContent()).isEqualTo("safe response");
        assertThat(result.interactionMode()).isEqualTo(com.svedentsov.qa.orchestration.dto.InteractionMode.AGENT);

        when(journalQuery.replayTrusted(journalId, -1, 1_000)).thenReturn(Mono.empty());
        assertReadRejected(projection, "canonical journal is missing");

        when(journalQuery.replayTrusted(journalId, -1, 1_000))
            .thenReturn(Mono.just(replay(projection, -1, List.of())));
        assertReadRejected(projection, "sequence zero");

        TurnJournalQueryService.Event wrongSequence = new TurnJournalQueryService.Event(
            accepted.eventId(), 1, accepted.kind(), accepted.outcome(), accepted.visibility(),
            accepted.terminal(), accepted.payloadHash(), accepted.envelopeJson(), accepted.occurredAt());
        when(journalQuery.replayTrusted(journalId, -1, 1_000))
            .thenReturn(Mono.just(replay(projection, 1, List.of(wrongSequence))));
        assertReadRejected(projection, "not gapless");

        when(journalQuery.replayTrusted(journalId, -1, 1_000))
            .thenReturn(Mono.just(replay(projection, 0, List.of(accepted))));
        assertReadRejected(projection, "ASSISTANT_COMMITTED");

        when(journalQuery.replayTrusted(journalId, -1, 1_000))
            .thenReturn(Mono.just(replay(projection, 2, List.of(accepted))));
        when(journalQuery.replayTrusted(journalId, 0, 1_000)).thenReturn(Mono.empty());
        assertReadRejected(projection, "disappeared");

        when(journalQuery.replayTrusted(journalId, 0, 1_000))
            .thenReturn(Mono.just(replay(projection, 2, List.of())));
        assertReadRejected(projection, "sequence gap");
    }

    @Test
    void rejectsEveryAcceptedEnvelopeCoordinateAndPayloadMismatch() throws Exception {
        ConversationProjectionEvent projection = projectionEvent();
        TurnJournalQueryService.Event accepted = acceptedEvent(projection);
        UUID journalId = journalId(projection);
        for (TurnJournalQueryService.Event invalid : List.of(
            copyAccepted(accepted, TurnJournalQueryService.EventKind.RUN_STARTED,
                null, TurnJournalQueryService.Visibility.PUBLIC, false, accepted.envelopeJson()),
            copyAccepted(accepted, accepted.kind(), TurnOutcome.SUCCEEDED,
                TurnJournalQueryService.Visibility.PUBLIC, false, accepted.envelopeJson()),
            copyAccepted(accepted, accepted.kind(), null,
                TurnJournalQueryService.Visibility.INTERNAL, false, accepted.envelopeJson()),
            copyAccepted(accepted, accepted.kind(), null,
                TurnJournalQueryService.Visibility.PUBLIC, true, accepted.envelopeJson()))) {
            when(journalQuery.replayTrusted(journalId, -1, 1_000))
                .thenReturn(Mono.just(replay(projection, 0, List.of(invalid))));
            assertReadRejected(projection, "TURN_ACCEPTED");
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> baseEnvelope = objectMapper.readValue(
            accepted.envelopeJson(), LinkedHashMap.class);
        Map<String, Object> invalidCoordinates = new LinkedHashMap<>();
        invalidCoordinates.put("schemaVersion", 2);
        invalidCoordinates.put("eventId", UUID.randomUUID());
        invalidCoordinates.put("journalId", UUID.randomUUID());
        invalidCoordinates.put("commandId", UUID.randomUUID());
        invalidCoordinates.put("sequence", 7);
        invalidCoordinates.put("kind", TurnJournalQueryService.EventKind.RUN_STARTED.name());
        invalidCoordinates.put("sessionId", UUID.randomUUID());
        invalidCoordinates.put("branchId", UUID.randomUUID());
        invalidCoordinates.put("turnId", UUID.randomUUID());
        invalidCoordinates.put("taskId", UUID.randomUUID());
        invalidCoordinates.put("assistantMessageId", UUID.randomUUID());
        invalidCoordinates.put("outcome", TurnOutcome.SUCCEEDED.name());
        invalidCoordinates.put("visibility", TurnJournalQueryService.Visibility.INTERNAL.name());
        invalidCoordinates.put("terminal", true);
        for (Map.Entry<String, Object> mutation : invalidCoordinates.entrySet()) {
            Map<String, Object> envelope = new LinkedHashMap<>(baseEnvelope);
            envelope.put(mutation.getKey(), mutation.getValue());
            TurnJournalQueryService.Event invalid = copyAccepted(
                accepted, accepted.kind(), null, accepted.visibility(), false,
                objectMapper.writeValueAsString(envelope));
            when(journalQuery.replayTrusted(journalId, -1, 1_000))
                .thenReturn(Mono.just(replay(projection, 0, List.of(invalid))));
            assertReadRejected(projection, "coordinates");
        }

        for (Map<String, Object> invalidPayload : List.<Map<String, Object>>of(
            Map.of("userMessageId", UUID.randomUUID(), "contentHash", "a".repeat(64),
                "interactionMode", "AGENT"),
            Map.of("userMessageId", projection.turnId(), "contentHash", "invalid",
                "interactionMode", "AGENT"),
            Map.of("userMessageId", projection.turnId(), "contentHash", "a".repeat(64),
                "interactionMode", "NOT_A_MODE"))) {
            Map<String, Object> envelope = new LinkedHashMap<>(baseEnvelope);
            envelope.put("payload", invalidPayload);
            TurnJournalQueryService.Event invalid = copyAccepted(
                accepted, accepted.kind(), null, accepted.visibility(), false,
                objectMapper.writeValueAsString(envelope));
            when(journalQuery.replayTrusted(journalId, -1, 1_000))
                .thenReturn(Mono.just(replay(projection, 0, List.of(invalid))));
            assertReadRejected(projection, "TURN_ACCEPTED");
        }
    }

    @Test
    void rejectsEveryCommittedFactShapeDuplicatePayloadAndReplayIdentity() throws Exception {
        ConversationProjectionEvent projection = projectionEvent();
        TurnJournalQueryService.Event accepted = acceptedEvent(projection);
        TurnJournalQueryService.Event committed = committedEvent(projection, 1);
        UUID journalId = journalId(projection);

        for (TurnJournalQueryService.Event invalid : List.of(
            copyCommitted(committed, TurnJournalQueryService.EventKind.RUN_STARTED,
                committed.outcome(), committed.visibility(), false, committed.envelopeJson()),
            copyCommitted(committed, committed.kind(), TurnOutcome.FAILED,
                committed.visibility(), false, committed.envelopeJson()),
            copyCommitted(committed, committed.kind(), committed.outcome(),
                TurnJournalQueryService.Visibility.PUBLIC, false, committed.envelopeJson()),
            copyCommitted(committed, committed.kind(), committed.outcome(),
                committed.visibility(), true, committed.envelopeJson()))) {
            when(journalQuery.replayTrusted(journalId, -1, 1_000))
                .thenReturn(Mono.just(replay(projection, 1, List.of(accepted, invalid))));
            assertReadRejected(projection, "ASSISTANT_COMMITTED");
        }

        TurnJournalQueryService.Event duplicate = new TurnJournalQueryService.Event(
            committed.eventId(), 2, committed.kind(), committed.outcome(), committed.visibility(),
            committed.terminal(), committed.payloadHash(), committed.envelopeJson(), committed.occurredAt());
        when(journalQuery.replayTrusted(journalId, -1, 1_000))
            .thenReturn(Mono.just(replay(projection, 2, List.of(accepted, committed, duplicate))));
        assertReadRejected(projection, "duplicated");

        @SuppressWarnings("unchecked")
        Map<String, Object> baseEnvelope = objectMapper.readValue(
            committed.envelopeJson(), LinkedHashMap.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> basePayload = (Map<String, Object>) baseEnvelope.get("payload");
        for (Map.Entry<String, Object> mutation : Map.<String, Object>of(
            "outcome", TurnOutcome.FAILED.name(),
            "taskId", UUID.randomUUID().toString()).entrySet()) {
            Map<String, Object> payload = new LinkedHashMap<>(basePayload);
            payload.put(mutation.getKey(), mutation.getValue());
            Map<String, Object> envelope = new LinkedHashMap<>(baseEnvelope);
            envelope.put("payload", payload);
            TurnJournalQueryService.Event invalid = copyCommitted(
                committed, committed.kind(), committed.outcome(), committed.visibility(), false,
                objectMapper.writeValueAsString(envelope));
            when(journalQuery.replayTrusted(journalId, -1, 1_000))
                .thenReturn(Mono.just(replay(projection, 1, List.of(accepted, invalid))));
            assertReadRejected(projection, "payload");
        }

        TurnJournalQueryService.Replay valid = replay(projection, 1, List.of(accepted, committed));
        TurnJournalQueryService.Replay wrongState = new TurnJournalQueryService.Replay(
            TurnJournalQueryService.ReplayState.GONE, valid.journalId(), valid.commandId(),
            valid.sessionId(), valid.branchId(), valid.turnId(), valid.taskId(), valid.runtimeRunId(),
            valid.assistantMessageId(), valid.lastSequence(), valid.terminalOutcome(), valid.events());
        when(journalQuery.replayTrusted(journalId, -1, 1_000)).thenReturn(Mono.just(wrongState));
        assertReadRejected(projection, "coordinates");
        TurnJournalQueryService.Replay wrongJournal = new TurnJournalQueryService.Replay(
            valid.state(), UUID.randomUUID(), valid.commandId(), valid.sessionId(), valid.branchId(),
            valid.turnId(), valid.taskId(), valid.runtimeRunId(), valid.assistantMessageId(),
            valid.lastSequence(), valid.terminalOutcome(), valid.events());
        when(journalQuery.replayTrusted(journalId, -1, 1_000)).thenReturn(Mono.just(wrongJournal));
        assertReadRejected(projection, "coordinates");
    }

    private TurnJournalQueryService.Event event(String envelopeJson) {
        return new TurnJournalQueryService.Event(
            UUID.randomUUID(), 0, TurnJournalQueryService.EventKind.TURN_ACCEPTED,
            null, TurnJournalQueryService.Visibility.PUBLIC, false,
            "hash", envelopeJson, Instant.parse("2026-07-14T12:00:00Z"));
    }

    private TurnJournalQueryService.Event acceptedEvent(ConversationProjectionEvent projection)
        throws Exception {
        UUID eventId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
            "userMessageId", projection.turnId(),
            "contentHash", "a".repeat(64),
            "interactionMode", "AGENT");
        return new TurnJournalQueryService.Event(
            eventId, 0, TurnJournalQueryService.EventKind.TURN_ACCEPTED, null,
            TurnJournalQueryService.Visibility.PUBLIC, false, "accepted",
            envelope(projection, eventId, 0, TurnJournalQueryService.EventKind.TURN_ACCEPTED,
                null, null, null, TurnJournalQueryService.Visibility.PUBLIC, false, payload),
            Instant.parse("2026-07-14T12:00:00Z"));
    }

    private TurnJournalQueryService.Event committedEvent(
        ConversationProjectionEvent projection,
        long sequence
    ) throws Exception {
        UUID eventId = journalEventId(projection);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("taskId", projection.taskId().toString());
        payload.put("content", "safe response");
        payload.put("workflowTrace", List.of(Map.of(
            "event", "agent_finished", "details", Map.of("result", "ok"))));
        payload.put("outcome", TurnOutcome.SUCCEEDED.name());
        return new TurnJournalQueryService.Event(
            eventId, sequence, TurnJournalQueryService.EventKind.ASSISTANT_COMMITTED,
            TurnOutcome.SUCCEEDED, TurnJournalQueryService.Visibility.INTERNAL, false,
            "committed",
            envelope(projection, eventId, sequence,
                TurnJournalQueryService.EventKind.ASSISTANT_COMMITTED,
                projection.taskId(), projection.assistantMessageId(), TurnOutcome.SUCCEEDED,
                TurnJournalQueryService.Visibility.INTERNAL, false, payload),
            Instant.parse("2026-07-14T12:00:02Z"));
    }

    private String envelope(
        ConversationProjectionEvent projection,
        UUID eventId,
        long sequence,
        TurnJournalQueryService.EventKind kind,
        UUID taskId,
        UUID assistantId,
        TurnOutcome outcome,
        TurnJournalQueryService.Visibility visibility,
        boolean terminal,
        Map<String, Object> payload
    ) throws Exception {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("schemaVersion", 1);
        envelope.put("eventId", eventId);
        envelope.put("journalId", journalId(projection));
        envelope.put("commandId", commandId(projection));
        envelope.put("sequence", sequence);
        envelope.put("kind", kind.name());
        envelope.put("sessionId", projection.sessionId());
        envelope.put("branchId", projection.branchId());
        envelope.put("turnId", projection.turnId());
        if (taskId != null) envelope.put("taskId", taskId);
        if (assistantId != null) envelope.put("assistantMessageId", assistantId);
        if (outcome != null) envelope.put("outcome", outcome.name());
        envelope.put("visibility", visibility.name());
        envelope.put("terminal", terminal);
        envelope.put("payload", payload);
        return objectMapper.writeValueAsString(envelope);
    }

    private TurnJournalQueryService.Replay replay(
        ConversationProjectionEvent projection,
        long lastSequence,
        List<TurnJournalQueryService.Event> events
    ) throws Exception {
        return new TurnJournalQueryService.Replay(
            TurnJournalQueryService.ReplayState.ACTIVE,
            journalId(projection),
            commandId(projection),
            projection.sessionId(),
            projection.branchId(),
            projection.turnId(),
            projection.taskId(),
            UUID.randomUUID(),
            projection.assistantMessageId(),
            lastSequence,
            TurnOutcome.SUCCEEDED,
            events);
    }

    private TurnJournalQueryService.Event copyAccepted(
        TurnJournalQueryService.Event source,
        TurnJournalQueryService.EventKind kind,
        TurnOutcome outcome,
        TurnJournalQueryService.Visibility visibility,
        boolean terminal,
        String envelopeJson
    ) {
        return new TurnJournalQueryService.Event(
            source.eventId(), source.sequence(), kind, outcome, visibility, terminal,
            source.payloadHash(), envelopeJson, source.occurredAt());
    }

    private TurnJournalQueryService.Event copyCommitted(
        TurnJournalQueryService.Event source,
        TurnJournalQueryService.EventKind kind,
        TurnOutcome outcome,
        TurnJournalQueryService.Visibility visibility,
        boolean terminal,
        String envelopeJson
    ) {
        return new TurnJournalQueryService.Event(
            source.eventId(), source.sequence(), kind, outcome, visibility, terminal,
            source.payloadHash(), envelopeJson, source.occurredAt());
    }

    private UUID journalId(ConversationProjectionEvent projection) throws Exception {
        return UUID.fromString(objectMapper.readTree(projection.payloadJson())
            .path("canonicalJournalId").asText());
    }

    private UUID journalEventId(ConversationProjectionEvent projection) throws Exception {
        return UUID.fromString(objectMapper.readTree(projection.payloadJson())
            .path("canonicalJournalEventId").asText());
    }

    private UUID commandId(ConversationProjectionEvent projection) {
        return UUID.nameUUIDFromBytes(projection.eventId().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private void assertReadRejected(ConversationProjectionEvent projection, String message) {
        assertThatThrownBy(() -> reader.read(projection).block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining(message);
    }

    private ConversationProjectionEvent projectionEvent() throws Exception {
        Instant now = Instant.parse("2026-07-14T12:00:00Z");
        UUID sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID assistantMessageId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("schemaVersion", 1);
        payload.put("eventType", ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1.name());
        payload.put("sessionId", sessionId);
        payload.put("branchId", branchId);
        payload.put("turnId", turnId);
        payload.put("userMessageId", turnId);
        payload.put("assistantMessageId", assistantMessageId);
        payload.put("taskId", taskId);
        payload.put("canonicalJournalId", UUID.randomUUID());
        payload.put("canonicalJournalEventId", UUID.randomUUID());
        payload.put("outcome", TurnOutcome.SUCCEEDED.name());
        return new ConversationProjectionEvent(
            UUID.randomUUID(),
            ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1.name() + ":" + assistantMessageId,
            ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1,
            1,
            sessionId,
            branchId,
            turnId,
            turnId,
            assistantMessageId,
            taskId,
            objectMapper.writeValueAsString(payload),
            ConversationProjectionStatus.PENDING,
            now,
            null,
            null,
            null,
            null,
            0,
            8,
            null,
            null,
            now,
            now,
            null,
            null,
            0);
    }

    private ConversationProjectionEvent copyEvent(
        ConversationProjectionEvent source,
        String eventKey,
        ConversationProjectionEventType eventType,
        UUID userMessageId,
        UUID assistantMessageId,
        String payloadJson
    ) {
        return new ConversationProjectionEvent(
            source.eventId(), eventKey, eventType, source.schemaVersion(), source.sessionId(),
            source.branchId(), source.turnId(), userMessageId, assistantMessageId, source.taskId(),
            payloadJson, source.status(), source.availableAt(), source.claimedBy(), source.claimToken(),
            source.claimedAt(), source.leaseExpiresAt(), source.attemptCount(), source.maxAttempts(),
            source.lastErrorCode(), source.lastErrorMessage(), source.createdAt(), source.updatedAt(),
            source.publishedAt(), source.deadLetteredAt(), source.optimisticVersion());
    }

    private void assertProjectionRejected(ConversationProjectionEvent event) {
        assertThatThrownBy(() -> reader.read(event).block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Canonical trajectory projection rejected");
    }

    private Object invoke(String method, Object... arguments) {
        return ReflectionTestUtils.invokeMethod(reader, method, arguments);
    }

    private void assertRejected(String method, Object... arguments) {
        assertThatThrownBy(() -> invoke(method, arguments))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Canonical trajectory projection rejected");
    }
}
