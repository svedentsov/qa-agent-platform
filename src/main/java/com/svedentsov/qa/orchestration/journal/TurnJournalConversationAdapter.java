package com.svedentsov.qa.orchestration.journal;

import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.conversation.AssistantPayload;
import com.svedentsov.qa.orchestration.conversation.ConversationJournal;
import com.svedentsov.qa.orchestration.conversation.ModelUsage;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnCommitMode;
import com.svedentsov.qa.orchestration.conversation.TurnWriteResult;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Maps the conversation write boundary onto the canonical append-only turn journal. */
@Component
class TurnJournalConversationAdapter implements ConversationJournal {

    private final TurnJournalWriter writer;
    private final OrchestrationTimeSource timeSource;

    TurnJournalConversationAdapter(
            TurnJournalWriter writer,
            OrchestrationTimeSource timeSource
    ) {
        this.writer = Objects.requireNonNull(writer, "writer");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    @Override
    public Mono<Void> accepted(AcceptedUserTurn turn, String ownerUserId) {
        AcceptedUserTurn accepted = Objects.requireNonNull(turn, "turn");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("userMessageId", accepted.userMessageId().toString());
        payload.put("interactionMode", accepted.interactionMode() == null
                ? "UNKNOWN"
                : accepted.interactionMode().name());
        payload.put("contentHash", sha256(accepted.userContent()));
        payload.put("sourceBindingEnabled", accepted.sourceContext().registryApplied());
        return writer.append(command(
                        accepted,
                        ownerUserId,
                        eventId(journalId(accepted), "TURN_ACCEPTED"),
                        "turn-accepted-v1",
                        TurnJournalAppendCommand.Kind.TURN_ACCEPTED,
                        null,
                        null,
                        null,
                        null,
                        TurnJournalAppendCommand.Visibility.PUBLIC,
                        payload
                ))
                .then();
    }

    @Override
    public Mono<Void> committed(
            SaveTurnCommand command,
            TurnWriteResult result,
            String ownerUserId
    ) {
        SaveTurnCommand saved = Objects.requireNonNull(command, "command");
        TurnWriteResult committed = Objects.requireNonNull(result, "result");
        AcceptedUserTurn accepted = saved.acceptedTurn();
        UUID runtimeRunId = runtimeRunId(saved.commitMode());
        Map<String, Object> assistantPayload = assistantPayload(saved, committed);
        UUID assistantEventId = eventId(
                journalId(accepted),
                "ASSISTANT_COMMITTED|" + committed.assistantMessageId()
        );
        Mono<Void> assistant = writer.append(command(
                        accepted,
                        ownerUserId,
                        assistantEventId,
                        "assistant-committed-v1:" + committed.assistantMessageId(),
                        TurnJournalAppendCommand.Kind.ASSISTANT_COMMITTED,
                        committed.outcome(),
                        saved.taskId(),
                        runtimeRunId,
                        committed.assistantMessageId(),
                        TurnJournalAppendCommand.Visibility.INTERNAL,
                        assistantPayload
                ))
                .then();
        if (!committed.outcome().terminal()) {
            return assistant;
        }
        Map<String, Object> terminalPayload = Map.of(
                "assistantEventId", assistantEventId.toString(),
                "assistantMessageId", committed.assistantMessageId().toString(),
                "outcome", committed.outcome().name()
        );
        Mono<Void> terminal = Mono.defer(() -> writer.append(command(
                        accepted,
                        ownerUserId,
                        eventId(
                                journalId(accepted),
                                "TURN_TERMINAL|" + committed.assistantMessageId()
                                        + "|" + committed.outcome().name()
                        ),
                        "turn-terminal-v1:" + committed.assistantMessageId(),
                        TurnJournalAppendCommand.Kind.TURN_TERMINAL,
                        committed.outcome(),
                        saved.taskId(),
                        runtimeRunId,
                        committed.assistantMessageId(),
                        TurnJournalAppendCommand.Visibility.PUBLIC,
                        terminalPayload
                )))
                .then();
        return assistant.then(terminal);
    }

    private TurnJournalAppendCommand command(
            AcceptedUserTurn accepted,
            String ownerUserId,
            UUID eventId,
            String idempotencyKey,
            TurnJournalAppendCommand.Kind kind,
            TurnOutcome outcome,
            UUID taskId,
            UUID runtimeRunId,
            UUID assistantMessageId,
            TurnJournalAppendCommand.Visibility visibility,
            Map<String, Object> payload
    ) {
        UUID journalId = journalId(accepted);
        return new TurnJournalAppendCommand(
                journalId,
                eventId,
                journalId,
                accepted.sessionId(),
                accepted.branchId(),
                accepted.turnId(),
                taskId,
                runtimeRunId,
                assistantMessageId,
                ownerUserId,
                idempotencyKey,
                kind,
                outcome,
                null,
                null,
                visibility,
                payload,
                timeSource.now()
        );
    }

    private UUID journalId(AcceptedUserTurn accepted) {
        return TurnJournalIdentity.canonicalIdForClientTurn(accepted.commandId());
    }

    private Map<String, Object> assistantPayload(
            SaveTurnCommand command,
            TurnWriteResult result
    ) {
        AssistantPayload assistant = command.assistant();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("taskId", command.taskId() == null ? "" : command.taskId().toString());
        payload.put("content", AgentRuntimeRedactor.redactText(assistant.content()));
        payload.put("contentHash", sha256(assistant.content()));
        payload.put("finalPromptHash", sha256(assistant.finalPrompt()));
        payload.put("workflowTrace", assistant.workflowTrace().stream()
                .map(AgentRuntimeRedactor::redactMap)
                .toList());
        payload.put("modelUsage", modelUsage(assistant.modelUsage()));
        payload.put("citations", result.sourceCitations().stream()
                .map(this::citation)
                .toList());
        if (command.commitMode() instanceof TurnCommitMode.Runtime runtime) {
            payload.put("evidenceIds", runtime.evidenceIds().stream().map(UUID::toString).toList());
        } else {
            payload.put("evidenceIds", List.of());
        }
        payload.put("outcome", result.outcome().name());
        return Map.copyOf(payload);
    }

    private UUID runtimeRunId(TurnCommitMode mode) {
        return mode instanceof TurnCommitMode.Runtime runtime
                && runtime.nativeTranscriptBacked()
                ? runtime.correlation().runId()
                : null;
    }

    private Map<String, Object> modelUsage(ModelUsage usage) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (usage.modelName() != null) result.put("modelName", usage.modelName());
        if (usage.inputTokens() != null) result.put("inputTokens", usage.inputTokens());
        if (usage.outputTokens() != null) result.put("outputTokens", usage.outputTokens());
        if (usage.totalTokens() != null) result.put("totalTokens", usage.totalTokens());
        if (usage.durationMs() != null) result.put("durationMs", usage.durationMs());
        return Map.copyOf(result);
    }

    private Map<String, Object> citation(SourceCitation citation) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (citation.sourceName() != null) result.put("sourceName", citation.sourceName());
        if (citation.textSnippet() != null) {
            result.put("textSnippet", AgentRuntimeRedactor.redactText(citation.textSnippet()));
        }
        if (citation.chunkId() != null) result.put("chunkId", citation.chunkId());
        if (citation.similarityScore() != null) result.put("similarityScore", citation.similarityScore());
        if (citation.metadata() != null) {
            result.put("metadata", AgentRuntimeRedactor.redactMap(citation.metadata()));
        }
        return Map.copyOf(result);
    }

    private UUID eventId(UUID journalId, String key) {
        return UUID.nameUUIDFromBytes(("turn-journal-event-v1|" + journalId + "|" + key)
                .getBytes(StandardCharsets.UTF_8));
    }

    private String sha256(String value) {
        try {
            byte[] bytes = (value == null ? "" : value).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
