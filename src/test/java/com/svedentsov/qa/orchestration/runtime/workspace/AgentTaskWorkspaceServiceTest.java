package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoard;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.StartWorkspaceRunUseCase;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.readiness.MergeReadinessDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.readiness.MergeReadinessExecutionVersion;
import com.svedentsov.qa.orchestration.runtime.workspace.readiness.MergeReadinessReasonCode;
import com.svedentsov.qa.orchestration.runtime.workspace.readiness.MergeReadinessStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.readiness.WorkspaceMergeReadinessService;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceGitFact;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceScmSnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceScmSnapshotStore;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceVerificationRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.DefectStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.EvidenceIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.EvidenceOrigin;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceDefect;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceFinding;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceCheck;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceVerificationException;
import com.svedentsov.qa.orchestration.runtime.workspace.verification.VerificationStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.r2dbc.core.ReactiveInsertOperation;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentTaskWorkspaceServiceTest {

    @Mock private AgentTaskWorkspaceRepository workspaceRepository;
    @Mock private AgentTaskWorkspaceEventRepository eventRepository;
    @Mock private AgentTaskWorkspaceCheckRepository checkRepository;
    @Mock private AgentTaskWorkspaceDefectRepository defectRepository;
    @Mock private R2dbcEntityTemplate entityTemplate;
    @Mock private AgentTaskWorkspaceGitService gitService;
    @Mock private AgentTaskRuntimeProfileService profileService;
    @Mock private AgentTaskWorkspaceRouteFactory routeFactory;
    @Mock private AgentTaskWorkspaceRouteSnapshotMapper routeSnapshotMapper;
    @Mock private AgentTaskWorkspaceRouteLifecycleService routeLifecycleService;
    @Mock private AgentTaskBoardRepository taskBoardRepository;
    @Mock private StartWorkspaceRunUseCase startWorkspaceRun;
    @Mock private WorkspaceExecutionPlanAdapter executionPlanAdapter;
    @Mock private WorkspaceMergeReadinessService mergeReadinessService;
    @Mock private OrchestrationIdSource idSource;
    @Mock private WorkspaceScmSnapshotStore scmSnapshotStore;
    @Mock private WorkspaceVerificationRepository verificationRepository;
    @Mock private ReactiveInsertOperation.ReactiveInsert<AgentTaskWorkspaceEvent> eventInsert;

    @Test
    void taskTitleFitsDatabaseLimitForLongChatPrompt() {
        String longPrompt = "Проверь сервис оплаты на GDPR/CCPA и безопасность зависимостей: "
                + "проверь privacy/PII, гео-правовые риски, совместимость DTO-контрактов, "
                + "SCA/DAST, security-логи и собери итоговый compliance audit report. "
                + "Сначала покажи маршрут агентов и ничего не применяй без проверки. "
                + "контроль ".repeat(40);

        String title = AgentTaskWorkspaceService.taskTitle(longPrompt, "fallback");

        assertThat(title).hasSizeLessThanOrEqualTo(AgentTaskWorkspaceService.TASK_TITLE_MAX_LENGTH);
        assertThat(title).startsWith("Проверь сервис оплаты");
        assertThat(title).endsWith("...");
    }

    @Test
    void taskTitleUsesFallbackWhenPromptIsBlank() {
        String title = AgentTaskWorkspaceService.taskTitle("   ", "Агентская задача 12345678");

        assertThat(title).isEqualTo("Агентская задача 12345678");
    }

    @Test
    void createsWorkspaceThroughProfileGitAndRecommendedRoute() {
        @SuppressWarnings("unchecked")
        ReactiveInsertOperation.ReactiveInsert<AgentTaskWorkspace> workspaceInsert =
                org.mockito.Mockito.mock(ReactiveInsertOperation.ReactiveInsert.class);
        AgentTaskRuntimeProfileSnapshot profile = new AgentTaskRuntimeProfileSnapshot(
                "AGENT_DEFAULT", "profile-fingerprint", "test", "Default",
                List.of("test-case-generator"), List.of("SYSTEM_AGENT"),
                Map.of(), Map.of(), Map.of(), Map.of());
        when(profileService.freeze("AGENT_DEFAULT")).thenReturn(profile);
        when(profileService.toJson(profile)).thenReturn("{\"mode\":\"AGENT_DEFAULT\"}");
        when(entityTemplate.insert(AgentTaskWorkspace.class)).thenReturn(workspaceInsert);
        when(workspaceInsert.using(any(AgentTaskWorkspace.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(workspaceRepository.save(any(AgentTaskWorkspace.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(entityTemplate.insert(AgentTaskWorkspaceEvent.class)).thenReturn(eventInsert);
        when(eventInsert.using(any(AgentTaskWorkspaceEvent.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(gitService.createWorkspaceAsync(any(), any(), any(), any())).thenReturn(Mono.just(
                new AgentTaskWorkspaceGitResult(
                        Path.of("C:/repo"), Path.of("C:/repo/worktrees/task"),
                        "local-operator/task", "main", List.of("warning"), Map.of("state", "READY"))));
        when(routeFactory.recommend(any(), any(), any(), any())).thenAnswer(invocation ->
                route(((AgentTaskWorkspace) invocation.getArgument(0)).getId()));
        when(routeSnapshotMapper.toJson(any())).thenReturn("{\"route\":true}");
        when(routeSnapshotMapper.toMap(any())).thenReturn(Map.of("route", "recommended"));

        AgentTaskWorkspace created = service().create(new AgentTaskWorkspaceRequests.CreateWorkspace(
                UUID.randomUUID(), UUID.randomUUID(), "Generate regression tests",
                "C:/repo", "main", "AGENT_DEFAULT", "tester", "new task")).block();

        assertThat(created).isNotNull();
        assertThat(created.getStatus()).isEqualTo(AgentTaskWorkspaceStatus.READY);
        assertThat(created.getRepoRoot()).contains("repo");
        assertThat(created.getBranchName()).isEqualTo("local-operator/task");
        assertThat(created.getRuntimeModeFingerprint()).isEqualTo("profile-fingerprint");
        assertThat(created.getAgentRouteId()).isNotNull();
    }

    @Test
    void listsAndLoadsWorkspaceRelatedCollectionsUsingAllQueryRoutes() {
        UUID workspaceId = UUID.randomUUID();
        UUID boardId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AgentTaskWorkspace workspace = workspace(workspaceId, null);
        workspace.setTaskBoardId(boardId);
        workspace.setTaskId(taskId);
        workspace.setTaskTitle("Checkout regression");
        workspace.setCleanupRequired(true);
        workspace.setUpdatedAt(Instant.parse("2026-01-02T00:00:00Z"));
        AgentTaskWorkspaceDefect open = new AgentTaskWorkspaceDefect();
        open.setStatus(AgentTaskWorkspaceDefectStatus.OPEN);
        AgentTaskWorkspaceEvent event = new AgentTaskWorkspaceEvent();
        AgentTaskWorkspaceCheck check = new AgentTaskWorkspaceCheck();

        when(workspaceRepository.findAll()).thenReturn(Flux.just(workspace));
        when(workspaceRepository.findByStatusOrderByUpdatedAtDesc(AgentTaskWorkspaceStatus.READY))
                .thenReturn(Flux.just(workspace));
        when(workspaceRepository.findByRuntimeModeIdOrderByUpdatedAtDesc("AGENT_DEFAULT"))
                .thenReturn(Flux.just(workspace));
        when(workspaceRepository.findByTaskBoardIdOrderByCreatedAtDesc(boardId))
                .thenReturn(Flux.just(workspace));
        when(defectRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId))
                .thenReturn(Flux.just(open));

        assertThat(service().list(null).collectList().block()).containsExactly(workspace);
        assertThat(service().list(new AgentTaskWorkspaceQuery(
                AgentTaskWorkspaceStatus.READY, null, null, taskId, true, true,
                "checkout", 10)).collectList().block()).containsExactly(workspace);
        assertThat(service().list(new AgentTaskWorkspaceQuery(
                null, " agent_default ", null, null, null, null, null, 1))
                .collectList().block()).containsExactly(workspace);
        assertThat(service().list(new AgentTaskWorkspaceQuery(
                null, null, boardId, null, null, null, null, 1))
                .collectList().block()).containsExactly(workspace);

        when(workspaceRepository.findById(workspaceId)).thenReturn(Mono.just(workspace));
        when(eventRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId))
                .thenReturn(Flux.just(event));
        when(checkRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId))
                .thenReturn(Flux.just(check));
        assertThat(service().events(workspaceId).collectList().block()).containsExactly(event);
        assertThat(service().checks(workspaceId).collectList().block()).containsExactly(check);
        assertThat(service().defects(workspaceId).collectList().block()).containsExactly(open);
    }

    @Test
    void recordsConfirmedFindingAsDurableDefect() {
        UUID workspaceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID findingId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        UUID defectId = UUID.nameUUIDFromBytes(("workspace-defect:" + findingId)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        AgentTaskWorkspace workspace = workspace(workspaceId, runId);
        WorkspaceFinding finding = new WorkspaceFinding(
                findingId, workspaceId, runId, UUID.randomUUID(), UUID.randomUUID(),
                "BUG", "S2", "checkout failed", VerificationStatus.PASSED,
                EvidenceOrigin.EXECUTION_RECEIPT, EvidenceIntegrity.VERIFIED,
                evidenceId, 1, now, now, now, now, now);
        WorkspaceDefect strict = new WorkspaceDefect(
                defectId, workspaceId, runId, findingId, evidenceId, "S2",
                DefectStatus.OPEN, null, null, EvidenceOrigin.EXECUTION_RECEIPT,
                EvidenceIntegrity.VERIFIED, 1, now, null, null, now, now);
        AgentTaskWorkspaceDefect stored = new AgentTaskWorkspaceDefect();
        stored.setId(defectId);
        stored.setWorkspaceId(workspaceId);
        stored.setSeverity("S2");
        stored.setStatus(AgentTaskWorkspaceDefectStatus.OPEN);
        when(workspaceRepository.findById(workspaceId)).thenReturn(Mono.just(workspace));
        when(verificationRepository.findFinding(findingId)).thenReturn(Mono.just(finding));
        when(verificationRepository.openDefect(any())).thenReturn(Mono.just(strict));
        when(defectRepository.findById(defectId)).thenReturn(Mono.just(stored));
        when(workspaceRepository.save(any(AgentTaskWorkspace.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(entityTemplate.insert(AgentTaskWorkspaceEvent.class)).thenReturn(eventInsert);
        when(eventInsert.using(any(AgentTaskWorkspaceEvent.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        AgentTaskWorkspaceDefect result = service().recordDefect(workspaceId,
                new AgentTaskWorkspaceRequests.RecordDefect(
                        "checkout", "S2", "actual failure", "expected success",
                        null, null, null, Map.of("confirmedFindingId", findingId.toString())))
                .block();

        assertThat(result).isEqualTo(stored);
        assertThat(workspace.getStatus()).isEqualTo(AgentTaskWorkspaceStatus.DEFECT_FOUND);
    }

    @Test
    void recordsUnscopedRouteArtifactThenAbandonsAndCleansWorkspace() {
        UUID workspaceId = UUID.randomUUID();
        AgentTaskWorkspace workspace = workspace(workspaceId, null);
        when(workspaceRepository.findById(workspaceId)).thenReturn(Mono.just(workspace));
        when(workspaceRepository.save(any(AgentTaskWorkspace.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(entityTemplate.insert(AgentTaskWorkspaceEvent.class)).thenReturn(eventInsert);
        when(eventInsert.using(any(AgentTaskWorkspaceEvent.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(gitService.cleanupAsync(workspace)).thenReturn(Mono.empty());

        AgentTaskWorkspaceEvent artifact = service().recordRouteArtifact(workspaceId,
                new AgentTaskWorkspaceRequests.RecordRouteArtifact(
                        null, null, null, "REPORT", "report captured", Map.of("ref", "report.json")))
                .block();
        assertThat(artifact.getEventType()).isEqualTo("ROUTE_STEP_ARTIFACT_RECORDED");
        assertThat(service().abandon(workspaceId,
                new AgentTaskWorkspaceRequests.WorkspaceCommand(
                        "tester", "stop task", Map.of("ticket", "QA-1"))).block().getStatus())
                .isEqualTo(AgentTaskWorkspaceStatus.ABANDONED);
        assertThat(service().cleanup(workspaceId,
                new AgentTaskWorkspaceRequests.WorkspaceCommand(
                        "tester", "remove worktree", Map.of())).block().getStatus())
                .isEqualTo(AgentTaskWorkspaceStatus.CLEANED);
        assertThat(workspace.getCleanupRequired()).isFalse();
    }

    @Test
    void startRunCreatesDurableRunAndReturnsReloadedWorkspace() throws Exception {
        UUID workspaceId = UUID.randomUUID();
        UUID boardId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        AgentTaskWorkspace workspace = workspace(workspaceId, null);
        workspace.setTaskBoardId(boardId);
        AgentTaskWorkspaceRoute route = route(workspaceId);
        workspace.setAgentRouteId(route.routeId());
        AgentTaskWorkspace reloaded = workspace(workspaceId, runId);
        reloaded.setTaskBoardId(boardId);
        reloaded.setAgentRouteId(route.routeId());
        reloaded.setStatus(AgentTaskWorkspaceStatus.RUNNING);
        reloaded.setRouteStatus("RUNNING");
        when(workspaceRepository.findById(workspaceId))
                .thenReturn(Mono.just(workspace), Mono.just(reloaded));
        when(routeSnapshotMapper.fromJson("{}")) .thenReturn(route);
        AgentTaskBoard board = new AgentTaskBoard();
        board.setId(boardId);
        when(taskBoardRepository.findById(boardId)).thenReturn(Mono.just(board));
        WorkspaceExecutionContracts.StartCommand startCommand = org.mockito.Mockito.mock(
                WorkspaceExecutionContracts.StartCommand.class);
        when(executionPlanAdapter.command(workspace, board, route, "tester")).thenReturn(startCommand);
        when(startWorkspaceRun.start(startCommand)).thenReturn(Mono.just(
                new WorkspaceExecutionContracts.StartResult(runId, true, List.of(UUID.randomUUID()))));
        when(entityTemplate.insert(AgentTaskWorkspaceEvent.class)).thenReturn(eventInsert);
        when(eventInsert.using(any(AgentTaskWorkspaceEvent.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service().startRun(
                        workspaceId,
                        new AgentTaskWorkspaceRequests.WorkspaceCommand("tester", "inspect plan", Map.of())))
                .assertNext(result -> {
                    assertThat(result.getStatus()).isEqualTo(AgentTaskWorkspaceStatus.RUNNING);
                    assertThat(result.getRouteStatus()).isEqualTo("RUNNING");
                    assertThat(result.getLastRunId()).isEqualTo(runId);
                })
                .verifyComplete();

        ArgumentCaptor<AgentTaskWorkspaceEvent> eventCaptor = ArgumentCaptor.forClass(AgentTaskWorkspaceEvent.class);
        verify(eventInsert).using(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getEventType()).isEqualTo("WORKSPACE_RUN_STARTED");
        var details = new ObjectMapper().readTree(eventCaptor.getValue().getDetailsJson());
        assertThat(details.path("executionStarted").asBoolean()).isTrue();
        assertThat(details.path("verifiedExecution").asBoolean()).isFalse();
        assertThat(details.path("runId").asText()).isEqualTo(runId.toString());
        verifyNoInteractions(routeLifecycleService);
    }

    @Test
    void exactStartRetryReturnsExistingRunWithoutDuplicatingWorkspaceEvent() {
        UUID workspaceId = UUID.randomUUID();
        UUID boardId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        AgentTaskWorkspace running = workspace(workspaceId, runId);
        running.setTaskBoardId(boardId);
        running.setStatus(AgentTaskWorkspaceStatus.RUNNING);
        running.setRouteStatus("RUNNING");
        AgentTaskWorkspaceRoute route = route(workspaceId);
        running.setAgentRouteId(route.routeId());
        when(workspaceRepository.findById(workspaceId))
                .thenReturn(Mono.just(running), Mono.just(running));
        when(routeSnapshotMapper.fromJson("{}")).thenReturn(route);
        AgentTaskBoard board = new AgentTaskBoard();
        board.setId(boardId);
        when(taskBoardRepository.findById(boardId)).thenReturn(Mono.just(board));
        WorkspaceExecutionContracts.StartCommand command = org.mockito.Mockito.mock(
                WorkspaceExecutionContracts.StartCommand.class);
        when(executionPlanAdapter.command(running, board, route, "tester")).thenReturn(command);
        when(startWorkspaceRun.start(command)).thenReturn(Mono.just(
                new WorkspaceExecutionContracts.StartResult(runId, false, List.of(UUID.randomUUID()))));

        StepVerifier.create(service().startRun(
                        workspaceId,
                        new AgentTaskWorkspaceRequests.WorkspaceCommand("tester", "retry", Map.of())))
                .expectNext(running)
                .verifyComplete();

        verifyNoInteractions(eventInsert, entityTemplate);
    }

    @Test
    void recordCheckRejectsMissingStatusBeforePersistence() {
        var request = new AgentTaskWorkspaceRequests.RecordCheck(
                "UNIT", "./gradlew test", null, null, "missing", null, null, null, null, Map.of());

        StepVerifier.create(service().recordCheck(UUID.randomUUID(), request))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.BAD_REQUEST, "Статус проверки обязателен"))
                .verify();

        verifyNoInteractions(workspaceRepository, checkRepository, entityTemplate);
    }

    @Test
    void manualCheckCannotBecomePassedFromRequestedText() {
        UUID workspaceId = UUID.randomUUID();
        UUID checkId = UUID.randomUUID();
        AgentTaskWorkspace workspace = workspace(workspaceId, null);
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        WorkspaceCheck strict = new WorkspaceCheck(
                checkId, workspaceId, null, null, null, "UNIT", VerificationStatus.UNKNOWN,
                EvidenceOrigin.MANUAL_NOTE, EvidenceIntegrity.MANUAL_UNVERIFIED, null,
                1, null, null, null, now, now
        );
        AgentTaskWorkspaceCheck stored = new AgentTaskWorkspaceCheck();
        stored.setId(checkId);
        stored.setWorkspaceId(workspaceId);
        stored.setCheckType("UNIT");
        stored.setStatus(AgentTaskWorkspaceCheckStatus.UNKNOWN);
        stored.setSummary("Ручная запись");
        when(workspaceRepository.findById(workspaceId)).thenReturn(Mono.just(workspace));
        when(idSource.next("workspace-verification-check")).thenReturn(checkId);
        when(verificationRepository.recordManualCheck(any())).thenReturn(Mono.just(strict));
        when(checkRepository.findById(checkId)).thenReturn(Mono.just(stored));
        when(workspaceRepository.save(any(AgentTaskWorkspace.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(entityTemplate.insert(AgentTaskWorkspaceEvent.class)).thenReturn(eventInsert);
        when(eventInsert.using(any(AgentTaskWorkspaceEvent.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        var request = new AgentTaskWorkspaceRequests.RecordCheck(
                "UNIT", "./gradlew test", AgentTaskWorkspaceCheckStatus.PASSED, 0,
                "Ручная запись", null, null, null, null, Map.of());

        StepVerifier.create(service().recordCheck(workspaceId, request))
                .assertNext(result -> assertThat(result.getStatus()).isEqualTo(AgentTaskWorkspaceCheckStatus.UNKNOWN))
                .verifyComplete();

        assertThat(workspace.getStatus()).isEqualTo(AgentTaskWorkspaceStatus.CHECKING);
    }

    @Test
    void retestRejectsTextOnlySuccessWithoutExecutionReceipt() {
        UUID workspaceId = UUID.randomUUID();
        var request = new AgentTaskWorkspaceRequests.RetestDefect("fixed", "passed", null, null, Map.of());

        StepVerifier.create(service().retestDefect(workspaceId, UUID.randomUUID(), request))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.BAD_REQUEST, "требует идентификаторы"))
                .verify();

        verifyNoInteractions(defectRepository, eventRepository);
    }

    @Test
    void retestRejectsUnknownReceipt() {
        UUID workspaceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID defectId = UUID.randomUUID();
        when(workspaceRepository.findById(workspaceId)).thenReturn(Mono.just(workspace(workspaceId, runId)));
        WorkspaceDefect defect = new WorkspaceDefect(
                defectId, workspaceId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "S2", DefectStatus.OPEN, null, null, EvidenceOrigin.EXECUTION_RECEIPT,
                EvidenceIntegrity.VERIFIED, 1, Instant.parse("2026-01-01T00:00:00Z"),
                null, null, Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-01T00:00:00Z")
        );
        when(verificationRepository.findDefect(defectId)).thenReturn(Mono.just(defect));
        when(verificationRepository.acceptEvidence(any())).thenReturn(Mono.error(
                new WorkspaceVerificationException("EXECUTION_RECEIPT_NOT_FOUND", "Квитанция запуска не найдена")));
        var request = new AgentTaskWorkspaceRequests.RetestDefect(
                "fixed", "passed", runId, UUID.randomUUID().toString(), Map.of());

        StepVerifier.create(service().retestDefect(workspaceId, defectId, request))
                .expectErrorSatisfies(error -> assertStatus(error, HttpStatus.CONFLICT, "EXECUTION_RECEIPT_NOT_FOUND"))
                .verify();

        verifyNoInteractions(defectRepository);
    }

    @Test
    void mergeGateUsesDurableBlockedDecision() {
        verifyReadinessDecision(
                MergeReadinessStatus.BLOCKED,
                List.of(MergeReadinessReasonCode.RECEIPT_MISSING),
                false,
                AgentTaskWorkspaceStatus.MERGE_BLOCKED,
                "ещё не завершены"
        );
    }

    @Test
    void mergeGateAllowsManualReviewOnlyForDurableReadyDecision() {
        verifyReadinessDecision(
                MergeReadinessStatus.READY,
                List.of(),
                true,
                AgentTaskWorkspaceStatus.READY_FOR_REVIEW,
                null
        );
    }

    @Test
    void mergeGateTreatsUnknownAsBlocked() {
        verifyReadinessDecision(
                MergeReadinessStatus.UNKNOWN,
                List.of(MergeReadinessReasonCode.SCM_FACT_UNKNOWN),
                false,
                AgentTaskWorkspaceStatus.MERGE_BLOCKED,
                "состояние исходного кода неизвестно"
        );
    }

    private void verifyReadinessDecision(
        MergeReadinessStatus readinessStatus,
        List<MergeReadinessReasonCode> reasons,
        boolean allowed,
        AgentTaskWorkspaceStatus expectedWorkspaceStatus,
        String expectedBlockedText
    ) {
        UUID workspaceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID decisionId = UUID.randomUUID();
        AgentTaskWorkspace workspace = workspace(workspaceId, runId);
        String hash = "a".repeat(64);
        MergeReadinessDecision decision = new MergeReadinessDecision(
                decisionId,
                workspaceId,
                runId,
                1,
                readinessStatus,
                allowed,
                false,
                MergeReadinessDecision.AUTO_MERGE_POLICY,
                reasons,
                hash,
                "b".repeat(64),
                new MergeReadinessExecutionVersion(1, "route", 1, hash, hash, hash,
                        "AGENT_DEFAULT", "fp", hash),
                Optional.empty(),
                "{}",
                "workspace-readiness:" + workspaceId + ":" + runId,
                "tester",
                Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-01T00:00:00Z")
        );
        Instant observedAt = Instant.parse("2026-01-01T00:01:00Z");
        WorkspaceScmSnapshot draft = new WorkspaceScmSnapshot(
                workspaceId, "C:/repo", "C:/repo/worktree", "c".repeat(40), "d".repeat(40),
                "origin/main", WorkspaceGitFact.known(true, "UPSTREAM_FOUND", observedAt),
                WorkspaceGitFact.known(false, "WORKTREE_CLEAN", observedAt),
                WorkspaceGitFact.known(false, "ALL_COMMITS_PUSHED", observedAt),
                hash, "git version 2", observedAt, ""
        );
        WorkspaceScmSnapshot scmSnapshot = new WorkspaceScmSnapshot(
                draft.workspaceId(), draft.repoRoot(), draft.worktreePath(), draft.baseCommit(), draft.headCommit(),
                draft.upstreamRef(), draft.upstreamConfigured(), draft.uncommittedChanges(), draft.unpushedCommits(),
                draft.diffHash(), draft.gitVersion(), draft.observedAt(), draft.computedHash()
        );

        when(workspaceRepository.findById(workspaceId)).thenReturn(Mono.just(workspace));
        when(idSource.next("workspace-merge-readiness")).thenReturn(decisionId);
        when(gitService.snapshotAsync(workspace)).thenReturn(Mono.just(scmSnapshot));
        when(scmSnapshotStore.append(scmSnapshot)).thenReturn(Mono.just(UUID.randomUUID()));
        when(mergeReadinessService.assess(any())).thenReturn(Mono.just(decision));
        when(workspaceRepository.save(any(AgentTaskWorkspace.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(entityTemplate.insert(AgentTaskWorkspaceEvent.class)).thenReturn(eventInsert);
        when(eventInsert.using(any(AgentTaskWorkspaceEvent.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service().mergeGate(
                        workspaceId,
                        new AgentTaskWorkspaceRequests.WorkspaceCommand("tester", "verify readiness", Map.of())))
                .assertNext(result -> {
                    assertThat(result.allowed()).isEqualTo(allowed);
                    assertThat(result.nextStatus()).isEqualTo(expectedWorkspaceStatus);
                    assertThat(result.evidence())
                            .containsEntry("decisionId", decisionId.toString())
                            .containsEntry("evaluationStatus", readinessStatus.name())
                            .containsEntry("automaticMergeEnabled", false);
                    if (expectedBlockedText == null) {
                        assertThat(result.blockedReasons()).isEmpty();
                    } else {
                        assertThat(result.blockedReasons())
                                .anyMatch(value -> value.toLowerCase().contains(expectedBlockedText.toLowerCase()));
                    }
                })
                .verifyComplete();

        assertThat(workspace.getStatus()).isEqualTo(expectedWorkspaceStatus);
        ArgumentCaptor<AgentTaskWorkspaceEvent> eventCaptor = ArgumentCaptor.forClass(AgentTaskWorkspaceEvent.class);
        verify(eventInsert).using(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getEventType()).isEqualTo(allowed ? "MERGE_GATE_PASSED" : "MERGE_GATE_BLOCKED");
        verify(gitService).snapshotAsync(workspace);
        verify(scmSnapshotStore).append(scmSnapshot);
        verifyNoInteractions(checkRepository, defectRepository);
    }

    private AgentTaskWorkspaceService service() {
        return new AgentTaskWorkspaceService(
                workspaceRepository,
                eventRepository,
                checkRepository,
                defectRepository,
                entityTemplate,
                gitService,
                profileService,
                routeFactory,
                routeSnapshotMapper,
                routeLifecycleService,
                new AgentWorkflowProperties(),
                new ObjectMapper(),
                taskBoardRepository,
                startWorkspaceRun,
                executionPlanAdapter,
                mergeReadinessService,
                idSource,
                scmSnapshotStore,
                verificationRepository
        );
    }

    private static AgentTaskWorkspace workspace(UUID id, UUID lastRunId) {
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(id);
        workspace.setStatus(AgentTaskWorkspaceStatus.READY);
        workspace.setLastRunId(lastRunId);
        workspace.setRuntimeProfileJson("{}");
        workspace.setAgentRouteJson("{}");
        workspace.setWorktreeLifecycleJson("{}");
        workspace.setWorktreePath("C:/workspace");
        workspace.setRuntimeModeId("AGENT_DEFAULT");
        workspace.setRuntimeModeFingerprint("fp");
        return workspace;
    }

    private static AgentTaskWorkspaceRoute route(UUID workspaceId) {
        AgentTaskWorkspaceRouteStep step = new AgentTaskWorkspaceRouteStep(
                "step-1", null, "test-case-generator", AgentTaskWorkspaceRouteRole.WORKER,
                AgentTaskWorkspaceRouteStepStatus.PENDING, "Generate", "plan", "C:/workspace",
                "AGENT_DEFAULT", "fp", Map.of(), Map.of(), List.of("cases.json"), List.of("UNIT"), Map.of());
        return new AgentTaskWorkspaceRoute(
                UUID.randomUUID(), workspaceId, null, AgentTaskWorkspaceRouteStatus.RECOMMENDED,
                "Plan", "Plan only", "executor unavailable", 1.0, "planner",
                RouteOutcomeDescriptor.empty(), List.of(step), List.of(), Map.of(), Map.of(), null, null, null);
    }

    private static void assertStatus(Throwable error, HttpStatus status, String message) {
        assertThat(error).isInstanceOf(ResponseStatusException.class);
        ResponseStatusException response = (ResponseStatusException) error;
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getReason()).contains(message);
    }
}
