package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoard;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardRepository;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskResultPersistenceException;
import com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetScmResolver.ResolvedChangeSet;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.CompleteWorkspaceStepUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionContracts;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkspaceChangeSetCaptureHandlerBoundaryTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final UUID WORKSPACE_ID = UUID.fromString("82000000-0000-0000-0000-000000000001");
    private static final UUID PROJECT_ID = UUID.fromString("82000000-0000-0000-0000-000000000002");
    private static final UUID SESSION_ID = UUID.fromString("82000000-0000-0000-0000-000000000003");
    private static final String INPUT_HASH = "a".repeat(64);

    @Test
    void resultHandlerDependenciesAndSupportDetectionAreFailClosed() {
        Dependencies d = dependencies();
        assertThatThrownBy(() -> handler(d.withBoardRepository(null)))
                .isInstanceOf(NullPointerException.class).hasMessage("boardRepository");
        assertThatThrownBy(() -> handler(d.withBoardService(null)))
                .isInstanceOf(NullPointerException.class).hasMessage("boardService");
        assertThatThrownBy(() -> handler(d.withArtifactStore(null)))
                .isInstanceOf(NullPointerException.class).hasMessage("artifactStore");
        assertThatThrownBy(() -> handler(d.withCompleteStep(null)))
                .isInstanceOf(NullPointerException.class).hasMessage("completeStep");
        assertThatThrownBy(() -> handler(d.withArtifacts(null)))
                .isInstanceOf(NullPointerException.class).hasMessage("artifacts");
        assertThatThrownBy(() -> handler(d.withObjectMapper(null)))
                .isInstanceOf(NullPointerException.class).hasMessage("objectMapper");
        assertThatThrownBy(() -> handler(d.withTimeSource(null)))
                .isInstanceOf(NullPointerException.class).hasMessage("timeSource");
        assertThatThrownBy(() -> handler(d.withIdSource(null)))
                .isInstanceOf(NullPointerException.class).hasMessage("idSource");

        WorkspaceChangeSetCaptureTaskResultHandler handler = handler(d);
        assertThat(handler.supports(null)).isFalse();
        assertThat(handler.supports(new AgentTask())).isFalse();
        AgentTask other = new AgentTask();
        other.setInputPayload("{}");
        assertThat(handler.supports(other)).isFalse();
        AgentTask supported = new AgentTask();
        supported.setInputPayload("prefix " + TASK_SCHEMA + " suffix");
        assertThat(handler.supports(supported)).isTrue();
    }

    @Test
    void resultPersistenceRejectsEveryMissingLeaseCoordinateBeforeSideEffects() {
        WorkspaceChangeSetCaptureTaskResultHandler handler = handler(dependencies());
        AgentRuntimeResult completed = result(AgentRuntimeStatus.COMPLETED, "{}");
        assertPersistenceFailure(() -> handler.persistResult(null, "worker", 1L, completed, Map.of()).block());

        AgentTask task = validTask();
        UUID id = task.getId();
        UUID boardId = task.getBoardId();
        task.setId(null);
        assertPersistenceFailure(() -> handler.persistFailure(task, "worker", 1L,
                new IllegalStateException("failure"), Map.of()).block());
        task.setId(id);
        task.setBoardId(null);
        assertPersistenceFailure(() -> handler.persistFailure(task, "worker", 1L,
                new IllegalStateException("failure"), Map.of()).block());
        task.setBoardId(boardId);
        assertPersistenceFailure(() -> handler.persistFailure(task, null, 1L,
                new IllegalStateException("failure"), Map.of()).block());
        assertPersistenceFailure(() -> handler.persistFailure(task, " ", 1L,
                new IllegalStateException("failure"), Map.of()).block());
        assertPersistenceFailure(() -> handler.persistFailure(task, "worker", null,
                new IllegalStateException("failure"), Map.of()).block());
    }

    @Test
    void outcomeAndFailureCodeProjectionCoverEveryTerminalCategoryAndCauseDepth() throws Exception {
        Dependencies d = dependencies();
        WorkspaceChangeSetCaptureTaskResultHandler handler = handler(d);
        assertThat(invoke(handler, "outcome", new Class<?>[]{AgentRuntimeResult.class}, (Object) null))
                .isEqualTo(WorkspaceExecutionContracts.StepOutcome.FAILED);
        assertThat(invoke(handler, "outcome", new Class<?>[]{AgentRuntimeResult.class},
                result(AgentRuntimeStatus.CANCELLED, "cancelled")))
                .isEqualTo(WorkspaceExecutionContracts.StepOutcome.CANCELLED);
        assertThat(invoke(handler, "outcome", new Class<?>[]{AgentRuntimeResult.class},
                result(AgentRuntimeStatus.TIMEOUT, "timeout")))
                .isEqualTo(WorkspaceExecutionContracts.StepOutcome.TIMED_OUT);
        assertThat(invoke(handler, "outcome", new Class<?>[]{AgentRuntimeResult.class},
                result(AgentRuntimeStatus.FAILED, "failed")))
                .isEqualTo(WorkspaceExecutionContracts.StepOutcome.FAILED);

        CodedFailure coded = new CodedFailure("CODED_FAILURE");
        assertThat(invoke(handler, "failureCode", new Class<?>[]{Throwable.class}, coded))
                .isEqualTo("CODED_FAILURE");
        assertThat(invoke(handler, "failureCode", new Class<?>[]{Throwable.class},
                new IllegalStateException("outer", coded)))
                .isEqualTo("CODED_FAILURE");
        assertThat(invoke(handler, "failureCode", new Class<?>[]{Throwable.class},
                new IllegalStateException("uncoded")))
                .isEqualTo("CONTEXT_CAPTURE_FAILED");
        assertThat(invoke(handler, "failureCode", new Class<?>[]{Throwable.class}, (Object) null))
                .isEqualTo("CONTEXT_CAPTURE_FAILED");
    }

    @Test
    void boardScopeRequiresEveryCoordinateAndExactEnvelopeBinding() throws Exception {
        WorkspaceChangeSetCaptureTaskResultHandler handler = handler(dependencies());
        WorkspaceChangeSetCaptureTaskEnvelope envelope =
                WorkspaceChangeSetCaptureTaskEnvelope.parse(MAPPER, validTask());
        AgentTaskBoard board = board();
        assertThat(invokeScope(handler, board, envelope).tenantId()).isEqualTo("tenant-a");

        board.setTenantId(null);
        assertScopeRejected(handler, board, envelope);
        board = board();
        board.setProjectId(null);
        assertScopeRejected(handler, board, envelope);
        board = board();
        board.setSessionId(null);
        assertScopeRejected(handler, board, envelope);
        board = board();
        board.setWorkspaceId(null);
        assertScopeRejected(handler, board, envelope);
        board = board();
        board.setTenantId("other");
        assertScopeRejected(handler, board, envelope);
        board = board();
        board.setProjectId(UUID.randomUUID());
        assertScopeRejected(handler, board, envelope);
        board = board();
        board.setSessionId(UUID.randomUUID());
        assertScopeRejected(handler, board, envelope);
        board = board();
        board.setWorkspaceId(UUID.randomUUID().toString());
        assertScopeRejected(handler, board, envelope);
    }

    @Test
    void executionHandlerSupportsBothCanonicalJsonLayoutsAndEmitsWorkerPresence() {
        WorkspaceChangeSetScmResolver resolver = mock(WorkspaceChangeSetScmResolver.class);
        WorkspaceChangeSetCaptureArtifactCodec codec =
                new WorkspaceChangeSetCaptureArtifactCodec(MAPPER);
        assertThatThrownBy(() -> new WorkspaceChangeSetCaptureTaskExecutionHandler(null, resolver, codec))
                .isInstanceOf(NullPointerException.class).hasMessage("objectMapper");
        assertThatThrownBy(() -> new WorkspaceChangeSetCaptureTaskExecutionHandler(MAPPER, null, codec))
                .isInstanceOf(NullPointerException.class).hasMessage("resolver");
        assertThatThrownBy(() -> new WorkspaceChangeSetCaptureTaskExecutionHandler(MAPPER, resolver, null))
                .isInstanceOf(NullPointerException.class).hasMessage("artifacts");
        WorkspaceChangeSetCaptureTaskExecutionHandler handler =
                new WorkspaceChangeSetCaptureTaskExecutionHandler(MAPPER, resolver, codec);
        assertThat(handler.supports(null)).isFalse();
        assertThat(handler.supports(new AgentTask())).isFalse();
        AgentTask other = new AgentTask();
        other.setInputPayload("{}");
        assertThat(handler.supports(other)).isFalse();
        AgentTask spaced = validTask();
        spaced.setInputPayload(spaced.getInputPayload().replace(":\"", ": \""));
        assertThat(handler.supports(spaced)).isTrue();
        AgentTask compact = validTask();
        assertThat(handler.supports(compact)).isTrue();

        Instant observedAt = Instant.parse("2026-07-14T10:00:00Z");
        String base = "b".repeat(40);
        String head = "c".repeat(40);
        ResolvedChangeSet resolved = new ResolvedChangeSet(
                "local:" + "d".repeat(64), "main", base, "HEAD", head, observedAt,
                WorkspaceChangeSetCaptureHashing.evidenceHash(INPUT_HASH, base, head, observedAt));
        when(resolver.resolve(any())).thenReturn(Mono.just(resolved));
        AgentRuntimeResult withWorker = handler.execute(compact, "worker").block();
        AgentRuntimeResult withoutWorker = handler.execute(compact, " ").block();
        assertThat(withWorker).isNotNull();
        assertThat(withWorker.status()).isEqualTo(AgentRuntimeStatus.COMPLETED);
        assertThat(withWorker.trace().getFirst()).containsEntry("workerIdPresent", true);
        assertThat(withoutWorker.trace().getFirst()).containsEntry("workerIdPresent", false);
    }

    private WorkspaceChangeSetCaptureTaskResultHandler handler(Dependencies d) {
        return new WorkspaceChangeSetCaptureTaskResultHandler(
                d.boardRepository(), d.boardService(), d.artifactStore(), d.completeStep(),
                d.artifacts(), d.objectMapper(), d.timeSource(), d.idSource());
    }

    private Dependencies dependencies() {
        return new Dependencies(
                mock(AgentTaskBoardRepository.class), mock(AgentTaskBoardService.class),
                mock(WorkspaceExecutionArtifactStore.class), mock(CompleteWorkspaceStepUseCase.class),
                new WorkspaceChangeSetCaptureArtifactCodec(MAPPER), MAPPER,
                mock(OrchestrationTimeSource.class), mock(OrchestrationIdSource.class));
    }

    private AgentRuntimeResult result(AgentRuntimeStatus status, String answer) {
        return new AgentRuntimeResult(answer, status != AgentRuntimeStatus.COMPLETED,
                List.of(), List.of(), status,
                java.util.List.of());
    }

    private AgentTask validTask() {
        try {
            AgentTask task = new AgentTask();
            task.setId(UUID.randomUUID());
            task.setBoardId(UUID.randomUUID());
            ObjectNode root = MAPPER.createObjectNode();
            root.put("schemaVersion", TASK_SCHEMA);
            root.put("captureId", UUID.randomUUID().toString());
            root.put("workspaceId", WORKSPACE_ID.toString());
            root.put("runId", UUID.randomUUID().toString());
            root.put("stepId", UUID.randomUUID().toString());
            root.put("capabilityId", CAPABILITY_ID);
            root.put("capabilityVersion", CAPABILITY_VERSION);
            root.put("capabilityType", "TOOL_AGENT");
            root.put("inputHash", INPUT_HASH);
            ObjectNode input = root.putObject("input");
            input.put("repositoryId", "local:" + "d".repeat(64));
            input.put("baseRef", "main");
            input.put("headRef", "HEAD");
            input.put("requestedBy", "qa-user");
            ObjectNode scope = input.putObject("scope");
            scope.put("tenantId", "tenant-a");
            scope.put("projectId", PROJECT_ID.toString());
            scope.put("sessionId", SESSION_ID.toString());
            scope.put("workspaceId", WORKSPACE_ID.toString());
            task.setInputPayload(MAPPER.writeValueAsString(root));
            return task;
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }

    private AgentTaskBoard board() {
        AgentTaskBoard board = new AgentTaskBoard();
        board.setTenantId("tenant-a");
        board.setProjectId(PROJECT_ID);
        board.setSessionId(SESSION_ID);
        board.setWorkspaceId(WORKSPACE_ID.toString());
        return board;
    }

    private WorkspaceExecutionContracts.Scope invokeScope(
            WorkspaceChangeSetCaptureTaskResultHandler handler,
            AgentTaskBoard board,
            WorkspaceChangeSetCaptureTaskEnvelope envelope
    ) throws Exception {
        return (WorkspaceExecutionContracts.Scope) invoke(handler, "scope",
                new Class<?>[]{AgentTaskBoard.class, WorkspaceChangeSetCaptureTaskEnvelope.class},
                board, envelope);
    }

    private void assertScopeRejected(WorkspaceChangeSetCaptureTaskResultHandler handler,
                                     AgentTaskBoard board,
                                     WorkspaceChangeSetCaptureTaskEnvelope envelope) {
        assertThatThrownBy(() -> invokeScope(handler, board, envelope))
                .isInstanceOf(SecurityException.class)
                .hasMessage("CONTEXT_CAPTURE_TASK_BOARD_SCOPE_MISMATCH");
    }

    private Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof Exception exception) throw exception;
            throw error;
        }
    }

    private void assertPersistenceFailure(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(AgentTaskResultPersistenceException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class);
    }

    private static final class CodedFailure extends RuntimeException
            implements AgentTaskExecutionHandler.Failure {
        private final String code;

        private CodedFailure(String code) {
            this.code = code;
        }

        @Override public String failureCode() { return code; }

        @Override public AgentTaskExecutionHandler.Disposition disposition() {
            return AgentTaskExecutionHandler.Disposition.FAILED;
        }
    }

    private record Dependencies(
            AgentTaskBoardRepository boardRepository,
            AgentTaskBoardService boardService,
            WorkspaceExecutionArtifactStore artifactStore,
            CompleteWorkspaceStepUseCase completeStep,
            WorkspaceChangeSetCaptureArtifactCodec artifacts,
            ObjectMapper objectMapper,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        Dependencies withBoardRepository(AgentTaskBoardRepository value) { return new Dependencies(value, boardService, artifactStore, completeStep, artifacts, objectMapper, timeSource, idSource); }
        Dependencies withBoardService(AgentTaskBoardService value) { return new Dependencies(boardRepository, value, artifactStore, completeStep, artifacts, objectMapper, timeSource, idSource); }
        Dependencies withArtifactStore(WorkspaceExecutionArtifactStore value) { return new Dependencies(boardRepository, boardService, value, completeStep, artifacts, objectMapper, timeSource, idSource); }
        Dependencies withCompleteStep(CompleteWorkspaceStepUseCase value) { return new Dependencies(boardRepository, boardService, artifactStore, value, artifacts, objectMapper, timeSource, idSource); }
        Dependencies withArtifacts(WorkspaceChangeSetCaptureArtifactCodec value) { return new Dependencies(boardRepository, boardService, artifactStore, completeStep, value, objectMapper, timeSource, idSource); }
        Dependencies withObjectMapper(ObjectMapper value) { return new Dependencies(boardRepository, boardService, artifactStore, completeStep, artifacts, value, timeSource, idSource); }
        Dependencies withTimeSource(OrchestrationTimeSource value) { return new Dependencies(boardRepository, boardService, artifactStore, completeStep, artifacts, objectMapper, value, idSource); }
        Dependencies withIdSource(OrchestrationIdSource value) { return new Dependencies(boardRepository, boardService, artifactStore, completeStep, artifacts, objectMapper, timeSource, value); }
    }
}
