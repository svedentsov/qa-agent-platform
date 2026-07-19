package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore.StoredArtifact;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Executor;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactSet;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Result;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AnalysisBundle;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AnalysisStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AnalyzeCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ApprovalDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AuthoritativeRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DataScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DefectDraft;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceRef;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.JourneySnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.JourneyStage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ReproduceCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RetestCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RetestReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RetestStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunBinding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunLocator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.VerifiedRunReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyService;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyService.VerifiedFailureAnalysis;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.FlakinessHistoryPort;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import reactor.core.publisher.Mono;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class J3WorkspaceJourneyExecutorsTest {

    private static final UUID WORKSPACE_ID =
            UUID.fromString("71000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID =
            UUID.fromString("71000000-0000-0000-0000-000000000002");
    private static final UUID PROJECT_ID =
            UUID.fromString("71000000-0000-0000-0000-000000000003");
    private static final UUID SESSION_ID =
            UUID.fromString("71000000-0000-0000-0000-000000000004");
    private static final Instant NOW = Instant.parse("2026-07-13T10:00:00Z");
    private static final DataScope DATA_SCOPE =
            new DataScope("tenant-j3", PROJECT_ID.toString(), WORKSPACE_ID);

    @Test
    void normalizeVerifiesTheExactRunAlreadyRereadFromServerContext() {
        J3WorkspaceArtifactSupport support = support();
        DefectJourneyService service = mock(DefectJourneyService.class);
        J3NormalizeRunExecutor executor = new J3NormalizeRunExecutor(support, service);
        Command command = command(executor, "normalize-run", List.of("j3.normalized-run"));
        AuthoritativeRun official = mock(AuthoritativeRun.class);
        AnalyzeCommand analyze = analyze();
        VerifiedRunReceipt receipt = mock(VerifiedRunReceipt.class);
        doReturn(Mono.just(official)).when(support).officialRun(command);
        doReturn(analyze).when(support).analyzeCommand(command, official);
        when(service.verifyOriginalRun(analyze, official)).thenReturn(receipt);
        doReturn(Map.of("j3.normalized-run", Map.of("verified", true)))
                .when(support).artifacts(any(), any());

        Result result = executor.execute(command).block(Duration.ofSeconds(2));

        assertThat(result).isNotNull();
        assertThat(result.artifacts()).containsOnlyKeys("j3.normalized-run");
        verify(service).verifyOriginalRun(analyze, official);
    }

    @Test
    void clusterPersistsNotEvaluatedAndNeverReturnsPassedStepEvidence() {
        J3WorkspaceArtifactSupport support = support();
        DefectJourneyService service = mock(DefectJourneyService.class);
        FlakinessHistoryPort history = mock(FlakinessHistoryPort.class);
        J3FailureClusterExecutor executor = new J3FailureClusterExecutor(
                support, service, history);
        Command command = command(executor, "cluster-not-evaluated",
                List.of("j3.failure-clusters"));
        AnalyzeCommand analyze = analyze();
        VerifiedRunReceipt original = mock(VerifiedRunReceipt.class);
        J3NormalizedRunArtifact parent = new J3NormalizedRunArtifact(
                "j3-normalized-run-v1", analyze, original);
        VerifiedFailureAnalysis notEvaluated = new VerifiedFailureAnalysis(
                RUN_ID, DATA_SCOPE.scopeHash(), original, List.of(), List.of(),
                false, "VERIFIED_HISTORY_MISSING");
        JourneySnapshot stored = mock(JourneySnapshot.class);
        doReturn(Mono.just(parent)).when(support).parent(
                command, "j3.normalized-run", J3NormalizedRunArtifact.class);
        when(history.load(DATA_SCOPE, original)).thenReturn(Mono.just(List.of()));
        when(service.clusterVerified(analyze, original, List.of()))
                .thenReturn(notEvaluated);
        when(service.completeAnalysisVerified(analyze, notEvaluated))
                .thenReturn(Mono.just(stored));

        assertThatThrownBy(() -> executor.execute(command).block(Duration.ofSeconds(2)))
                .isInstanceOfSatisfying(
                        WorkspaceJourneyCapabilityUnavailableException.class, error -> {
                            assertThat(error.failureCode())
                                    .isEqualTo("VERIFIED_HISTORY_MISSING");
                            assertThat(error.disposition()).isEqualTo(
                                    AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);
                        });
        verify(service).completeAnalysisVerified(analyze, notEvaluated);
        verify(support, never()).artifacts(any(), any());
    }

    @Test
    void rootCauseKeepsNotEvaluatedOutOfThePassedPath() {
        J3WorkspaceArtifactSupport support = support();
        DefectJourneyService service = mock(DefectJourneyService.class);
        J3RootCauseExecutor executor = new J3RootCauseExecutor(support, service);
        Command command = command(executor, "root-cause-not-evaluated",
                List.of("j3.root-cause"));
        AnalyzeCommand analyze = analyze();
        VerifiedRunReceipt original = mock(VerifiedRunReceipt.class);
        VerifiedFailureAnalysis analysis = new VerifiedFailureAnalysis(
                RUN_ID, DATA_SCOPE.scopeHash(), original, List.of(), List.of(),
                false, "ROOT_CAUSE_INPUT_INCOMPLETE");
        J3FailureAnalysisArtifact parent = new J3FailureAnalysisArtifact(
                "j3-failure-analysis-v1", analyze, analysis);
        JourneySnapshot stored = mock(JourneySnapshot.class);
        AnalysisBundle storedAnalysis = mock(AnalysisBundle.class);
        when(stored.analysis()).thenReturn(storedAnalysis);
        when(storedAnalysis.status()).thenReturn(AnalysisStatus.NOT_EVALUATED);
        when(storedAnalysis.reasonCode()).thenReturn("ROOT_CAUSE_INPUT_INCOMPLETE");
        doReturn(Mono.just(parent)).when(support).parent(
                command, "j3.failure-clusters", J3FailureAnalysisArtifact.class);
        when(service.completeAnalysisVerified(analyze, analysis)).thenReturn(Mono.just(stored));

        assertThatThrownBy(() -> executor.execute(command).block(Duration.ofSeconds(2)))
                .isInstanceOfSatisfying(
                        WorkspaceJourneyCapabilityUnavailableException.class, error -> {
                            assertThat(error.failureCode())
                                    .isEqualTo("ROOT_CAUSE_INPUT_INCOMPLETE");
                            assertThat(error.disposition()).isEqualTo(
                                    AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);
                        });
        verify(support, never()).artifacts(any(), any());
    }

    @Test
    void reproductionUsesSeparateVerifiedConfigurationAndExactApprovalId() {
        J3WorkspaceArtifactSupport support = support();
        DefectJourneyService service = mock(DefectJourneyService.class);
        J3ReproductionAuthorizationBoundary reproduction =
                mock(J3ReproductionAuthorizationBoundary.class);
        J3DefectApprovalBoundary approval = mock(J3DefectApprovalBoundary.class);
        J3ApprovedDefectExecutor executor = new J3ApprovedDefectExecutor(
                support, service, reproduction, approval);
        Command command = command(executor, "approved-defect",
                List.of("j3.defect-receipt"));
        JourneySnapshot analyzed = analyzedSnapshot();
        JourneySnapshot reproduced = snapshot(JourneyStage.REPRODUCED, NOW.plusSeconds(2));
        J3RootCauseArtifact parent = new J3RootCauseArtifact(
                "j3-root-cause-snapshot-v1", analyzed);
        String originalConfiguration = sha("original-configuration");
        String reproductionConfiguration = sha("separate-reproduction-configuration");
        String targetHash = sha("reproduction-target");
        VerifiedRunReceipt originalRun = mock(VerifiedRunReceipt.class);
        RunBinding originalBinding = mock(RunBinding.class);
        when(analyzed.originalRun()).thenReturn(originalRun);
        when(originalRun.binding()).thenReturn(originalBinding);
        when(originalBinding.configurationHash()).thenReturn(originalConfiguration);
        doReturn(Mono.just(parent)).when(support).parent(
                command, "j3.root-cause", J3RootCauseArtifact.class);
        doReturn(targetHash).when(support).reproductionTargetHash(
                analyzed, reproductionConfiguration);
        when(reproduction.authorize(any())).thenReturn(Mono.just(
                new J3ReproductionAuthorizationBoundary.Authorization(
                        reproductionConfiguration,
                        evidence(EvidenceKind.REPRODUCTION_PLAN, targetHash, NOW.plusSeconds(1)),
                        NOW.plusSeconds(1))));
        when(service.reproduce(any())).thenReturn(Mono.just(reproduced));
        when(approval.authorize(any())).thenAnswer(invocation -> {
            J3DefectApprovalBoundary.AuthorizationCommand request =
                    invocation.getArgument(0);
            UUID wrongApprovalId = new UUID(
                    request.approvalId().getMostSignificantBits() ^ 1L,
                    request.approvalId().getLeastSignificantBits());
            return Mono.just(new J3DefectApprovalBoundary.Decision(
                    wrongApprovalId, "reviewer-j3", ApprovalDecision.APPROVED,
                    evidence(EvidenceKind.APPROVAL, sha("approval"), NOW.plusSeconds(3)),
                    mock(DefectDraft.class), NOW.plusSeconds(3)));
        });

        assertThatThrownBy(() -> executor.execute(command).block(Duration.ofSeconds(2)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J3_DEFECT_APPROVAL_ID_MISMATCH");

        ArgumentCaptor<ReproduceCommand> commands =
                ArgumentCaptor.forClass(ReproduceCommand.class);
        verify(service).reproduce(commands.capture());
        assertThat(commands.getValue().configurationHash())
                .isEqualTo(reproductionConfiguration)
                .isNotEqualTo(analyzed.originalRun().binding().configurationHash());
        verify(service, never()).approveDefect(any());
        verify(service, never()).createDefect(any());
    }

    @Test
    void invalidReproductionEvidenceStopsBeforeAnyExternalRun() {
        J3WorkspaceArtifactSupport support = support();
        DefectJourneyService service = mock(DefectJourneyService.class);
        J3ReproductionAuthorizationBoundary reproduction =
                mock(J3ReproductionAuthorizationBoundary.class);
        J3DefectApprovalBoundary approval = mock(J3DefectApprovalBoundary.class);
        J3ApprovedDefectExecutor executor = new J3ApprovedDefectExecutor(
                support, service, reproduction, approval);
        Command command = command(executor, "forged-reproduction",
                List.of("j3.defect-receipt"));
        JourneySnapshot analyzed = analyzedSnapshot();
        J3RootCauseArtifact parent = new J3RootCauseArtifact(
                "j3-root-cause-snapshot-v1", analyzed);
        String configuration = sha("reproduction-configuration");
        doReturn(Mono.just(parent)).when(support).parent(
                command, "j3.root-cause", J3RootCauseArtifact.class);
        doReturn(sha("exact-target")).when(support)
                .reproductionTargetHash(analyzed, configuration);
        when(reproduction.authorize(any())).thenReturn(Mono.just(
                new J3ReproductionAuthorizationBoundary.Authorization(
                        configuration,
                        evidence(EvidenceKind.REPRODUCTION_PLAN,
                                sha("forged-target"), NOW.plusSeconds(1)),
                        NOW.plusSeconds(1))));

        assertThatThrownBy(() -> executor.execute(command).block(Duration.ofSeconds(2)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J3_REPRODUCTION_AUTHORIZATION_EVIDENCE_INVALID");
        verifyNoInteractions(service, approval);
    }

    @Test
    void failedRetestCanNeverProduceSuccessfulStepEvidence() {
        J3WorkspaceArtifactSupport support = support();
        DefectJourneyService service = mock(DefectJourneyService.class);
        J3RetestAuthorizationBoundary boundary = mock(J3RetestAuthorizationBoundary.class);
        J3VerifiedRetestExecutor executor = new J3VerifiedRetestExecutor(
                support, service, boundary);
        Command command = command(executor, "failed-retest",
                List.of("j3.retest-receipt"));
        JourneySnapshot defect = snapshot(JourneyStage.DEFECT_CREATED, NOW);
        J3DefectReceiptArtifact parent = mock(J3DefectReceiptArtifact.class);
        when(parent.snapshot()).thenReturn(defect);
        String fixedCommit = "b".repeat(64);
        String configuration = sha("retest-configuration");
        String target = sha("retest-target");
        doReturn(Mono.just(parent)).when(support).parent(
                command, "j3.defect-receipt", J3DefectReceiptArtifact.class);
        doReturn(target).when(support).retestTargetHash(
                defect, fixedCommit, configuration);
        when(boundary.authorize(any())).thenReturn(Mono.just(
                new J3RetestAuthorizationBoundary.Authorization(
                        fixedCommit, configuration,
                        evidence(EvidenceKind.RETEST, target, NOW.plusSeconds(1)),
                        NOW.plusSeconds(1))));
        JourneySnapshot failed = mock(JourneySnapshot.class);
        RetestReceipt receipt = mock(RetestReceipt.class);
        when(receipt.status()).thenReturn(RetestStatus.FAILED);
        when(failed.retestReceipt()).thenReturn(Optional.of(receipt));
        when(service.retest(any())).thenReturn(Mono.just(failed));

        assertThatThrownBy(() -> executor.execute(command).block(Duration.ofSeconds(2)))
                .isInstanceOfSatisfying(
                        WorkspaceJourneyCapabilityUnavailableException.class, error -> {
                            assertThat(error.failureCode()).isEqualTo("J3_RETEST_NOT_PASSED");
                            assertThat(error.disposition()).isEqualTo(
                                    AgentTaskExecutionHandler.Disposition.FAILED);
                        });
        ArgumentCaptor<RetestCommand> commands = ArgumentCaptor.forClass(RetestCommand.class);
        verify(service).retest(commands.capture());
        assertThat(commands.getValue().fixedCommitHash()).isEqualTo(fixedCommit);
        assertThat(commands.getValue().configurationHash()).isEqualTo(configuration);
        verify(support, never()).artifacts(any(), any());
    }

    @Test
    void parentArtifactMustBelongToTheExactParentStepAndTask() {
        WorkspaceExecutionArtifactStore store = mock(WorkspaceExecutionArtifactStore.class);
        J3WorkspaceArtifactSupport support = new J3WorkspaceArtifactSupport(
                mock(WorkspaceJourneyContextArtifactReader.class), store,
                new ObjectMapper().findAndRegisterModules());
        J3NormalizeRunExecutor executor = new J3NormalizeRunExecutor(
                support, mock(DefectJourneyService.class));
        UUID artifactId = UUID.fromString("73000000-0000-0000-0000-000000000001");
        UUID parentStepId = UUID.fromString("73000000-0000-0000-0000-000000000002");
        UUID parentTaskId = UUID.fromString("73000000-0000-0000-0000-000000000003");
        String contentHash = sha("parent-content");
        ParentArtifactReference reference = new ParentArtifactReference(
                artifactId, "j3.normalized-run", contentHash, 2,
                parentStepId, parentTaskId,
                UUID.fromString("73000000-0000-0000-0000-000000000004"),
                sha("receipt"), "j3-receipt-verifier", "j3-verification",
                sha("verification-evidence"), NOW);
        Command command = new Command(
                WORKSPACE_ID, RUN_ID,
                UUID.fromString("73000000-0000-0000-0000-000000000005"),
                "read-parent", executor.binding(),
                new Scope("tenant-j3", PROJECT_ID, SESSION_ID),
                Optional.of(new Authority(
                        sha("workspace-scope"), sha("assistant-plan"),
                        sha("assistant-binding"), List.of())),
                ParentArtifactSet.exact(List.of(reference)), "a".repeat(64), Map.of(),
                List.of("j3.normalized-run"), List.of("schema", "binding"));
        StoredArtifact substituted = new StoredArtifact(
                artifactId, WORKSPACE_ID,
                UUID.fromString("73000000-0000-0000-0000-000000000006"),
                RUN_ID,
                UUID.fromString("73000000-0000-0000-0000-000000000007"),
                parentTaskId,
                "tenant-j3", PROJECT_ID, SESSION_ID,
                "j3.normalized-run", contentHash, 2, "{}", NOW);
        when(store.find(artifactId)).thenReturn(Mono.just(substituted));

        assertThatThrownBy(() -> support.parent(
                        command, "j3.normalized-run", J3NormalizedRunArtifact.class)
                .block(Duration.ofSeconds(2)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J3_PARENT_ARTIFACT_PROVENANCE_MISMATCH");
    }

    @Test
    void defectExecutorBeanRequiresTheSeparateReproductionBoundary() {
        Method method = Arrays.stream(
                        J3WorkspaceJourneyExecutorConfiguration.class.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals("j3ApprovedDefectExecutor"))
                .findFirst().orElseThrow();
        ConditionalOnBean condition = method.getAnnotation(ConditionalOnBean.class);

        assertThat(condition).isNotNull();
        assertThat(condition.value()).contains(
                J3ReproductionAuthorizationBoundary.class,
                J3DefectApprovalBoundary.class);
    }

    private J3WorkspaceArtifactSupport support() {
        return spy(new J3WorkspaceArtifactSupport(
                mock(WorkspaceJourneyContextArtifactReader.class),
                mock(WorkspaceExecutionArtifactStore.class),
                new ObjectMapper().findAndRegisterModules()));
    }

    private AnalyzeCommand analyze() {
        return new AnalyzeCommand(
                RUN_ID, DATA_SCOPE,
                UUID.fromString("72000000-0000-0000-0000-000000000001"),
                new RunLocator(
                        "test-provider", "project-j3", "pipeline-j3", "run-j3", 1),
                "a".repeat(40), List.of("test-orders"), sha("original-configuration"),
                sha("source"), "j3-analyze-test", NOW);
    }

    private JourneySnapshot analyzedSnapshot() {
        JourneySnapshot snapshot = snapshot(JourneyStage.ANALYZED, NOW);
        AnalysisBundle analysis = snapshot.analysis();
        when(analysis.status()).thenReturn(AnalysisStatus.READY);
        return snapshot;
    }

    private JourneySnapshot snapshot(JourneyStage stage, Instant createdAt) {
        JourneySnapshot snapshot = mock(JourneySnapshot.class);
        AnalysisBundle analysis = mock(AnalysisBundle.class);
        when(snapshot.stage()).thenReturn(stage);
        when(snapshot.analysis()).thenReturn(analysis);
        when(snapshot.scope()).thenReturn(DATA_SCOPE);
        when(snapshot.journeyId()).thenReturn(RUN_ID);
        when(snapshot.createdAt()).thenReturn(createdAt);
        when(snapshot.snapshotHash()).thenReturn(sha("snapshot:" + stage + ':' + createdAt));
        return snapshot;
    }

    private EvidenceRef evidence(EvidenceKind kind, String contentHash, Instant observedAt) {
        return new EvidenceRef(
                UUID.nameUUIDFromBytes((kind + ":" + contentHash)
                        .getBytes(StandardCharsets.UTF_8)),
                DATA_SCOPE.scopeHash(), kind, contentHash, EvidenceIntegrity.VERIFIED,
                "fixture-j3-authority", "subject-j3", observedAt);
    }

    private Command command(Executor executor, String stepKey, List<String> artifacts) {
        return new Command(
                WORKSPACE_ID, RUN_ID,
                UUID.nameUUIDFromBytes(stepKey.getBytes(StandardCharsets.UTF_8)),
                stepKey, executor.binding(), new Scope("tenant-j3", PROJECT_ID, SESSION_ID),
                Optional.of(new Authority(
                        sha("workspace-scope"), sha("assistant-plan"),
                        sha("assistant-binding"), List.of())),
                ParentArtifactSet.exact(List.of()), "a".repeat(64), Map.of(),
                artifacts, List.of("schema", "binding"));
    }

    private String sha(String value) {
        try {
            return java.util.HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
