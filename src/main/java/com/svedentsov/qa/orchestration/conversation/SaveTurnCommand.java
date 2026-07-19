package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.rag.domain.model.SourceCitation;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Single validated writer input for the assistant side of an accepted conversation turn. */
public record SaveTurnCommand(
        AcceptedUserTurn acceptedTurn,
        UUID taskId,
        AssistantPayload assistant,
        TurnCommitMode commitMode
) {

    public SaveTurnCommand {
        acceptedTurn = Objects.requireNonNull(acceptedTurn, "acceptedTurn");
        taskId = ConversationContractSupport.optionalId(taskId, "taskId");
        assistant = Objects.requireNonNull(assistant, "assistant");
        commitMode = Objects.requireNonNull(commitMode, "commitMode");
        validateRuntimeCoordinates(acceptedTurn, taskId, commitMode);
    }

    public static SaveTurnCommand conversation(
            AcceptedUserTurn acceptedTurn,
            UUID taskId,
            AssistantPayload assistant,
            List<SourceCitation> sourceCitations
    ) {
        return conversation(
                acceptedTurn,
                taskId,
                assistant,
                sourceCitations,
                TurnOutcome.SUCCEEDED
        );
    }

    public static SaveTurnCommand conversation(
            AcceptedUserTurn acceptedTurn,
            UUID taskId,
            AssistantPayload assistant,
            List<SourceCitation> sourceCitations,
            TurnOutcome outcome
    ) {
        return new SaveTurnCommand(
                acceptedTurn,
                taskId,
                assistant,
                new TurnCommitMode.Conversation(sourceCitations, outcome)
        );
    }

    public TurnOutcome outcome() {
        return commitMode.outcome();
    }

    public static SaveTurnCommand runtime(
            AcceptedUserTurn acceptedTurn,
            UUID taskId,
            AssistantPayload assistant,
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds,
            AgentRuntimeStatus runtimeStatus
    ) {
        return runtime(
                acceptedTurn,
                taskId,
                assistant,
                correlation,
                evidenceIds,
                runtimeStatus,
                true
        );
    }

    public static SaveTurnCommand runtime(
            AcceptedUserTurn acceptedTurn,
            UUID taskId,
            AssistantPayload assistant,
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds,
            AgentRuntimeStatus runtimeStatus,
            boolean nativeTranscriptBacked
    ) {
        return new SaveTurnCommand(
                acceptedTurn,
                taskId,
                assistant,
                new TurnCommitMode.Runtime(
                        correlation,
                        evidenceIds,
                        runtimeStatus,
                        nativeTranscriptBacked
                )
        );
    }

    static void validateRuntimeCoordinates(
            AcceptedUserTurn acceptedTurn,
            UUID taskId,
            TurnCommitMode commitMode
    ) {
        if (!(commitMode instanceof TurnCommitMode.Runtime runtime)) {
            return;
        }
        if (taskId == null) {
            throw new IllegalArgumentException("taskId is required for a runtime commit");
        }
        AgentRuntimeCorrelationIds ids = runtime.correlation();
        requireExact(ids.sessionId(), acceptedTurn.sessionId(), "session");
        requireExact(ids.branchId(), acceptedTurn.branchId(), "branch");
        requireExact(ids.turnId(), acceptedTurn.turnId(), "turn");
        requireExact(ids.taskId(), taskId, "task");
    }

    private static void requireExact(UUID actual, UUID expected, String coordinate) {
        if (!Objects.equals(actual, expected)) {
            throw new IllegalArgumentException(
                    "runtime correlation " + coordinate + " does not match accepted turn"
            );
        }
    }
}
