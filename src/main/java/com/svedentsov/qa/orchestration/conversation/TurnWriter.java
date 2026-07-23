package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.assistant.contract.AssistantRuntimeStatus;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.chat.mappers.ChatHistoryMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeAssistantPersistenceService;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The sole assistant-message write boundary. It commits an ordinary conversation answer or an
 * Evidence-Ledger-authorized runtime answer and returns only after the surrounding transaction
 * has persisted the message, citations, outcome and projection outbox rows.
 */
@Service
public class TurnWriter {

    private final ConversationSessionService sessionService;
    private final ChatSessionService chatSessionService;
    private final ChatMessageRepository messageRepository;
    private final ChatHistoryMapper historyMapper;
    private final AgentRuntimeAssistantPersistenceService runtimePersistenceService;
    private final ConversationJournal conversationJournal;
    private final ConversationStreamProjection streamProjection;
    private final ObjectMapper objectMapper;

    public TurnWriter(
            ConversationSessionService sessionService,
            ChatSessionService chatSessionService,
            ChatMessageRepository messageRepository,
            ChatHistoryMapper historyMapper,
            AgentRuntimeAssistantPersistenceService runtimePersistenceService,
            ConversationJournal conversationJournal,
            ConversationStreamProjection streamProjection,
            ObjectMapper objectMapper
    ) {
        this.sessionService = Objects.requireNonNull(sessionService, "sessionService");
        this.chatSessionService = Objects.requireNonNull(chatSessionService, "chatSessionService");
        this.messageRepository = Objects.requireNonNull(messageRepository, "messageRepository");
        this.historyMapper = Objects.requireNonNull(historyMapper, "historyMapper");
        this.runtimePersistenceService = Objects.requireNonNull(
                runtimePersistenceService,
                "runtimePersistenceService"
        );
        this.conversationJournal = Objects.requireNonNull(conversationJournal, "conversationJournal");
        this.streamProjection = Objects.requireNonNull(streamProjection, "streamProjection");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    @Transactional
    public Mono<TurnWriteResult> save(SaveTurnCommand command) {
        Objects.requireNonNull(command, "command");
        AcceptedUserTurn accepted = command.acceptedTurn();
        return sessionService.findAndVerifyOwnership(accepted.sessionId())
                .flatMap(session -> commit(command, assistantMessage(command))
                        .flatMap(saved -> {
                            TurnWriteResult result = TurnWriteResult.from(
                                    command,
                                    saved.message().getId(),
                                    saved.sourceCitations()
                            );
                            return conversationJournal.committed(
                                            command,
                                            result,
                                            session.getUserName()
                                    )
                                    .then(streamProjection.committed(command, result))
                                    .thenReturn(saved);
                        }))
                .flatMap(saved -> chatSessionService.recordAssistantBranchCompatibility(
                                accepted.sessionId(),
                                accepted.userMessageId(),
                                saved.message().getId()
                        )
                        .thenReturn(TurnWriteResult.from(
                                command,
                                saved.message().getId(),
                                saved.sourceCitations()
                        )));
    }

    private Mono<SavedMessage> commit(SaveTurnCommand command, ChatMessage assistant) {
        if (command.commitMode() instanceof TurnCommitMode.Runtime runtime) {
            return runtimePersistenceService.save(
                            assistant,
                            runtime.correlation(),
                            runtime.evidenceIds()
                    )
                    .map(saved -> new SavedMessage(saved.message(), saved.sourceCitations()));
        }
        TurnCommitMode.Conversation conversation = (TurnCommitMode.Conversation) command.commitMode();
        assistant.setSourceCitations(conversation.sourceCitations());
        return messageRepository.save(assistant)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "ASSISTANT turn persistence returned no row"
                )))
                .map(saved -> new SavedMessage(saved, conversation.sourceCitations()));
    }

    private ChatMessage assistantMessage(SaveTurnCommand command) {
        AcceptedUserTurn accepted = command.acceptedTurn();
        AssistantPayload payload = command.assistant();
        ChatMessage message = historyMapper.toChatMessageEntity(
                accepted.sessionId(),
                MessageRole.ASSISTANT,
                payload.content(),
                accepted.userMessageId(),
                command.taskId(),
                payload.finalPrompt()
        );
        message.setBranchId(accepted.branchId());
        message.setTurnId(accepted.turnId());
        message.setInteractionMode(accepted.interactionMode());
        message.setWorkflowTrace(traceJson(payload.workflowTrace()));
        ModelUsage usage = payload.modelUsage();
        message.setModelName(usage.modelName());
        message.setTotalTokens(usage.totalTokens());
        message.setDurationMs(usage.durationMs());
        if (command.commitMode() instanceof TurnCommitMode.Runtime runtime) {
            message.setRuntimeStatus(AssistantRuntimeStatus.valueOf(runtime.runtimeStatus().name()));
        } else {
            message.setRuntimeStatus(conversationRuntimeStatus(command.outcome()));
        }
        return message;
    }

    private AssistantRuntimeStatus conversationRuntimeStatus(TurnOutcome outcome) {
        if (outcome == null || outcome == TurnOutcome.SUCCEEDED) {
            return null;
        }
        return switch (outcome) {
            case FAILED, BLOCKED -> AssistantRuntimeStatus.FAILED;
            case SKIPPED, PARTIAL -> AssistantRuntimeStatus.INCOMPLETE;
            case TIMED_OUT -> AssistantRuntimeStatus.TIMEOUT;
            case CANCELLED -> AssistantRuntimeStatus.CANCELLED;
            case PENDING_APPROVAL -> AssistantRuntimeStatus.PENDING_APPROVAL;
            case CONTROLLED_STOP -> AssistantRuntimeStatus.CONTROLLED_STOP;
            case PROVIDER_ERROR -> AssistantRuntimeStatus.PROVIDER_ERROR;
            case BUDGET_EXHAUSTED -> AssistantRuntimeStatus.BUDGET_EXHAUSTED;
            case SUCCEEDED -> null;
        };
    }

    private Json traceJson(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return null;
        }
        try {
            List<Map<String, Object>> redacted = trace.stream()
                    .map(AgentRuntimeRedactor::redactMap)
                    .toList();
            return Json.of(objectMapper.writeValueAsString(redacted));
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Unable to serialize the workflow trace", error);
        }
    }

    private record SavedMessage(
            ChatMessage message,
            List<com.svedentsov.qa.rag.domain.model.SourceCitation> sourceCitations
    ) {
        private SavedMessage {
            Objects.requireNonNull(message, "message");
            sourceCitations = List.copyOf(sourceCitations == null ? List.of() : sourceCitations);
        }
    }
}
