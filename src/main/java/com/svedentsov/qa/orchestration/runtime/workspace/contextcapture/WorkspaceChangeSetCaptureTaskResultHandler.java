package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoard;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardRepository;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionResultHandler;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskResultPersistenceException;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.CompleteWorkspaceStepUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionContracts;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.*;

@Component
final class WorkspaceChangeSetCaptureTaskResultHandler
        implements AgentTaskExecutionResultHandler {

    private final AgentTaskBoardRepository boardRepository;
    private final AgentTaskBoardService boardService;
    private final WorkspaceExecutionArtifactStore artifactStore;
    private final CompleteWorkspaceStepUseCase completeStep;
    private final WorkspaceChangeSetCaptureArtifactCodec artifacts;
    private final ObjectMapper objectMapper;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;

    WorkspaceChangeSetCaptureTaskResultHandler(
            AgentTaskBoardRepository boardRepository,
            AgentTaskBoardService boardService,
            WorkspaceExecutionArtifactStore artifactStore,
            CompleteWorkspaceStepUseCase completeStep,
            WorkspaceChangeSetCaptureArtifactCodec artifacts,
            ObjectMapper objectMapper,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.boardRepository = Objects.requireNonNull(boardRepository, "boardRepository");
        this.boardService = Objects.requireNonNull(boardService, "boardService");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        this.completeStep = Objects.requireNonNull(completeStep, "completeStep");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    @Override
    public boolean supports(AgentTask task) {
        String payload = task == null ? null : task.getInputPayload();
        return payload != null && payload.contains(TASK_SCHEMA);
    }

    @Override
    public Mono<AgentTask> persistResult(
            AgentTask task,
            String workerId,
            Long fencingToken,
            AgentRuntimeResult result,
            Map<String, Object> resultPayload
    ) {
        if (result != null && result.completed()) {
            return persist(task, workerId, fencingToken,
                    WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, 0,
                    CHANGE_SET_ARTIFACT_TYPE, result.finalAnswer());
        }
        WorkspaceExecutionContracts.StepOutcome outcome = outcome(result);
        return persist(task, workerId, fencingToken, outcome, 1,
                FAILURE_ARTIFACT_TYPE,
                artifacts.failure("CONTEXT_CAPTURE_RUNTIME_" + outcome.name()));
    }

    @Override
    public Mono<AgentTask> persistFailure(
            AgentTask task,
            String workerId,
            Long fencingToken,
            Throwable failure,
            Map<String, Object> failurePayload
    ) {
        return persist(task, workerId, fencingToken,
                WorkspaceExecutionContracts.StepOutcome.FAILED, 1,
                FAILURE_ARTIFACT_TYPE, artifacts.failure(failureCode(failure)));
    }

    private Mono<AgentTask> persist(
            AgentTask task,
            String workerId,
            Long fencingToken,
            WorkspaceExecutionContracts.StepOutcome outcome,
            int exitCode,
            String artifactType,
            String payloadJson
    ) {
        return Mono.defer(() -> {
            if (task == null || task.getId() == null || task.getBoardId() == null
                    || workerId == null || workerId.isBlank() || fencingToken == null) {
                return Mono.error(new IllegalArgumentException(
                        "Context capture task, worker, board and fencing token are required"));
            }
            WorkspaceChangeSetCaptureTaskEnvelope envelope =
                    WorkspaceChangeSetCaptureTaskEnvelope.parse(objectMapper, task);
            String exactPayload = outcome == WorkspaceExecutionContracts.StepOutcome.SUCCEEDED
                    ? artifacts.verifySuccess(envelope, payloadJson).payloadJson()
                    : payloadJson;
            return boardRepository.findById(task.getBoardId())
                    .switchIfEmpty(Mono.error(new IllegalArgumentException(
                            "Context capture task board is absent")))
                    .flatMap(board -> persistWithBoard(
                            task, board, envelope, workerId, fencingToken,
                            outcome, exitCode, artifactType, exactPayload));
        }).onErrorMap(error -> error instanceof AgentTaskResultPersistenceException
                ? error : new AgentTaskResultPersistenceException(
                "Verified context capture result was not committed", error));
    }

    private Mono<AgentTask> persistWithBoard(
            AgentTask task,
            AgentTaskBoard board,
            WorkspaceChangeSetCaptureTaskEnvelope envelope,
            String workerId,
            long fencingToken,
            WorkspaceExecutionContracts.StepOutcome outcome,
            int exitCode,
            String artifactType,
            String payloadJson
    ) {
        WorkspaceExecutionContracts.Scope scope = scope(board, envelope);
        return artifactStore.store(new WorkspaceExecutionArtifactStore.StoreCommand(
                        idSource.next("workspace-context-capture-artifact"),
                        envelope.workspaceId(), task.getBoardId(), envelope.runId(),
                        envelope.stepId(), task.getId(), scope, artifactType,
                        payloadJson, timeSource.now()))
                .flatMap(stored -> completeStep.completeContextCapture(
                        new WorkspaceExecutionContracts.WorkerReceipt(
                                idSource.next("workspace-context-capture-receipt"),
                                envelope.workspaceId(), task.getBoardId(), envelope.runId(),
                                envelope.stepId(), task.getId(), workerId, fencingToken,
                                CAPABILITY_ID, CAPABILITY_VERSION, envelope.inputHash(),
                                stored.contentHash(), outcome, exitCode, List.of(stored.claim())),
                        scope))
                .then(boardService.getTask(task.getId()));
    }

    private WorkspaceExecutionContracts.Scope scope(
            AgentTaskBoard board,
            WorkspaceChangeSetCaptureTaskEnvelope envelope
    ) {
        if (board.getTenantId() == null || board.getProjectId() == null
                || board.getSessionId() == null || board.getWorkspaceId() == null
                || !board.getTenantId().equals(envelope.scope().tenantId())
                || !board.getProjectId().equals(envelope.scope().projectId())
                || !board.getSessionId().equals(envelope.scope().sessionId())
                || !board.getWorkspaceId().equals(envelope.workspaceId().toString())) {
            throw new SecurityException("CONTEXT_CAPTURE_TASK_BOARD_SCOPE_MISMATCH");
        }
        return new WorkspaceExecutionContracts.Scope(
                board.getTenantId(), board.getProjectId(), board.getSessionId());
    }

    private WorkspaceExecutionContracts.StepOutcome outcome(AgentRuntimeResult result) {
        AgentRuntimeStatus status = result == null ? AgentRuntimeStatus.FAILED : result.status();
        return switch (status) {
            case CANCELLED -> WorkspaceExecutionContracts.StepOutcome.CANCELLED;
            case TIMEOUT -> WorkspaceExecutionContracts.StepOutcome.TIMED_OUT;
            default -> WorkspaceExecutionContracts.StepOutcome.FAILED;
        };
    }

    private String failureCode(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof AgentTaskExecutionHandler.Failure coded) {
                return artifacts.safeFailureCode(coded.failureCode());
            }
            current = current.getCause();
        }
        return "CONTEXT_CAPTURE_FAILED";
    }
}
