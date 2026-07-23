package com.svedentsov.qa.orchestration.stream;

import com.svedentsov.qa.assistant.contract.AssistantError;
import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantEventPayload;
import com.svedentsov.qa.assistant.contract.AssistantQueryStep;
import com.svedentsov.qa.assistant.contract.AssistantSourceCitation;
import com.svedentsov.qa.assistant.contract.AssistantTurnOutcome;
import com.svedentsov.qa.orchestration.conversation.AssistantPayload;
import com.svedentsov.qa.orchestration.conversation.AssistantFailureDetails;
import com.svedentsov.qa.orchestration.conversation.ConversationStreamProjection;
import com.svedentsov.qa.orchestration.conversation.ModelUsage;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnWriteResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Writes the public SSE read model inside the same transaction as assistant/outcome/journal.
 * It is optional only when the command was executed through a non-streaming transport.
 */
@Component
class AssistantTurnStreamProjection implements ConversationStreamProjection {

    private static final int CONTENT_CHUNK_CHARACTERS = 80;
    private static final int MAX_CONTENT_CHUNKS = 256;

    private final AssistantEventJournalRepository repository;

    AssistantTurnStreamProjection(AssistantEventJournalRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    @Override
    public Mono<Void> committed(SaveTurnCommand command, TurnWriteResult result) {
        SaveTurnCommand saved = Objects.requireNonNull(command, "command");
        TurnWriteResult committed = Objects.requireNonNull(result, "result");
        return repository.findByCommand(saved.acceptedTurn().commandId())
                .flatMap(cursor -> {
                    if (cursor.terminal()) {
                        return Mono.empty();
                    }
                    return repository.hasEventType(cursor.streamId(), "completed")
                            .flatMap(hadCompletionBoundary -> appendProjection(
                                    cursor,
                                    saved,
                                    committed,
                                    hadCompletionBoundary
                            ));
                });
    }

    private Mono<Void> appendProjection(
            AssistantStreamCursor cursor,
            SaveTurnCommand command,
            TurnWriteResult result,
            boolean resumedAfterBoundary
    ) {
        Flux<AssistantEventPayload> optional = Flux.concat(
                content(cursor, command.assistant(), resumedAfterBoundary),
                trace(cursor, command.assistant()),
                sources(cursor, command.assistant(), result.sourceCitations()),
                statistics(cursor, command.assistant())
        );
        return optional.concatMap(payload -> append(
                        cursor,
                        command,
                        payload,
                        false,
                        AssistantTurnOutcome.PARTIAL
                ))
                .then(Mono.defer(() -> appendTerminal(cursor, command, result)))
                .then();
    }

    private Mono<AssistantJournalEvent> appendTerminal(
            AssistantStreamCursor cursor,
            SaveTurnCommand command,
            TurnWriteResult result
    ) {
        AssistantEventPayload payload = terminalPayload(command, result);
        AssistantFailureDetails failure = command.assistant().failureDetails();
        if (payload instanceof AssistantEventPayload.Failed && failure != null) {
            return repository.append(
                    cursor,
                    command.acceptedTurn().sessionId(),
                    "TURN_JOURNAL",
                    eventType(payload),
                    payload,
                    result.outcome().terminal(),
                    contractOutcome(result.outcome()),
                    failure.technicalDiagnostics()
            );
        }
        return append(
                cursor,
                command,
                payload,
                result.outcome().terminal(),
                contractOutcome(result.outcome())
        );
    }

    private Flux<AssistantEventPayload> content(
            AssistantStreamCursor cursor,
            AssistantPayload assistant,
        boolean resumedAfterBoundary
    ) {
        if (resumedAfterBoundary) {
            return contentPayloads(assistant.content());
        }
        return repository.hasEventType(cursor.streamId(), "content")
                .flatMapMany(exists -> exists
                        ? Flux.empty()
                        : contentPayloads(assistant.content()));
    }

    /**
     * Persist transport-sized content envelopes rather than one monolithic payload. Every chunk
     * gets its own durable sequence/event id, so a disconnected SSE client can resume after the
     * last content it actually received without duplicating or skipping the remainder.
     */
    private Flux<AssistantEventPayload> contentPayloads(String content) {
        String redacted = AgentRuntimeRedactor.redactText(content);
        if (redacted.isEmpty()) {
            return Flux.just(new AssistantEventPayload.Content(""));
        }
        int chunkCharacters = Math.max(
                CONTENT_CHUNK_CHARACTERS,
                (redacted.length() + MAX_CONTENT_CHUNKS - 1) / MAX_CONTENT_CHUNKS
        );
        List<AssistantEventPayload> chunks = new ArrayList<>();
        int start = 0;
        while (start < redacted.length()) {
            int end = Math.min(redacted.length(), start + chunkCharacters);
            if (end < redacted.length()
                    && Character.isHighSurrogate(redacted.charAt(end - 1))
                    && Character.isLowSurrogate(redacted.charAt(end))) {
                end--;
            }
            chunks.add(new AssistantEventPayload.Content(redacted.substring(start, end)));
            start = end;
        }
        return Flux.fromIterable(chunks);
    }

    private Flux<AssistantEventPayload> trace(
            AssistantStreamCursor cursor,
            AssistantPayload assistant
    ) {
        if (assistant.workflowTrace().isEmpty()) {
            return Flux.empty();
        }
        return repository.hasEventType(cursor.streamId(), "trace")
                .flatMapMany(exists -> exists
                        ? Flux.empty()
                        : Flux.just(new AssistantEventPayload.Trace(
                                "turn_committed",
                                "Durable workflow trace",
                                "The committed assistant trace is available.",
                                Map.of("events", assistant.workflowTrace().stream()
                                        .map(AgentRuntimeRedactor::redactMap)
                                        .toList())
                        )));
    }

    private Flux<AssistantEventPayload> sources(
            AssistantStreamCursor cursor,
            AssistantPayload assistant,
            List<SourceCitation> citations
    ) {
        if (citations == null || citations.isEmpty()) {
            return Flux.empty();
        }
        return repository.hasEventType(cursor.streamId(), "sources")
                .flatMapMany(exists -> exists
                        ? Flux.empty()
                        : Flux.just(new AssistantEventPayload.Sources(
                                citations.stream().map(this::citation).toList(),
                                List.<AssistantQueryStep>of(),
                                assistant.finalPrompt() == null ? "" : assistant.finalPrompt()
                        )));
    }

    private Flux<AssistantEventPayload> statistics(
            AssistantStreamCursor cursor,
            AssistantPayload assistant
    ) {
        ModelUsage usage = assistant.modelUsage();
        boolean present = usage.modelName() != null
                || usage.totalTokens() != null
                || usage.durationMs() != null;
        if (!present) {
            return Flux.empty();
        }
        return repository.hasEventType(cursor.streamId(), "statistics")
                .flatMapMany(exists -> exists
                        ? Flux.empty()
                        : Flux.just(new AssistantEventPayload.Statistics(
                                usage.modelName(),
                                usage.totalTokens(),
                                usage.durationMs(),
                                tokensPerSecond(usage),
                                usage.totalTokens() != null
                        )));
    }

    private Mono<AssistantJournalEvent> append(
            AssistantStreamCursor cursor,
            SaveTurnCommand command,
            AssistantEventPayload payload,
            boolean terminal,
            AssistantTurnOutcome outcome
    ) {
        return repository.append(
                cursor,
                command.acceptedTurn().sessionId(),
                "TURN_JOURNAL",
                eventType(payload),
                payload,
                terminal,
                outcome
        );
    }

    private AssistantEventPayload terminalPayload(
            SaveTurnCommand command,
            TurnWriteResult result
    ) {
        TurnOutcome outcome = result.outcome();
        AssistantTurnOutcome contract = contractOutcome(outcome);
        AssistantFailureDetails failure = command.assistant().failureDetails();
        if (failure != null) {
            return new AssistantEventPayload.Failed(failure.publicError(), contract);
        }
        return switch (outcome) {
            case FAILED -> failed(AssistantErrorCode.INTERNAL_FAILURE, "Assistant execution failed.", contract, command);
            case BLOCKED -> failed(
                    AssistantErrorCode.POLICY_DENIED,
                    AgentRuntimeRedactor.redactText(command.assistant().content()),
                    contract,
                    command
            );
            case PROVIDER_ERROR -> failed(AssistantErrorCode.PROVIDER_FAILURE, "Assistant provider failed.", contract, command);
            case TIMED_OUT -> failed(AssistantErrorCode.TIMEOUT, "Assistant execution timed out.", contract, command);
            default -> new AssistantEventPayload.Completed(
                    "Turn committed with outcome " + outcome.name() + ".",
                    contract
            );
        };
    }

    private AssistantEventPayload.Failed failed(
            AssistantErrorCode code,
            String message,
            AssistantTurnOutcome outcome,
            SaveTurnCommand command
    ) {
        return new AssistantEventPayload.Failed(
                new AssistantError(
                        code,
                        message,
                        "turn-journal-" + command.acceptedTurn().commandId()
                ),
                outcome
        );
    }

    private AssistantSourceCitation citation(SourceCitation source) {
        return new AssistantSourceCitation(
                source.sourceName(),
                AgentRuntimeRedactor.redactText(source.textSnippet()),
                source.metadata() == null ? Map.of() : AgentRuntimeRedactor.redactMap(source.metadata()),
                source.chunkId(),
                source.similarityScore() == null ? null : source.similarityScore().doubleValue()
        );
    }

    private AssistantTurnOutcome contractOutcome(TurnOutcome outcome) {
        return AssistantTurnOutcome.valueOf(outcome.name());
    }

    private double tokensPerSecond(ModelUsage usage) {
        if (usage.totalTokens() == null || usage.durationMs() == null || usage.durationMs() <= 0) {
            return 0.0;
        }
        return usage.totalTokens() / (usage.durationMs() / 1_000.0);
    }

    private String eventType(AssistantEventPayload payload) {
        return switch (payload) {
            case AssistantEventPayload.Content ignored -> "content";
            case AssistantEventPayload.Sources ignored -> "sources";
            case AssistantEventPayload.Statistics ignored -> "statistics";
            case AssistantEventPayload.Trace ignored -> "trace";
            case AssistantEventPayload.Completed ignored -> "completed";
            case AssistantEventPayload.Failed ignored -> "failed";
            default -> throw new IllegalArgumentException(
                    "Unsupported canonical stream projection payload: " + payload.getClass().getSimpleName()
            );
        };
    }
}
