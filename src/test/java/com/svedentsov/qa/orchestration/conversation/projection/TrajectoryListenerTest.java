package com.svedentsov.qa.orchestration.conversation.projection;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.journal.TurnJournalQueryService;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TrajectoryListenerTest {

    @Test
    void projectsOnlyHashBoundUserAndCanonicalRedactedAssistantPayload() {
        Fixture fixture = fixture();
        AgentRuntimeTrajectory saved = trajectory(fixture.event.assistantMessageId());
        when(fixture.trajectoryService.recordTurn(
                eq(fixture.event.sessionId()),
                eq(fixture.event.userMessageId()),
                eq(fixture.event.assistantMessageId()),
                eq(fixture.event.taskId()),
                eq(InteractionMode.AGENT),
                eq("request"),
                eq("safe [REDACTED] response"),
                eq(fixture.trace))).thenReturn(Mono.just(saved));

        StepVerifier.create(fixture.listener.project(fixture.event)).verifyComplete();

        verify(fixture.journalQuery).replayTrusted(fixture.journalId, -1, 1_000);
        verify(fixture.messages).findById(fixture.event.userMessageId());
        verify(fixture.messages, never()).findById(fixture.event.assistantMessageId());
        verify(fixture.trajectoryService).recordTurn(
                eq(fixture.event.sessionId()),
                eq(fixture.event.userMessageId()),
                eq(fixture.event.assistantMessageId()),
                eq(fixture.event.taskId()),
                eq(InteractionMode.AGENT),
                eq("request"),
                eq("safe [REDACTED] response"),
                eq(fixture.trace));
        assertThat(fixture.trace.toString()).doesNotContain("provider-secret");
    }

    @Test
    void validatesSessionBranchTurnTaskAndAssistantExactly() {
        for (Coordinate coordinate : Coordinate.values()) {
            Fixture fixture = fixture();
            when(fixture.journalQuery.replayTrusted(fixture.journalId, -1, 1_000))
                    .thenReturn(Mono.just(fixture.replayWithMismatch(coordinate)));

            StepVerifier.create(fixture.listener.project(fixture.event))
                    .expectErrorMatches(error -> error instanceof IllegalStateException
                            && error.getMessage().contains("coordinates")
                            || error instanceof IllegalStateException
                            && error.getMessage().contains("terminal assistant"))
                    .verify();

            verify(fixture.trajectoryService, never()).recordTurn(
                    any(), any(), any(), any(), any(), any(), any(), anyList());
        }
    }

    @Test
    void outcomeMismatchFailsClosedBeforeMutableMessagesAreRead() {
        Fixture fixture = fixture();
        ConversationProjectionEvent mismatched = fixture.eventWithPayload(
                fixture.projectionPayload(TurnOutcome.FAILED, true));

        StepVerifier.create(fixture.listener.project(mismatched))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("outcome"))
                .verify();

        verify(fixture.messages, never()).findById(any(UUID.class));
        verify(fixture.trajectoryService, never()).recordTurn(
                any(), any(), any(), any(), any(), any(), any(), anyList());
    }

    @Test
    void missingCanonicalOutboxReferenceFailsClosedWithoutLegacyFallback() {
        Fixture fixture = fixture();
        ConversationProjectionEvent legacy = fixture.eventWithPayload(
                fixture.projectionPayload(TurnOutcome.SUCCEEDED, false));

        StepVerifier.create(fixture.listener.project(legacy))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("canonicalJournalId"))
                .verify();

        verify(fixture.journalQuery, never()).replayTrusted(any(), anyLong(), anyInt());
        verify(fixture.messages, never()).findById(any(UUID.class));
    }

    @Test
    void malformedCanonicalTraceFailsInsteadOfReadingChatMessageTrace() {
        Fixture fixture = fixture();
        Map<String, Object> malformedPayload = fixture.assistantPayload();
        malformedPayload.put("workflowTrace", Map.of("not", "an-array"));
        when(fixture.journalQuery.replayTrusted(fixture.journalId, -1, 1_000))
                .thenReturn(Mono.just(fixture.replayWithAssistantPayload(malformedPayload)));

        StepVerifier.create(fixture.listener.project(fixture.event))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("workflowTrace"))
                .verify();

        verify(fixture.messages, never()).findById(any(UUID.class));
        verify(fixture.trajectoryService, never()).recordTurn(
                any(), any(), any(), any(), any(), any(), any(), anyList());
    }

    @Test
    void changedUserContentFailsItsCanonicalAcceptanceHash() {
        Fixture fixture = fixture();
        ChatMessage changed = userMessage(fixture.event, "changed after acceptance");
        when(fixture.messages.findById(fixture.event.userMessageId())).thenReturn(Mono.just(changed));

        StepVerifier.create(fixture.listener.project(fixture.event))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("hash-bound"))
                .verify();

        verify(fixture.trajectoryService, never()).recordTurn(
                any(), any(), any(), any(), any(), any(), any(), anyList());
    }

    @Test
    void alreadyProjectedCanonicalEventIsIdempotent() {
        Fixture fixture = fixture();
        when(fixture.trajectories.findByAssistantMessageId(fixture.event.assistantMessageId()))
                .thenReturn(Mono.just(trajectory(fixture.event.assistantMessageId())));

        StepVerifier.create(fixture.listener.project(fixture.event)).verifyComplete();
        StepVerifier.create(fixture.listener.project(fixture.event)).verifyComplete();

        verify(fixture.journalQuery, atLeastOnce()).replayTrusted(fixture.journalId, -1, 1_000);
        verify(fixture.messages, never()).findById(any(UUID.class));
        verify(fixture.trajectoryService, never()).recordTurn(
                any(), any(), any(), any(), any(), any(), any(), anyList());
    }

    @Test
    void concurrentDuplicateTrajectoryWriteCompletesIdempotently() {
        Fixture fixture = fixture();
        AgentRuntimeTrajectory concurrent = trajectory(fixture.event.assistantMessageId());
        when(fixture.trajectories.findByAssistantMessageId(fixture.event.assistantMessageId()))
                .thenReturn(Mono.empty(), Mono.just(concurrent));
        when(fixture.trajectoryService.recordTurn(
                any(), any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Mono.error(new DataIntegrityViolationException("duplicate")));

        StepVerifier.create(fixture.listener.project(fixture.event)).verifyComplete();

        verify(fixture.trajectories, atLeastOnce())
                .findByAssistantMessageId(fixture.event.assistantMessageId());
    }

    private Fixture fixture() {
        return new Fixture();
    }

    private static ChatMessage userMessage(ConversationProjectionEvent event, String content) {
        return ChatMessage.builder()
                .id(event.userMessageId())
                .sessionId(event.sessionId())
                .branchId(event.branchId())
                .turnId(event.turnId())
                .role(MessageRole.USER)
                .content(content)
                .build();
    }

    private static AgentRuntimeTrajectory trajectory(UUID assistantMessageId) {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(UUID.randomUUID());
        trajectory.setAssistantMessageId(assistantMessageId);
        return trajectory;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private enum Coordinate {
        SESSION,
        BRANCH,
        TURN,
        TASK,
        ASSISTANT
    }

    private static final class Fixture {

        private final ObjectMapper objectMapper = new ObjectMapper();
        private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
        private final AgentRuntimeTrajectoryRepository trajectories =
                mock(AgentRuntimeTrajectoryRepository.class);
        private final AgentRuntimeTrajectoryService trajectoryService =
                mock(AgentRuntimeTrajectoryService.class);
        private final TurnJournalQueryService journalQuery = mock(TurnJournalQueryService.class);
        private final UUID journalId = UUID.randomUUID();
        private final UUID journalEventId = UUID.randomUUID();
        private final UUID commandId = UUID.randomUUID();
        private final List<Map<String, Object>> trace = List.of(Map.of(
                "event", "agent_finished",
                "details", Map.of("credential", "[REDACTED]")));
        private final ConversationProjectionEvent event = event();
        private final TurnJournalQueryService.Replay replay = replayWithAssistantPayload(assistantPayload());
        private final TrajectoryListener listener;

        private Fixture() {
            when(trajectories.findByAssistantMessageId(event.assistantMessageId())).thenReturn(Mono.empty());
            when(messages.findById(event.userMessageId()))
                    .thenReturn(Mono.just(userMessage(event, "request")));
            when(journalQuery.replayTrusted(journalId, -1, 1_000)).thenReturn(Mono.just(replay));
            listener = new TrajectoryListener(
                    messages,
                    trajectories,
                    trajectoryService,
                    new CanonicalTrajectoryJournalReader(journalQuery, objectMapper));
        }

        private ConversationProjectionEvent event() {
            Instant now = Instant.now();
            UUID turnId = UUID.randomUUID();
            UUID assistantMessageId = UUID.randomUUID();
            UUID taskId = UUID.randomUUID();
            UUID sessionId = UUID.randomUUID();
            UUID branchId = UUID.randomUUID();
            return new ConversationProjectionEvent(
                    UUID.randomUUID(),
                    "ASSISTANT_TURN_COMMITTED_V1:" + assistantMessageId,
                    ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1,
                    1,
                    sessionId,
                    branchId,
                    turnId,
                    turnId,
                    assistantMessageId,
                    taskId,
                    projectionPayload(
                            TurnOutcome.SUCCEEDED,
                            true,
                            sessionId,
                            branchId,
                            turnId,
                            assistantMessageId,
                            taskId),
                    ConversationProjectionStatus.CLAIMED,
                    now,
                    "worker",
                    UUID.randomUUID(),
                    now,
                    now.plusSeconds(60),
                    1,
                    8,
                    null,
                    null,
                    now,
                    now,
                    null,
                    null,
                    1);
        }

        private String projectionPayload(TurnOutcome outcome, boolean canonical) {
            return projectionPayload(
                    outcome,
                    canonical,
                    event.sessionId(),
                    event.branchId(),
                    event.turnId(),
                    event.assistantMessageId(),
                    event.taskId());
        }

        private String projectionPayload(
                TurnOutcome outcome,
                boolean canonical,
                UUID sessionId,
                UUID branchId,
                UUID turnId,
                UUID assistantMessageId,
                UUID taskId
        ) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("schemaVersion", 1);
            payload.put("eventType", "ASSISTANT_TURN_COMMITTED_V1");
            payload.put("sessionId", sessionId);
            payload.put("branchId", branchId);
            payload.put("turnId", turnId);
            payload.put("userMessageId", turnId);
            payload.put("assistantMessageId", assistantMessageId);
            payload.put("taskId", taskId);
            payload.put("outcome", outcome.name());
            if (canonical) {
                payload.put("canonicalJournalId", journalId);
                payload.put("canonicalJournalEventId", journalEventId);
            }
            return json(payload);
        }

        private Map<String, Object> assistantPayload() {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("taskId", event.taskId().toString());
            payload.put("content", "safe [REDACTED] response");
            payload.put("contentHash", sha256("provider-secret response"));
            payload.put("workflowTrace", trace);
            payload.put("modelUsage", Map.of());
            payload.put("citations", List.of());
            payload.put("evidenceIds", List.of());
            payload.put("outcome", TurnOutcome.SUCCEEDED.name());
            return payload;
        }

        private TurnJournalQueryService.Replay replayWithAssistantPayload(Map<String, Object> payload) {
            UUID acceptedEventId = UUID.randomUUID();
            TurnJournalQueryService.Event accepted = new TurnJournalQueryService.Event(
                    acceptedEventId,
                    0,
                    TurnJournalQueryService.EventKind.TURN_ACCEPTED,
                    null,
                    TurnJournalQueryService.Visibility.PUBLIC,
                    false,
                    "accepted-hash",
                    acceptedEnvelope(acceptedEventId),
                    Instant.now());
            TurnJournalQueryService.Event committed = new TurnJournalQueryService.Event(
                    journalEventId,
                    1,
                    TurnJournalQueryService.EventKind.ASSISTANT_COMMITTED,
                    TurnOutcome.SUCCEEDED,
                    TurnJournalQueryService.Visibility.INTERNAL,
                    false,
                    "committed-hash",
                    committedEnvelope(payload),
                    Instant.now());
            TurnJournalQueryService.Event terminal = new TurnJournalQueryService.Event(
                    UUID.randomUUID(),
                    2,
                    TurnJournalQueryService.EventKind.TURN_TERMINAL,
                    TurnOutcome.SUCCEEDED,
                    TurnJournalQueryService.Visibility.PUBLIC,
                    true,
                    "terminal-hash",
                    "{}",
                    Instant.now());
            return new TurnJournalQueryService.Replay(
                    TurnJournalQueryService.ReplayState.ACTIVE,
                    journalId,
                    commandId,
                    event.sessionId(),
                    event.branchId(),
                    event.turnId(),
                    event.taskId(),
                    UUID.randomUUID(),
                    event.assistantMessageId(),
                    2,
                    TurnOutcome.SUCCEEDED,
                    List.of(accepted, committed, terminal));
        }

        private TurnJournalQueryService.Replay replayWithMismatch(Coordinate coordinate) {
            return new TurnJournalQueryService.Replay(
                    replay.state(),
                    replay.journalId(),
                    replay.commandId(),
                    coordinate == Coordinate.SESSION ? UUID.randomUUID() : replay.sessionId(),
                    coordinate == Coordinate.BRANCH ? UUID.randomUUID() : replay.branchId(),
                    coordinate == Coordinate.TURN ? UUID.randomUUID() : replay.turnId(),
                    coordinate == Coordinate.TASK ? UUID.randomUUID() : replay.taskId(),
                    replay.runtimeRunId(),
                    coordinate == Coordinate.ASSISTANT ? UUID.randomUUID() : replay.assistantMessageId(),
                    replay.lastSequence(),
                    replay.terminalOutcome(),
                    replay.events());
        }

        private String acceptedEnvelope(UUID acceptedEventId) {
            Map<String, Object> payload = Map.of(
                    "userMessageId", event.userMessageId().toString(),
                    "interactionMode", InteractionMode.AGENT.name(),
                    "contentHash", sha256("request"),
                    "sourceBindingEnabled", false);
            return envelope(
                    acceptedEventId,
                    0,
                    TurnJournalQueryService.EventKind.TURN_ACCEPTED,
                    null,
                    null,
                    null,
                    TurnJournalQueryService.Visibility.PUBLIC,
                    false,
                    payload);
        }

        private String committedEnvelope(Map<String, Object> payload) {
            return envelope(
                    journalEventId,
                    1,
                    TurnJournalQueryService.EventKind.ASSISTANT_COMMITTED,
                    event.taskId(),
                    event.assistantMessageId(),
                    TurnOutcome.SUCCEEDED,
                    TurnJournalQueryService.Visibility.INTERNAL,
                    false,
                    payload);
        }

        private String envelope(
                UUID eventId,
                long sequence,
                TurnJournalQueryService.EventKind kind,
                UUID taskId,
                UUID assistantMessageId,
                TurnOutcome outcome,
                TurnJournalQueryService.Visibility visibility,
                boolean terminal,
                Map<String, Object> payload
        ) {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("schemaVersion", 1);
            envelope.put("eventId", eventId);
            envelope.put("journalId", journalId);
            envelope.put("commandId", commandId);
            envelope.put("sequence", sequence);
            envelope.put("idempotencyKey", kind.name().toLowerCase());
            envelope.put("kind", kind.name());
            envelope.put("sessionId", event.sessionId());
            envelope.put("branchId", event.branchId());
            envelope.put("turnId", event.turnId());
            if (taskId != null) envelope.put("taskId", taskId);
            if (assistantMessageId != null) envelope.put("assistantMessageId", assistantMessageId);
            if (outcome != null) envelope.put("outcome", outcome.name());
            envelope.put("visibility", visibility.name());
            envelope.put("terminal", terminal);
            envelope.put("occurredAt", Instant.now().toString());
            envelope.put("payload", payload);
            return json(envelope);
        }

        private ConversationProjectionEvent eventWithPayload(String payload) {
            return new ConversationProjectionEvent(
                    event.eventId(), event.eventKey(), event.eventType(), event.schemaVersion(),
                    event.sessionId(), event.branchId(), event.turnId(), event.userMessageId(),
                    event.assistantMessageId(), event.taskId(), payload, event.status(),
                    event.availableAt(), event.claimedBy(), event.claimToken(), event.claimedAt(),
                    event.leaseExpiresAt(), event.attemptCount(), event.maxAttempts(),
                    event.lastErrorCode(), event.lastErrorMessage(), event.createdAt(), event.updatedAt(),
                    event.publishedAt(), event.deadLetteredAt(), event.optimisticVersion());
        }

        private String json(Object value) {
            try {
                return objectMapper.writeValueAsString(value);
            } catch (JsonProcessingException error) {
                throw new IllegalStateException(error);
            }
        }
    }
}
