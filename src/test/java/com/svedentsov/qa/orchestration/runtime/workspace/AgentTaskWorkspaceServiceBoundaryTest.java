package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.StartWorkspaceRunUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.readiness.MergeReadinessReasonCode;
import com.svedentsov.qa.orchestration.runtime.workspace.readiness.WorkspaceMergeReadinessService;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceScmSnapshotStore;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.DefectStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceDefect;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceVerificationException;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceVerificationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRequests.WorkspaceCommand;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;

class AgentTaskWorkspaceServiceBoundaryTest {

    private final AgentTaskWorkspaceDefectRepository defectRepository = mock(AgentTaskWorkspaceDefectRepository.class);
    private final AgentTaskWorkspaceService service = new AgentTaskWorkspaceService(
            mock(AgentTaskWorkspaceRepository.class),
            mock(AgentTaskWorkspaceEventRepository.class),
            mock(AgentTaskWorkspaceCheckRepository.class),
            defectRepository,
            mock(R2dbcEntityTemplate.class),
            mock(AgentTaskWorkspaceGitService.class),
            mock(AgentTaskRuntimeProfileService.class),
            mock(AgentTaskWorkspaceRouteFactory.class),
            mock(AgentTaskWorkspaceRouteSnapshotMapper.class),
            mock(AgentTaskWorkspaceRouteLifecycleService.class),
            new AgentWorkflowProperties(),
            new ObjectMapper(),
            mock(AgentTaskBoardRepository.class),
            mock(StartWorkspaceRunUseCase.class),
            mock(WorkspaceExecutionPlanAdapter.class),
            mock(WorkspaceMergeReadinessService.class),
            mock(OrchestrationIdSource.class),
            mock(WorkspaceScmSnapshotStore.class),
            mock(WorkspaceVerificationRepository.class)
    );

    @Test
    void everyMergeReadinessReasonHasAStableUserFacingDescription() {
        for (MergeReadinessReasonCode reason : MergeReadinessReasonCode.values()) {
            assertThat((String) invoke(
                    "describeReadinessReason",
                    new Class<?>[]{MergeReadinessReasonCode.class},
                    reason
            )).as(reason.name()).isNotBlank();
        }
    }

    @Test
    void workspaceQueryMatchingCoversNullIdentityCleanupAndSearchBoundaries() {
        AgentTaskWorkspace workspace = workspace();
        assertThat(matches(null, null)).isTrue();
        assertThat(matches(workspace, null)).isTrue();

        assertThat(matches(workspace, query(null, null, null))).isTrue();
        assertThat(matches(workspace, query(UUID.randomUUID(), null, null))).isFalse();
        assertThat(matches(workspace, query(workspace.getTaskId(), true, null))).isTrue();
        assertThat(matches(workspace, query(workspace.getTaskId(), false, null))).isFalse();
        assertThat(matches(workspace, query(workspace.getTaskId(), true, " checkout "))).isTrue();
        assertThat(matches(workspace, query(workspace.getTaskId(), true, "feature/qa"))).isTrue();
        assertThat(matches(workspace, query(workspace.getTaskId(), true, "c:/worktree"))).isTrue();
        assertThat(matches(workspace, query(workspace.getTaskId(), true, "agent_default"))).isTrue();
        assertThat(matches(workspace, query(workspace.getTaskId(), true, "missing"))).isFalse();
        assertThat(matches(workspace, query(workspace.getTaskId(), true, " "))).isTrue();
    }

    @Test
    void openDefectFilteringCoversAbsentScopeAndEveryOpenStatusSignal() {
        AgentTaskWorkspace workspace = workspace();
        assertThat(openDefects(null, null)).isTrue();
        assertThat(openDefects(workspace, query(null, null, null))).isTrue();
        AgentTaskWorkspace missingId = workspace();
        missingId.setId(null);
        assertThat(openDefects(missingId, queryWithOpen(true))).isTrue();

        when(defectRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspace.getId()))
                .thenReturn(Flux.just(defect(AgentTaskWorkspaceDefectStatus.OPEN, null)));
        assertThat(openDefects(workspace, queryWithOpen(true))).isTrue();

        when(defectRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspace.getId()))
                .thenReturn(Flux.just(defect(AgentTaskWorkspaceDefectStatus.RETEST_FAILED, null)));
        assertThat(openDefects(workspace, queryWithOpen(true))).isTrue();

        when(defectRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspace.getId()))
                .thenReturn(Flux.just(defect(AgentTaskWorkspaceDefectStatus.CLOSED, "pending")));
        assertThat(openDefects(workspace, queryWithOpen(true))).isTrue();

        when(defectRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspace.getId()))
                .thenReturn(Flux.just(defect(AgentTaskWorkspaceDefectStatus.CLOSED, "PASSED")));
        assertThat(openDefects(workspace, queryWithOpen(false))).isTrue();
        assertThat(openDefects(workspace, queryWithOpen(true))).isFalse();
    }

    @Test
    void stateEvidenceAndUuidValidationCoverRequiredOptionalTypedAndMalformedInputs() {
        AgentTaskWorkspace workspace = workspace();
        invoke("requireState", new Class<?>[]{AgentTaskWorkspace.class, List.class},
                workspace, List.of(AgentTaskWorkspaceStatus.READY));
        assertThatThrownBy(() -> invoke(
                "requireState",
                new Class<?>[]{AgentTaskWorkspace.class, List.class},
                workspace,
                List.of(AgentTaskWorkspaceStatus.CLEANED)
        )).isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        assertThat(this.<Map<String, Object>>invoke("evidence", new Class<?>[]{WorkspaceCommand.class}, (Object) null))
                .isEmpty();
        WorkspaceCommand command = new WorkspaceCommand("actor", "reason", Map.of("id", "value"));
        assertThat(this.<Map<String, Object>>invoke("evidence", new Class<?>[]{WorkspaceCommand.class}, command))
                .containsEntry("id", "value");

        assertThat(evidenceUuid(null, "id", false)).isNull();
        assertThat(evidenceUuid(Map.of(), "id", false)).isNull();
        assertThat(evidenceUuid(Map.of("id", " "), "id", false)).isNull();
        assertThatThrownBy(() -> evidenceUuid(Map.of(), "id", true))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        UUID id = UUID.randomUUID();
        assertThat(evidenceUuid(Map.of("id", id), "id", true)).isEqualTo(id);
        assertThat(evidenceUuid(Map.of("id", " " + id + " "), "id", true)).isEqualTo(id);
        assertThatThrownBy(() -> evidenceUuid(Map.of("id", "not-uuid"), "id", true))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        assertThat(parseUuid(id.toString(), "id")).isEqualTo(id);
        assertThatThrownBy(() -> parseUuid(null, "id")).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void textJsonRedactionAndAbbreviationHelpersCoverAllFallbacks() {
        assertThat((String) invoke("requiredReason", new Class<?>[]{String.class, String.class}, " reason ", "bad"))
                .isEqualTo("reason");
        assertThat((String) invoke("requiredText", new Class<?>[]{String.class, String.class}, " value ", "bad"))
                .isEqualTo("value");
        assertThatThrownBy(() -> invoke("requiredText", new Class<?>[]{String.class, String.class}, null, "required"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("required");
        assertThatThrownBy(() -> invoke("requiredText", new Class<?>[]{String.class, String.class}, " ", "required"))
                .isInstanceOf(ResponseStatusException.class);

        assertThat((String) invoke("actor", new Class<?>[]{String.class}, (Object) null)).isEqualTo("development-operator");
        assertThat((String) invoke("actor", new Class<?>[]{String.class}, " actor ")).isEqualTo("actor");
        assertThat(AgentTaskWorkspaceService.taskTitle(null, "fallback")).isEqualTo("fallback");
        assertThat(AgentTaskWorkspaceService.taskTitle("short", "fallback")).isEqualTo("short");
        assertThat((String) invoke("abbreviate", new Class<?>[]{String.class, int.class}, null, 10)).isNull();
        assertThat((String) invoke("abbreviate", new Class<?>[]{String.class, int.class}, "abc", 3)).isEqualTo("abc");
        assertThat((String) invoke("abbreviate", new Class<?>[]{String.class, int.class}, "abcdef", 3)).isEqualTo("abc");
        assertThat((String) invoke("abbreviate", new Class<?>[]{String.class, int.class}, "abcdef", 5)).isEqualTo("ab...");

        assertThat((String) invoke("clean", new Class<?>[]{String.class, String.class}, " ", "fallback"))
                .isEqualTo("fallback");
        assertThat((String) invoke("clean", new Class<?>[]{String.class, String.class}, " value ", "fallback"))
                .isEqualTo("value");
        assertThat((String) invoke("toJson", new Class<?>[]{Object.class}, Map.of("key", List.of("value"))))
                .isEqualTo("{\"key\":[\"value\"]}");
        assertThat((String) invoke("toJson", new Class<?>[]{Object.class}, List.of("value")))
                .isEqualTo("[\"value\"]");
        assertThat((String) invoke("toJson", new Class<?>[]{Object.class}, (Object) null)).isEqualTo("{}");
        assertThat((String) invoke("nullToEmpty", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("nullToEmpty", new Class<?>[]{String.class}, "value")).isEqualTo("value");
        assertThat((Boolean) invoke("hasText", new Class<?>[]{String.class}, (Object) null)).isFalse();
        assertThat((Boolean) invoke("hasText", new Class<?>[]{String.class}, " ")).isFalse();
        assertThat((Boolean) invoke("hasText", new Class<?>[]{String.class}, "x")).isTrue();
        assertThat((Boolean) invoke("hasTextStatic", new Class<?>[]{String.class}, (Object) null)).isFalse();
        assertThat((Boolean) invoke("hasTextStatic", new Class<?>[]{String.class}, "x")).isTrue();

        UUID deterministic = invoke("deterministicUuid", new Class<?>[]{String.class}, "value");
        assertThat(deterministic).isEqualTo(UUID.nameUUIDFromBytes("value".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        WorkspaceVerificationException verification = new WorkspaceVerificationException("CODE", "message");
        ResponseStatusException conflict = invoke(
                "verificationConflict",
                new Class<?>[]{WorkspaceVerificationException.class},
                verification
        );
        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflict.getReason()).contains("CODE");
        assertThat(conflict.getCause()).isSameAs(verification);
    }

    @Test
    void workerScopeEnrichmentAddsOwnershipOnlyForScopedRecords() {
        Object unscoped = nestedInstance("WorkerScope", "", "", "", "");
        Object scoped = nestedInstance("WorkerScope", "route", "run", "step", "agent");
        Class<?> workerScope = nested("WorkerScope");

        assertThat((Boolean) nestedInvoke(unscoped, "scoped")).isFalse();
        assertThat((Boolean) nestedInvoke(scoped, "scoped")).isTrue();
        Map<String, Object> base = Map.of("key", "value");
        assertThat(this.<Map<String, Object>>invoke(
                "withWorkerScope", new Class<?>[]{Map.class, workerScope}, base, null))
                .containsExactlyEntriesOf(base);
        assertThat(this.<Map<String, Object>>invoke(
                "withWorkerScope", new Class<?>[]{Map.class, workerScope}, base, unscoped))
                .containsExactlyEntriesOf(base);
        assertThat(this.<Map<String, Object>>invoke(
                "withWorkerScope", new Class<?>[]{Map.class, workerScope}, base, scoped))
                .containsEntry("key", "value")
                .containsEntry("routeId", "route")
                .containsEntry("runId", "run")
                .containsEntry("routeStepId", "step")
                .containsEntry("assignedAgentId", "agent")
                .containsEntry("ownershipGate", "WORKSPACE_RUN_STEP_AGENT");
    }

    @Test
    void workerOwnershipGateRejectsEveryForeignCoordinateAndAcceptsExactOrUnscopedWork() {
        AgentTaskWorkspaceRouteSnapshotMapper routeMapper = mock(AgentTaskWorkspaceRouteSnapshotMapper.class);
        AgentTaskWorkspaceRouteLifecycleService lifecycle = mock(AgentTaskWorkspaceRouteLifecycleService.class);
        R2dbcEntityTemplate template = mock(R2dbcEntityTemplate.class, RETURNS_DEEP_STUBS);
        when(template.insert(AgentTaskWorkspaceEvent.class).using(any(AgentTaskWorkspaceEvent.class)))
            .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        AgentTaskWorkspaceService target = ownershipService(template, routeMapper, lifecycle);
        AgentTaskWorkspace workspace = workspace();
        workspace.setAgentRouteJson("route");
        workspace.setLastRunId(UUID.randomUUID());

        Object unscoped = validateOwnership(target, workspace, null, null, null);
        assertThat(nestedInvoke(unscoped, "scoped")).isEqualTo(false);
        assertThat(nestedInvoke(unscoped, "routeStepId")).isEqualTo("");

        when(routeMapper.fromJson("route")).thenReturn(null);
        assertOwnershipBlocked(target, workspace, "step", "agent", workspace.getLastRunId());

        AgentTaskWorkspaceRoute route = mock(AgentTaskWorkspaceRoute.class);
        AgentTaskWorkspaceRouteStep step = mock(AgentTaskWorkspaceRouteStep.class);
        when(routeMapper.fromJson("route")).thenReturn(route);
        assertOwnershipBlocked(target, workspace, " ", "agent", workspace.getLastRunId());

        when(lifecycle.findStep(route, "missing")).thenReturn(Optional.empty());
        assertOwnershipBlocked(target, workspace, "missing", "agent", workspace.getLastRunId());

        when(lifecycle.findStep(route, "step")).thenReturn(Optional.of(step));
        when(step.stepId()).thenReturn("step");
        when(step.agentId()).thenReturn("agent");
        assertOwnershipBlocked(target, workspace, "step", "agent", UUID.randomUUID());
        assertOwnershipBlocked(target, workspace, "step", "other", workspace.getLastRunId());

        UUID routeId = UUID.randomUUID();
        when(route.routeId()).thenReturn(routeId);
        Object exact = validateOwnership(
            target, workspace, "step", " agent ", workspace.getLastRunId());
        assertThat(nestedInvoke(exact, "scoped")).isEqualTo(true);
        assertThat(nestedInvoke(exact, "routeId")).isEqualTo(routeId.toString());
        assertThat(nestedInvoke(exact, "runId")).isEqualTo(workspace.getLastRunId().toString());
        assertThat(nestedInvoke(exact, "routeStepId")).isEqualTo("step");
        assertThat(nestedInvoke(exact, "assignedAgentId")).isEqualTo("agent");

        workspace.setLastRunId(null);
        when(route.routeId()).thenReturn(null);
        Object inheritedEmptyRun = validateOwnership(target, workspace, "step", null, null);
        assertThat(nestedInvoke(inheritedEmptyRun, "routeId")).isEqualTo("");
        assertThat(nestedInvoke(inheritedEmptyRun, "runId")).isEqualTo("");

        UUID inheritedRun = UUID.randomUUID();
        workspace.setLastRunId(inheritedRun);
        Object inheritedRunScope = validateOwnership(target, workspace, "step", "", null);
        assertThat(nestedInvoke(inheritedRunScope, "runId")).isEqualTo(inheritedRun.toString());
    }

    @Test
    void retestPreparationCoversReuseRetryFixClosedAndUnsupportedDefectStates() {
        WorkspaceVerificationRepository verification = mock(WorkspaceVerificationRepository.class);
        AgentTaskWorkspaceService target = ownershipService(
            mock(R2dbcEntityTemplate.class, RETURNS_DEEP_STUBS),
            mock(AgentTaskWorkspaceRouteSnapshotMapper.class),
            mock(AgentTaskWorkspaceRouteLifecycleService.class),
            verification);
        UUID retestRunId = UUID.randomUUID();
        UUID executionRunId = UUID.randomUUID();
        UUID evidenceReceiptId = UUID.randomUUID();

        WorkspaceDefect reused = workspaceDefect(DefectStatus.OPEN, retestRunId);
        when(verification.findRetest(retestRunId)).thenReturn(Mono.error(new IllegalStateException("reuse-stop")));
        assertRetestStops(target, reused, retestRunId, executionRunId, evidenceReceiptId, "reuse-stop");

        WorkspaceDefect foreignOpen = workspaceDefect(DefectStatus.OPEN, UUID.randomUUID());
        assertThatThrownBy(() -> prepareRetest(
            target, foreignOpen, retestRunId, executionRunId, evidenceReceiptId).block())
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT));

        for (DefectStatus status : List.of(
            DefectStatus.OPEN,
            DefectStatus.RETEST_FAILED,
            DefectStatus.RETEST_UNKNOWN,
            DefectStatus.FIXED
        )) {
            WorkspaceDefect defect = workspaceDefect(
                status,
                status == DefectStatus.RETEST_FAILED || status == DefectStatus.RETEST_UNKNOWN
                    ? UUID.randomUUID()
                    : null);
            when(verification.linkFix(any())).thenReturn(Mono.just(defect));
            when(verification.startRetest(any())).thenReturn(Mono.error(
                new IllegalStateException(status.name() + "-stop")));
            assertRetestStops(
                target, defect, retestRunId, executionRunId, evidenceReceiptId,
                status.name() + "-stop");
        }

        for (DefectStatus status : List.of(DefectStatus.CLOSED, DefectStatus.READY)) {
            WorkspaceDefect defect = workspaceDefect(status, null);
            assertThatThrownBy(() -> prepareRetest(
                target, defect, retestRunId, executionRunId, evidenceReceiptId).block())
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                    .isEqualTo(HttpStatus.CONFLICT));
        }
    }

    private boolean matches(AgentTaskWorkspace workspace, AgentTaskWorkspaceQuery query) {
        return invoke("matches", new Class<?>[]{AgentTaskWorkspace.class, AgentTaskWorkspaceQuery.class}, workspace, query);
    }

    private boolean openDefects(AgentTaskWorkspace workspace, AgentTaskWorkspaceQuery query) {
        return this.<reactor.core.publisher.Mono<Boolean>>invoke(
                "matchesOpenDefects",
                new Class<?>[]{AgentTaskWorkspace.class, AgentTaskWorkspaceQuery.class},
                workspace,
                query
        ).block();
    }

    private UUID evidenceUuid(Map<String, Object> evidence, String field, boolean required) {
        return invoke("evidenceUuid", new Class<?>[]{Map.class, String.class, boolean.class}, evidence, field, required);
    }

    private UUID parseUuid(String value, String field) {
        return invoke("parseUuid", new Class<?>[]{String.class, String.class}, value, field);
    }

    private AgentTaskWorkspace workspace() {
        AgentTaskWorkspace value = new AgentTaskWorkspace();
        value.setId(UUID.randomUUID());
        value.setTaskId(UUID.randomUUID());
        value.setCleanupRequired(true);
        value.setTaskTitle("Checkout regression");
        value.setBranchName("feature/qa");
        value.setWorktreePath("C:/worktree");
        value.setRuntimeModeId("AGENT_DEFAULT");
        value.setStatus(AgentTaskWorkspaceStatus.READY);
        return value;
    }

    private AgentTaskWorkspaceQuery query(UUID taskId, Boolean cleanupRequired, String text) {
        return new AgentTaskWorkspaceQuery(null, null, null, taskId, null, cleanupRequired, text, 10);
    }

    private AgentTaskWorkspaceQuery queryWithOpen(boolean open) {
        return new AgentTaskWorkspaceQuery(null, null, null, null, open, null, null, 10);
    }

    private AgentTaskWorkspaceDefect defect(AgentTaskWorkspaceDefectStatus status, String retestStatus) {
        AgentTaskWorkspaceDefect defect = new AgentTaskWorkspaceDefect();
        defect.setStatus(status);
        defect.setRetestStatus(retestStatus);
        return defect;
    }

    private Class<?> nested(String name) {
        for (Class<?> candidate : AgentTaskWorkspaceService.class.getDeclaredClasses()) {
            if (candidate.getSimpleName().equals(name)) return candidate;
        }
        throw new AssertionError("Missing nested class " + name);
    }

    private Object nestedInstance(String name, Object... arguments) {
        try {
            Constructor<?> constructor = nested(name).getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            return constructor.newInstance(arguments);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private Object nestedInvoke(Object target, String method) {
        try {
            Method value = target.getClass().getDeclaredMethod(method);
            value.setAccessible(true);
            return value.invoke(target);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private AgentTaskWorkspaceService ownershipService(
        R2dbcEntityTemplate template,
        AgentTaskWorkspaceRouteSnapshotMapper routeMapper,
        AgentTaskWorkspaceRouteLifecycleService lifecycle
    ) {
        return ownershipService(template, routeMapper, lifecycle, mock(WorkspaceVerificationRepository.class));
    }

    private AgentTaskWorkspaceService ownershipService(
        R2dbcEntityTemplate template,
        AgentTaskWorkspaceRouteSnapshotMapper routeMapper,
        AgentTaskWorkspaceRouteLifecycleService lifecycle,
        WorkspaceVerificationRepository verification
    ) {
        return new AgentTaskWorkspaceService(
            mock(AgentTaskWorkspaceRepository.class),
            mock(AgentTaskWorkspaceEventRepository.class),
            mock(AgentTaskWorkspaceCheckRepository.class),
            defectRepository,
            template,
            mock(AgentTaskWorkspaceGitService.class),
            mock(AgentTaskRuntimeProfileService.class),
            mock(AgentTaskWorkspaceRouteFactory.class),
            routeMapper,
            lifecycle,
            new AgentWorkflowProperties(),
            new ObjectMapper(),
            mock(AgentTaskBoardRepository.class),
            mock(StartWorkspaceRunUseCase.class),
            mock(WorkspaceExecutionPlanAdapter.class),
            mock(WorkspaceMergeReadinessService.class),
            mock(OrchestrationIdSource.class),
            mock(WorkspaceScmSnapshotStore.class),
            verification
        );
    }

    private Mono<?> prepareRetest(
        AgentTaskWorkspaceService target,
        WorkspaceDefect defect,
        UUID retestRunId,
        UUID executionRunId,
        UUID evidenceReceiptId
    ) {
        return invokeOn(target, "prepareRetest", new Class<?>[]{
            WorkspaceDefect.class, UUID.class, UUID.class, UUID.class, String.class
        }, defect, retestRunId, executionRunId, evidenceReceiptId, "fix-reference");
    }

    private void assertRetestStops(
        AgentTaskWorkspaceService target,
        WorkspaceDefect defect,
        UUID retestRunId,
        UUID executionRunId,
        UUID evidenceReceiptId,
        String message
    ) {
        assertThatThrownBy(() -> prepareRetest(
            target, defect, retestRunId, executionRunId, evidenceReceiptId).block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessage(message);
    }

    private WorkspaceDefect workspaceDefect(DefectStatus status, UUID currentRetestRunId) {
        WorkspaceDefect defect = mock(WorkspaceDefect.class);
        when(defect.id()).thenReturn(UUID.randomUUID());
        when(defect.status()).thenReturn(status);
        when(defect.currentRetestRunId()).thenReturn(currentRetestRunId);
        when(defect.version()).thenReturn(1L);
        return defect;
    }

    private Object validateOwnership(
        AgentTaskWorkspaceService target,
        AgentTaskWorkspace workspace,
        String step,
        String agent,
        UUID runId
    ) {
        Mono<?> result = invokeOn(target, "validateWorkerOwnership", new Class<?>[]{
            AgentTaskWorkspace.class, String.class, String.class, UUID.class,
            String.class, String.class, String.class
        }, workspace, step, agent, runId, "WRITE", "actor", "reason");
        return result.block();
    }

    private void assertOwnershipBlocked(
        AgentTaskWorkspaceService target,
        AgentTaskWorkspace workspace,
        String step,
        String agent,
        UUID runId
    ) {
        assertThatThrownBy(() -> validateOwnership(target, workspace, step, agent, runId))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT));
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        return invokeOn(service, methodName, parameterTypes, arguments);
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeOn(
        AgentTaskWorkspaceService target,
        String methodName,
        Class<?>[] parameterTypes,
        Object... arguments
    ) {
        try {
            Method method = AgentTaskWorkspaceService.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(target, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtimeException) throw runtimeException;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
