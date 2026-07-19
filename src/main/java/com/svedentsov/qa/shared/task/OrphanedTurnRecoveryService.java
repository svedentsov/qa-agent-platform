package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.assistant.contract.AssistantError;
import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantEventPayload;
import com.svedentsov.qa.assistant.contract.AssistantTurnOutcome;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.conversation.AssistantPayload;
import com.svedentsov.qa.orchestration.conversation.ModelUsage;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnWriter;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.stream.AssistantEventJournalRepository;
import com.svedentsov.qa.orchestration.stream.AssistantStreamNotWritableException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Restores a durable, retryable assistant outcome for user-only turns left by process loss. */
@Slf4j
@Service
class OrphanedTurnRecoveryService {

    static final String USER_MESSAGE =
            "Предыдущая генерация была прервана перезапуском сервера. Повторите запрос.";
    private static final String PROVENANCE = "task-orphan-startup-recovery";

    private final OrphanedTurnRecoveryRepository repository;
    private final TurnWriter turnWriter;
    private final AssistantEventJournalRepository eventJournalRepository;
    private final SecurityContextAccessor securityContextAccessor;

    OrphanedTurnRecoveryService(
            OrphanedTurnRecoveryRepository repository,
            TurnWriter turnWriter,
            AssistantEventJournalRepository eventJournalRepository,
            SecurityContextAccessor securityContextAccessor
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.turnWriter = Objects.requireNonNull(turnWriter, "turnWriter");
        this.eventJournalRepository = Objects.requireNonNull(eventJournalRepository, "eventJournalRepository");
        this.securityContextAccessor = Objects.requireNonNull(securityContextAccessor, "securityContextAccessor");
    }

    Mono<Boolean> recover(UUID taskId) {
        return repository.findForTask(Objects.requireNonNull(taskId, "taskId"))
                .flatMap(this::recoverCandidate)
                .defaultIfEmpty(false);
    }

    Mono<Long> recoverOutstanding() {
        return repository.findOutstanding(200)
                .concatMap(candidate -> recoverCandidate(candidate)
                        .onErrorResume(error -> {
                            log.warn(
                                    "Failed to recover orphaned assistant turn for task {}: {}",
                                    candidate.taskId(),
                                    error.getClass().getSimpleName()
                            );
                            return Mono.just(false);
                        }))
                .filter(Boolean::booleanValue)
                .count();
    }

    private Mono<Boolean> recoverCandidate(OrphanedTurnRecoveryCandidate candidate) {
        SaveTurnCommand command = command(candidate);
        RequestIdentity identity = RequestIdentity.serverFixed(
                candidate.ownerUsername(),
                candidate.actorUserId(),
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );
        return securityContextAccessor.runAs(identity, turnWriter.save(command))
                .then(terminalizeWireStream(candidate))
                .thenReturn(true);
    }

    private SaveTurnCommand command(OrphanedTurnRecoveryCandidate candidate) {
        AcceptedUserTurn turn = new AcceptedUserTurn(
                candidate.sessionId(),
                candidate.userMessageId(),
                candidate.branchId(),
                candidate.turnId(),
                candidate.userContent(),
                candidate.interactionMode(),
                candidate.clientTurnId(),
                AcceptedTurnSourceContext.empty(false)
        );
        AssistantPayload assistant = new AssistantPayload(
                USER_MESSAGE,
                null,
                ModelUsage.empty(),
                List.of(Map.of(
                        "event", "runtime.recovered_after_restart",
                        "message", USER_MESSAGE,
                        "details", Map.of(
                                "runtimeStatus", AgentRuntimeStatus.FAILED.name(),
                                "recovery", "startup_orphan_reconciliation",
                                "taskId", candidate.taskId().toString()
                        )
                ))
        );
        if (candidate.runtimeRunId() == null) {
            return SaveTurnCommand.conversation(
                    turn,
                    candidate.taskId(),
                    assistant,
                    List.of(),
                    TurnOutcome.FAILED
            );
        }
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(candidate.sessionId()),
                        new AgentRuntimeCorrelationIds.BranchId(candidate.branchId()),
                        new AgentRuntimeCorrelationIds.TurnId(candidate.turnId())
                ),
                new AgentRuntimeCorrelationIds.TaskId(candidate.taskId()),
                new AgentRuntimeCorrelationIds.RunId(candidate.runtimeRunId()),
                null,
                null
        );
        return SaveTurnCommand.runtime(
                turn,
                candidate.taskId(),
                assistant,
                correlation,
                List.of(),
                AgentRuntimeStatus.FAILED
        );
    }

    private Mono<Void> terminalizeWireStream(OrphanedTurnRecoveryCandidate candidate) {
        AssistantError error = new AssistantError(
                AssistantErrorCode.DEPENDENCY_UNAVAILABLE,
                USER_MESSAGE,
                "orphan-recovery-" + candidate.taskId()
        );
        return eventJournalRepository.findByCommand(candidate.clientTurnId())
                .flatMap(cursor -> eventJournalRepository.append(
                        cursor,
                        candidate.sessionId(),
                        PROVENANCE,
                        "failed",
                        new AssistantEventPayload.Failed(error, AssistantTurnOutcome.FAILED),
                        true,
                        AssistantTurnOutcome.FAILED,
                        Map.of("recovery", "startup_orphan_reconciliation")
                ))
                .onErrorResume(AssistantStreamNotWritableException.class, ignored -> Mono.empty())
                .then();
    }
}
