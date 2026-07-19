package com.svedentsov.qa.orchestration.runtime.checkpoint;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.conversation.ConversationSessionService;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeNativeRunRecord;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeNativeRunStatus;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeRecoveryOutcome;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptException;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptFailureCode;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptOperations;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Manual entry point for the same fenced native-transcript recovery protocol used at startup.
 * Chat workflow traces are compatibility read models only: they can establish the owning session,
 * but they can never manufacture a new run, assistant answer, or successful task transition.
 */
@Service
public class AgentRuntimeCheckpointResumeService {

    private final ChatMessageRepository chatMessageRepository;
    private final ConversationSessionService conversationSessionService;
    private final AgentRuntimeTranscriptService transcriptService;
    private final AgentRuntimeTranscriptOperations transcriptOperations;

    public AgentRuntimeCheckpointResumeService(
            ChatMessageRepository chatMessageRepository,
            ConversationSessionService conversationSessionService,
            AgentRuntimeTranscriptService transcriptService,
            AgentRuntimeTranscriptOperations transcriptOperations
    ) {
        this.chatMessageRepository = Objects.requireNonNull(chatMessageRepository, "chatMessageRepository");
        this.conversationSessionService = Objects.requireNonNull(
                conversationSessionService,
                "conversationSessionService"
        );
        this.transcriptService = Objects.requireNonNull(transcriptService, "transcriptService");
        this.transcriptOperations = Objects.requireNonNull(transcriptOperations, "transcriptOperations");
    }

    public Mono<AgentRuntimeCheckpointResumeResponse> resume(UUID taskId, String actor) {
        if (taskId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID задачи."));
        }
        return chatMessageRepository.findTopByTaskIdAndRoleOrderByCreatedAtDesc(
                        taskId,
                        MessageRole.ASSISTANT
                )
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "Для задачи не найдено сообщение ассистента: " + taskId
                )))
                .flatMap(message -> conversationSessionService
                        .findAndVerifyOwnership(message.getSessionId())
                        .then(Mono.defer(() -> exactRecoverableRun(taskId, message.getSessionId())))
                        .flatMap(run -> transcriptOperations.recoverOne(
                                        run.runId(),
                                        recoveryOwner(actor)
                                )
                                .map(outcome -> response(taskId, run.sessionId(), outcome))));
    }

    private Mono<AgentRuntimeNativeRunRecord> exactRecoverableRun(UUID taskId, UUID sessionId) {
        if (!transcriptService.enabled()) {
            return Mono.error(failure(
                    AgentRuntimeTranscriptFailureCode.TRANSCRIPT_DISABLED,
                    "Durable native transcript recovery is disabled; a chat trace cannot be resumed safely."
            ));
        }
        return transcriptService.findRunsByTask(taskId)
                .filter(run -> Objects.equals(run.sessionId(), sessionId))
                .collectList()
                .flatMap(this::selectRecoverableRun);
    }

    private Mono<AgentRuntimeNativeRunRecord> selectRecoverableRun(
            List<AgentRuntimeNativeRunRecord> runs
    ) {
        List<AgentRuntimeNativeRunRecord> recoverable = runs.stream()
                .filter(run -> run.status() == AgentRuntimeNativeRunStatus.RUNNING
                        || run.status() == AgentRuntimeNativeRunStatus.RESUME_PENDING)
                .toList();
        if (recoverable.size() == 1) {
            return Mono.just(recoverable.getFirst());
        }
        if (recoverable.size() > 1) {
            return Mono.error(failure(
                    AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                    "Task has more than one recoverable native run."
            ));
        }
        AgentRuntimeNativeRunRecord manual = runs.stream()
                .filter(run -> run.status() == AgentRuntimeNativeRunStatus.RECOVERY_ACTION_REQUIRED)
                .findFirst()
                .orElse(null);
        if (manual != null) {
            return Mono.error(failure(
                    AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED,
                    "The durable run requires explicit manual resolution and cannot be auto-resumed."
            ));
        }
        return Mono.error(failure(
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                "No active durable native run is available for recovery."
        ));
    }

    private AgentRuntimeCheckpointResumeResponse response(
            UUID taskId,
            UUID sessionId,
            AgentRuntimeRecoveryOutcome outcome
    ) {
        boolean resumed = outcome.runtimeStatus() != null && outcome.failureCode() == null;
        String answer = resumed
                ? "Durable run recovery finished with outcome " + outcome.runtimeStatus().name() + "."
                : "Durable run was not auto-resumed; manual recovery is required.";
        return new AgentRuntimeCheckpointResumeResponse(
                taskId,
                sessionId,
                outcome.durableStatus().name(),
                answer,
                "native-run:" + outcome.runId(),
                resumed
        );
    }

    private String recoveryOwner(String actor) {
        String value = actor == null || actor.isBlank() ? "manual-checkpoint-recovery" : actor.trim();
        return value.length() <= 255 ? value : value.substring(0, 255);
    }

    private AgentRuntimeTranscriptException failure(
            AgentRuntimeTranscriptFailureCode code,
            String message
    ) {
        return new AgentRuntimeTranscriptException(code, message);
    }
}
