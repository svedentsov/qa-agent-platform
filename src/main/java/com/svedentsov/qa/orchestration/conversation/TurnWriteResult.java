package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Canonical coordinates and authority committed by a {@code TurnWriter}. */
public record TurnWriteResult(
        UUID assistantMessageId,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID taskId,
        TurnCommitMode commitMode,
        List<SourceCitation> sourceCitations
) {

    public TurnOutcome outcome() {
        return commitMode.outcome();
    }

    public TurnWriteResult {
        assistantMessageId = ConversationContractSupport.requireId(
                assistantMessageId,
                "assistantMessageId"
        );
        sessionId = ConversationContractSupport.requireId(sessionId, "sessionId");
        branchId = ConversationContractSupport.requireId(branchId, "branchId");
        turnId = ConversationContractSupport.requireId(turnId, "turnId");
        taskId = ConversationContractSupport.optionalId(taskId, "taskId");
        commitMode = Objects.requireNonNull(commitMode, "commitMode");
        sourceCitations = ConversationContractSupport.immutableList(
                sourceCitations,
                "sourceCitations"
        );

        if (commitMode instanceof TurnCommitMode.Runtime runtime) {
            SaveTurnCommand.validateRuntimeCoordinates(
                    new AcceptedUserTurn(
                            sessionId,
                            turnId,
                            branchId,
                            turnId,
                            "",
                            (AssistantInteractionMode) null
                    ),
                    taskId,
                    runtime
            );
        }
    }

    public static TurnWriteResult from(SaveTurnCommand command, UUID assistantMessageId) {
        SaveTurnCommand saved = Objects.requireNonNull(command, "command");
        List<SourceCitation> citations = saved.commitMode() instanceof TurnCommitMode.Conversation conversation
                ? conversation.sourceCitations()
                : List.of();
        return from(saved, assistantMessageId, citations);
    }

    /**
     * Builds a result with the citations actually committed by the writer. For runtime commits the
     * supplied list must be the projection produced from the selected Evidence Ledger records.
     */
    public static TurnWriteResult from(
            SaveTurnCommand command,
            UUID assistantMessageId,
            List<SourceCitation> committedSourceCitations
    ) {
        SaveTurnCommand saved = Objects.requireNonNull(command, "command");
        AcceptedUserTurn accepted = saved.acceptedTurn();
        return new TurnWriteResult(
                assistantMessageId,
                accepted.sessionId(),
                accepted.branchId(),
                accepted.turnId(),
                saved.taskId(),
                saved.commitMode(),
                committedSourceCitations
        );
    }
}
