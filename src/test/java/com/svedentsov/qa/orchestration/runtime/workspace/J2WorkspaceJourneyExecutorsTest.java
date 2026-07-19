package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore.StoredArtifact;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Executor;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactSet;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Result;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.AffectedTestResolverPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.ImpactRegressionJourneyService;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiGateway;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiReceiptVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.AffectedTest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.AffectedTestSet;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.AuthoritativeCiRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ChangeImpact;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ChangedFile;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CiExecutionCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CiApprovalTarget;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CiOutcome;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CiRunHandle;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CiRunRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CommitBinding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.DiffSnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.EvidenceIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.EvidenceRef;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ImpactKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ImpactTarget;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.PrepareCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.RegressionAssessment;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.RegressionEvaluation;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.RegressionPlan;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.RiskLevel;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ScmDiffRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ServerCiApprovalClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.SelectionReason;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.TestType;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.VerifiedCiReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.VerifiedCiApproval;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionImpactAnalyzerPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionJourneyProperties;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionScmPort;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionSelectionEvaluator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionSuitePrioritizer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class J2WorkspaceJourneyExecutorsTest {

    private static final UUID WORKSPACE_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000003");
    private static final UUID SESSION_ID = UUID.fromString("10000000-0000-0000-0000-000000000004");
    private static final Instant NOW = Instant.parse("2026-07-12T10:15:30Z");
    private static final String BASE_COMMIT = "a".repeat(40);
    private static final String HEAD_COMMIT = "b".repeat(40);

    @Test
    void diffUsesTheExactContextRejectsAnotherRepositoryAndReplaysIdentically() {
        Fixture fixture = fixture();
        J2WorkspaceArtifactSupport support = support();
        RegressionScmPort scm = mock(RegressionScmPort.class);
        J2DiffExecutor executor = new J2DiffExecutor(support, scm);
        Command command = command(executor, "diff", List.of("j2.resolved-diff"));
        doReturn(Mono.just(fixture.context())).when(support).changeSet(command);
        when(scm.freeze(any())).thenReturn(Mono.just(fixture.diff()));

        Result first = executor.execute(command).block(Duration.ofSeconds(2));
        Result replay = executor.execute(command).block(Duration.ofSeconds(2));

        assertThat(replay).isEqualTo(first);
        ArgumentCaptor<ScmDiffRequest> requests = ArgumentCaptor.forClass(ScmDiffRequest.class);
        verify(scm, times(2)).freeze(requests.capture());
        assertThat(requests.getAllValues()).containsOnly(new ScmDiffRequest(
                WORKSPACE_ID, fixture.context().repositoryId(), fixture.context().baseRef(),
                fixture.context().baseCommit(), fixture.context().headRef(), fixture.context().headCommit(),
                fixture.context().evidenceHash(), fixture.context().observedAt()));
        J2ResolvedDiffArtifact artifact = mapper().convertValue(
                first.artifacts().get("j2.resolved-diff"), J2ResolvedDiffArtifact.class);
        assertThat(artifact.diff()).isEqualTo(fixture.diff());
        assertThat(artifact.contextEvidenceHash()).isEqualTo(fixture.context().evidenceHash());

        DiffSnapshot foreign = diff(fixture.context(), "repo/foreign");
        when(scm.freeze(any())).thenReturn(Mono.just(foreign));
        assertThatThrownBy(() -> executor.execute(command).block(Duration.ofSeconds(2)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J2_DIFF_CONTEXT_BINDING_INVALID");
    }

    @Test
    void impactUsesOnlyTheResolvedDiffRejectsPathsOutsideItAndReplaysIdentically() {
        Fixture fixture = fixture();
        J2WorkspaceArtifactSupport support = support();
        RegressionImpactAnalyzerPort analyzer = mock(RegressionImpactAnalyzerPort.class);
        AffectedTestResolverPort resolver = mock(AffectedTestResolverPort.class);
        J2ImpactExecutor executor = new J2ImpactExecutor(support, analyzer, resolver);
        Command command = command(executor, "impact",
                List.of("j2.change-impact", "j2.affected-test-set"));
        J2ResolvedDiffArtifact source = new J2ResolvedDiffArtifact(
                "j2-resolved-diff-v1", fixture.context().evidenceHash(), fixture.diff());
        doReturn(Mono.just(source)).when(support).parent(
                command, "j2.resolved-diff", J2ResolvedDiffArtifact.class);
        when(analyzer.analyze(fixture.diff())).thenReturn(Mono.just(fixture.impact()));
        when(resolver.resolve(fixture.diff(), fixture.impact())).thenReturn(Mono.just(fixture.tests()));

        Result first = executor.execute(command).block(Duration.ofSeconds(2));
        Result replay = executor.execute(command).block(Duration.ofSeconds(2));

        assertThat(replay).isEqualTo(first);
        verify(analyzer, times(2)).analyze(fixture.diff());
        verify(resolver, times(2)).resolve(fixture.diff(), fixture.impact());
        J2ImpactArtifact impactArtifact = mapper().convertValue(
                first.artifacts().get("j2.change-impact"), J2ImpactArtifact.class);
        assertThat(impactArtifact.diff()).isEqualTo(fixture.diff());
        assertThat(impactArtifact.impact()).isEqualTo(fixture.impact());

        ChangeImpact foreignImpact = impact(fixture.diff(), "src/main/java/example/Foreign.java");
        AffectedTestSet reboundTests = affected(fixture.diff(), foreignImpact);
        when(analyzer.analyze(fixture.diff())).thenReturn(Mono.just(foreignImpact));
        when(resolver.resolve(fixture.diff(), foreignImpact)).thenReturn(Mono.just(reboundTests));
        assertThatThrownBy(() -> executor.execute(command).block(Duration.ofSeconds(2)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J2_IMPACT_PATH_OUTSIDE_DIFF");
    }

    @Test
    void planPersistsTheAlreadyVerifiedArtifactsWithoutRecreatingThem() {
        Fixture fixture = fixture();
        J2WorkspaceArtifactSupport support = support();
        ImpactRegressionJourneyService service = mock(ImpactRegressionJourneyService.class);
        J2PlanExecutor executor = new J2PlanExecutor(support, service);
        Command command = command(executor, "plan", List.of("j2.regression-plan"));
        J2ImpactArtifact impact = new J2ImpactArtifact(
                "j2-change-impact-v1", fixture.context().evidenceHash(),
                fixture.diff(), fixture.impact());
        J2AffectedTestsArtifact tests = new J2AffectedTestsArtifact(
                "j2-affected-test-set-v1", fixture.tests());
        doReturn(Mono.just(impact)).when(support).parent(
                command, "j2.change-impact", J2ImpactArtifact.class);
        doReturn(Mono.just(tests)).when(support).parent(
                command, "j2.affected-test-set", J2AffectedTestsArtifact.class);
        when(service.prepareVerified(any(), eq(fixture.diff()), eq(fixture.impact()), eq(fixture.tests())))
                .thenReturn(Mono.just(fixture.assessment()));

        Result first = executor.execute(command).block(Duration.ofSeconds(2));
        Result replay = executor.execute(command).block(Duration.ofSeconds(2));

        assertThat(replay).isEqualTo(first);
        ArgumentCaptor<PrepareCommand> prepares = ArgumentCaptor.forClass(PrepareCommand.class);
        verify(service, times(2)).prepareVerified(
                prepares.capture(), eq(fixture.diff()), eq(fixture.impact()), eq(fixture.tests()));
        assertThat(prepares.getAllValues()).containsOnly(new PrepareCommand(
                RUN_ID, WORKSPACE_ID, fixture.diff().repositoryId(),
                fixture.diff().base().ref(), fixture.diff().base().commitHash(),
                fixture.diff().head().ref(), fixture.diff().head().commitHash(),
                fixture.context().evidenceHash(), "j2-plan-" + command.stepId(),
                fixture.diff().observedAt()));
        J2PlanArtifact artifact = mapper().convertValue(
                first.artifacts().get("j2.regression-plan"), J2PlanArtifact.class);
        assertThat(artifact.assessment()).isEqualTo(fixture.assessment());
    }

    @Test
    void planPersistsNotEvaluatedAsAnExactBusinessResult() {
        Fixture fixture = fixture();
        RegressionAssessment notEvaluated = notEvaluatedAssessment(fixture);
        J2WorkspaceArtifactSupport support = support();
        ImpactRegressionJourneyService service = mock(ImpactRegressionJourneyService.class);
        J2PlanExecutor executor = new J2PlanExecutor(support, service);
        Command command = command(executor, "plan-not-evaluated", List.of("j2.regression-plan"));
        J2ImpactArtifact impact = new J2ImpactArtifact(
                "j2-change-impact-v1", fixture.context().evidenceHash(),
                notEvaluated.diff(), notEvaluated.impact());
        J2AffectedTestsArtifact tests = new J2AffectedTestsArtifact(
                "j2-affected-test-set-v1", notEvaluated.affectedTests());
        doReturn(Mono.just(impact)).when(support).parent(
                command, "j2.change-impact", J2ImpactArtifact.class);
        doReturn(Mono.just(tests)).when(support).parent(
                command, "j2.affected-test-set", J2AffectedTestsArtifact.class);
        when(service.prepareVerified(any(), eq(notEvaluated.diff()), eq(notEvaluated.impact()),
                eq(notEvaluated.affectedTests()))).thenReturn(Mono.just(notEvaluated));

        Result result = executor.execute(command).block(Duration.ofSeconds(2));

        assertThat(result.summary()).contains("NOT_EVALUATED").contains("AFFECTED_TESTS_MISSING");
        J2PlanArtifact artifact = mapper().convertValue(
                result.artifacts().get("j2.regression-plan"), J2PlanArtifact.class);
        assertThat(artifact.assessment()).isEqualTo(notEvaluated);
    }

    @Test
    void ciDoesNotAskForApprovalOrRunTestsWhenPlanIsNotEvaluated() {
        Fixture fixture = fixture();
        RegressionAssessment notEvaluated = notEvaluatedAssessment(fixture);
        J2WorkspaceArtifactSupport support = support();
        ImpactRegressionJourneyService service = mock(ImpactRegressionJourneyService.class);
        RegressionCiGateway gateway = mock(RegressionCiGateway.class);
        J2RegressionCiApprovalBoundary approvalBoundary = mock(J2RegressionCiApprovalBoundary.class);
        J2CiExecutor executor = new J2CiExecutor(support, service, gateway, approvalBoundary);
        Command command = command(executor, "ci-not-evaluated", List.of("j2.ci-run-receipt"));
        doReturn(Mono.just(new J2PlanArtifact(
                "j2-regression-plan-v1", notEvaluated))).when(support).parent(
                command, "j2.regression-plan", J2PlanArtifact.class);

        assertThatThrownBy(() -> executor.execute(command).block(Duration.ofSeconds(2)))
                .isInstanceOfSatisfying(WorkspaceJourneyCapabilityUnavailableException.class, error -> {
                    assertThat(error.failureCode()).isEqualTo("AFFECTED_TESTS_MISSING");
                    assertThat(error.disposition()).isEqualTo(
                            AgentTaskExecutionHandler.Disposition.NOT_EVALUATED);
                });
        verifyNoInteractions(gateway, approvalBoundary, service);
    }

    @Test
    void ciBindsThePlanToTheRealConfigurationAndUsesStableRequestIdsOnReplay() {
        Fixture fixture = fixture();
        J2WorkspaceArtifactSupport support = support();
        ImpactRegressionJourneyService service = mock(ImpactRegressionJourneyService.class);
        RegressionCiGateway gateway = mock(RegressionCiGateway.class);
        J2RegressionCiApprovalBoundary approvalBoundary = mock(J2RegressionCiApprovalBoundary.class);
        String configurationHash = sha("local-gradle-ci-configuration");
        when(gateway.configurationHash()).thenReturn(configurationHash);
        when(approvalBoundary.authorize(any())).thenAnswer(invocation -> {
            J2RegressionCiApprovalBoundary.AuthorizationCommand authorization = invocation.getArgument(0);
            return Mono.just(approval(
                    fixture.assessment(), sha("workspace-scope"), configurationHash,
                    authorization.ciStepId(), authorization.ciRequestId(),
                    authorization.ciIdempotencyKey()));
        });
        J2CiExecutor executor = new J2CiExecutor(support, service, gateway, approvalBoundary);
        Command command = command(executor, "ci", List.of("j2.ci-run-receipt"));
        doReturn(Mono.just(new J2PlanArtifact(
                "j2-regression-plan-v1", fixture.assessment()))).when(support).parent(
                command, "j2.regression-plan", J2PlanArtifact.class);
        when(service.executeCi(any())).thenAnswer(invocation -> Mono.just(
                receipt(invocation.getArgument(0), CiOutcome.SUCCEEDED, 0)));

        Result first = executor.execute(command).block(Duration.ofSeconds(2));
        Result replay = executor.execute(command).block(Duration.ofSeconds(2));

        assertThat(replay).isEqualTo(first);
        ArgumentCaptor<CiExecutionCommand> commands = ArgumentCaptor.forClass(CiExecutionCommand.class);
        verify(service, times(2)).executeCi(commands.capture());
        assertThat(commands.getAllValues().get(0)).isEqualTo(commands.getAllValues().get(1));
        assertThat(commands.getAllValues().get(0).ciConfigurationHash()).isEqualTo(configurationHash);
        assertThat(commands.getAllValues().get(0).scopeHash()).isEqualTo(sha("workspace-scope"));
        assertThat(commands.getAllValues().get(0).approvalClaim().target().ciStepId())
                .isEqualTo(command.stepId());
        assertThat(commands.getAllValues().get(0).assessment()).isEqualTo(fixture.assessment());
        J2CiReceiptArtifact artifact = mapper().convertValue(
                first.artifacts().get("j2.ci-run-receipt"), J2CiReceiptArtifact.class);
        assertThat(artifact.receipt().binding().ciConfigurationHash()).isEqualTo(configurationHash);
        assertThat(artifact.receipt().executedTestIds())
                .containsExactlyElementsOf(fixture.assessment().plan().selectedTests().stream()
                        .map(test -> test.testId()).toList());
    }

    @Test
    void ciNeverReportsSuccessForAValidFailedRun() {
        Fixture fixture = fixture();
        J2WorkspaceArtifactSupport support = support();
        ImpactRegressionJourneyService service = mock(ImpactRegressionJourneyService.class);
        RegressionCiGateway gateway = mock(RegressionCiGateway.class);
        J2RegressionCiApprovalBoundary approvalBoundary = mock(J2RegressionCiApprovalBoundary.class);
        when(gateway.configurationHash()).thenReturn(sha("local-gradle-ci-configuration"));
        when(approvalBoundary.authorize(any())).thenAnswer(invocation -> {
            J2RegressionCiApprovalBoundary.AuthorizationCommand authorization = invocation.getArgument(0);
            return Mono.just(approval(
                    fixture.assessment(), sha("workspace-scope"),
                    sha("local-gradle-ci-configuration"), authorization.ciStepId(),
                    authorization.ciRequestId(), authorization.ciIdempotencyKey()));
        });
        J2CiExecutor executor = new J2CiExecutor(support, service, gateway, approvalBoundary);
        Command command = command(executor, "ci-failed", List.of("j2.ci-run-receipt"));
        doReturn(Mono.just(new J2PlanArtifact(
                "j2-regression-plan-v1", fixture.assessment()))).when(support).parent(
                command, "j2.regression-plan", J2PlanArtifact.class);
        when(service.executeCi(any())).thenAnswer(invocation -> Mono.just(
                receipt(invocation.getArgument(0), CiOutcome.FAILED, 1)));

        assertThatThrownBy(() -> executor.execute(command).block(Duration.ofSeconds(2)))
                .isInstanceOfSatisfying(WorkspaceJourneyCapabilityUnavailableException.class, error -> {
                    assertThat(error.failureCode()).isEqualTo("J2_CI_RUN_NOT_SUCCESSFUL");
                    assertThat(error.disposition()).isEqualTo(AgentTaskExecutionHandler.Disposition.FAILED);
                });
    }

    @Test
    void parentArtifactReaderRejectsForeignScopeAndTamperedEnvelope() throws Exception {
        ObjectMapper mapper = mapper();
        WorkspaceExecutionArtifactStore store = mock(WorkspaceExecutionArtifactStore.class);
        J2WorkspaceArtifactSupport support = new J2WorkspaceArtifactSupport(
                mock(WorkspaceJourneyContextArtifactReader.class), store, mapper);
        Fixture fixture = fixture();
        J2ResolvedDiffArtifact value = new J2ResolvedDiffArtifact(
                "j2-resolved-diff-v1", fixture.context().evidenceHash(), fixture.diff());
        String validPayload = envelope(mapper, "j2.resolved-diff", value, false);
        ParentArtifactReference validReference = parentReference("j2.resolved-diff", validPayload);
        J2ImpactExecutor executor = new J2ImpactExecutor(
                support, mock(RegressionImpactAnalyzerPort.class), mock(AffectedTestResolverPort.class));
        Command foreignCommand = command(executor, "foreign-parent",
                List.of("j2.change-impact", "j2.affected-test-set"), List.of(validReference));
        when(store.find(validReference.artifactId())).thenReturn(Mono.just(stored(
                validReference, UUID.fromString("90000000-0000-0000-0000-000000000099"), validPayload)));

        assertThatThrownBy(() -> support.parent(
                        foreignCommand, "j2.resolved-diff", J2ResolvedDiffArtifact.class)
                .block(Duration.ofSeconds(2)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J2_PARENT_ARTIFACT_PROVENANCE_MISMATCH");

        String tamperedPayload = envelope(mapper, "j2.resolved-diff", value, true);
        ParentArtifactReference tamperedReference = parentReference("j2.resolved-diff", tamperedPayload);
        Command tamperedCommand = command(executor, "tampered-parent",
                List.of("j2.change-impact", "j2.affected-test-set"), List.of(tamperedReference));
        when(store.find(tamperedReference.artifactId())).thenReturn(Mono.just(stored(
                tamperedReference, WORKSPACE_ID, tamperedPayload)));

        assertThatThrownBy(() -> support.parent(
                        tamperedCommand, "j2.resolved-diff", J2ResolvedDiffArtifact.class)
                .block(Duration.ofSeconds(2)))
                .isInstanceOf(SecurityException.class)
                .hasMessage("J2_PARENT_ARTIFACT_SHAPE_INVALID");
    }

    private J2WorkspaceArtifactSupport support() {
        return spy(new J2WorkspaceArtifactSupport(
                mock(WorkspaceJourneyContextArtifactReader.class),
                mock(WorkspaceExecutionArtifactStore.class), mapper()));
    }

    private ObjectMapper mapper() {
        return new ObjectMapper().findAndRegisterModules();
    }

    private Command command(Executor executor, String stepKey, List<String> expectedArtifacts) {
        return command(executor, stepKey, expectedArtifacts, List.of());
    }

    private Command command(
            Executor executor,
            String stepKey,
            List<String> expectedArtifacts,
            List<ParentArtifactReference> parents
    ) {
        return new Command(
                WORKSPACE_ID, RUN_ID, UUID.nameUUIDFromBytes(stepKey.getBytes(StandardCharsets.UTF_8)), stepKey,
                executor.binding(), new Scope("tenant-a", PROJECT_ID, SESSION_ID),
                Optional.of(new Authority(
                        sha("workspace-scope"), sha("assistant-plan"),
                        sha("assistant-binding"), List.of())),
                ParentArtifactSet.exact(parents), "a".repeat(64), Map.of(), expectedArtifacts,
                List.of("schema", "binding"));
    }

    private Fixture fixture() {
        WorkspaceJourneyChangeSetContext context = new WorkspaceJourneyChangeSetContext(
                "repo/main", "main", BASE_COMMIT, "feature/j2", HEAD_COMMIT,
                NOW, sha("change-set-context"));
        DiffSnapshot diff = diff(context, context.repositoryId());
        ChangeImpact impact = impact(diff, diff.changedFiles().getFirst().path());
        AffectedTestSet tests = affected(diff, impact);
        RegressionPlan plan = new RegressionSuitePrioritizer(
                new RegressionJourneyProperties()).prioritize(diff, impact, tests);
        RegressionEvaluation evaluation = new RegressionSelectionEvaluator(
                new RegressionJourneyProperties()).evaluate(plan, Optional.empty());
        RegressionAssessment unhashed = new RegressionAssessment(
                RUN_ID, WORKSPACE_ID, "prepare:j2:workspace", diff, impact, tests, plan, evaluation,
                diff.observedAt(), "0".repeat(64));
        RegressionAssessment assessment = new RegressionAssessment(
                unhashed.journeyId(), unhashed.workspaceId(), unhashed.idempotencyKey(),
                unhashed.diff(), unhashed.impact(), unhashed.affectedTests(), unhashed.plan(),
                unhashed.evaluation(), unhashed.createdAt(), RegressionHashing.assessmentHash(unhashed));
        return new Fixture(context, diff, impact, tests, assessment);
    }

    private RegressionAssessment notEvaluatedAssessment(Fixture fixture) {
        AffectedTestSet unhashedTests = new AffectedTestSet(
                fixture.diff().snapshotHash(), fixture.impact().impactHash(),
                List.of(), List.of(), "0".repeat(64));
        AffectedTestSet tests = new AffectedTestSet(
                unhashedTests.diffSnapshotHash(), unhashedTests.impactHash(),
                unhashedTests.tests(), unhashedTests.unknownAreas(),
                RegressionHashing.affectedTestSetHash(unhashedTests));
        RegressionPlan plan = new RegressionSuitePrioritizer(
                new RegressionJourneyProperties()).prioritize(fixture.diff(), fixture.impact(), tests);
        RegressionEvaluation evaluation = new RegressionSelectionEvaluator(
                new RegressionJourneyProperties()).evaluate(plan, Optional.empty());
        RegressionAssessment unhashed = new RegressionAssessment(
                RUN_ID, WORKSPACE_ID, "prepare:j2:not-evaluated", fixture.diff(), fixture.impact(),
                tests, plan, evaluation, fixture.diff().observedAt(), "0".repeat(64));
        return new RegressionAssessment(
                unhashed.journeyId(), unhashed.workspaceId(), unhashed.idempotencyKey(),
                unhashed.diff(), unhashed.impact(), unhashed.affectedTests(), unhashed.plan(),
                unhashed.evaluation(), unhashed.createdAt(), RegressionHashing.assessmentHash(unhashed));
    }

    private DiffSnapshot diff(WorkspaceJourneyChangeSetContext context, String repositoryId) {
        String diffHash = sha("exact-diff");
        DiffSnapshot unhashed = new DiffSnapshot(
                UUID.fromString("20000000-0000-0000-0000-000000000001"), WORKSPACE_ID, repositoryId,
                new CommitBinding(context.baseRef(), context.baseCommit()),
                new CommitBinding(context.headRef(), context.headCommit()), context.baseCommit(), diffHash,
                List.of(new ChangedFile(
                        "src/main/java/example/OrderService.java", "",
                        com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ChangeKind.MODIFIED,
                        sha("order-service-patch"), 12, 3)),
                List.of(
                        evidence("diff", EvidenceKind.SCM_DIFF, diffHash, NOW.plusSeconds(1)),
                        evidence("context", EvidenceKind.SCM_DIFF,
                                context.evidenceHash(), NOW.plusSeconds(1))),
                NOW.plusSeconds(1), "0".repeat(64));
        return new DiffSnapshot(
                unhashed.snapshotId(), unhashed.workspaceId(), unhashed.repositoryId(), unhashed.base(),
                unhashed.head(), unhashed.mergeBaseCommit(), unhashed.diffHash(), unhashed.changedFiles(),
                unhashed.evidence(), unhashed.observedAt(), RegressionHashing.diffSnapshotHash(unhashed));
    }

    private ChangeImpact impact(DiffSnapshot diff, String changedPath) {
        ChangeImpact unhashed = new ChangeImpact(
                diff.snapshotHash(),
                List.of(new ImpactTarget(
                        "component:orders", ImpactKind.COMPONENT, RiskLevel.HIGH, 9_000,
                        List.of(changedPath),
                        List.of(evidence("impact", EvidenceKind.STATIC_ANALYSIS,
                                sha("static-analysis"), diff.observedAt())))),
                List.of(), "0".repeat(64));
        return new ChangeImpact(
                unhashed.diffSnapshotHash(), unhashed.targets(), unhashed.unknownAreas(),
                RegressionHashing.impactHash(unhashed));
    }

    private AffectedTestSet affected(DiffSnapshot diff, ChangeImpact impact) {
        AffectedTest test = new AffectedTest(
                "example.OrderServiceTest", TestType.UNIT,
                "src/test/java/example/OrderServiceTest.java", 2_000, 500, 100, 9_000,
                RiskLevel.HIGH, List.of("component:orders"), List.of(),
                Set.of(SelectionReason.DIRECT_FILE_MAPPING),
                List.of(evidence("test-map", EvidenceKind.TEST_MAPPING,
                        sha("test-mapping"), diff.observedAt())));
        AffectedTestSet unhashed = new AffectedTestSet(
                diff.snapshotHash(), impact.impactHash(), List.of(test), List.of(), "0".repeat(64));
        return new AffectedTestSet(
                unhashed.diffSnapshotHash(), unhashed.impactHash(), unhashed.tests(),
                unhashed.unknownAreas(), RegressionHashing.affectedTestSetHash(unhashed));
    }

    private EvidenceRef evidence(String seed, EvidenceKind kind, String hash, Instant observedAt) {
        return new EvidenceRef(
                UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)), kind, hash,
                EvidenceIntegrity.VERIFIED, "fixture:j2", "subject:" + seed, observedAt);
    }

    private VerifiedCiReceipt receipt(CiExecutionCommand command, CiOutcome outcome, int exitCode) {
        RegressionCiReceiptVerifier verifier = new RegressionCiReceiptVerifier(new RegressionJourneyProperties());
        VerifiedCiApproval approval = verifiedApproval(command.approvalClaim());
        CiRunRequest request = verifier.request(command, approval);
        Instant accepted = approval.verifiedAt().isAfter(command.requestedAt())
                ? approval.verifiedAt() : command.requestedAt();
        CiRunHandle handle = new CiRunHandle(
                "local-gradle", "qa-agent-platform", "selected-tests", "run-42", 1,
                request.binding().bindingHash(), accepted);
        Instant started = accepted.plusSeconds(1);
        Instant finished = accepted.plusSeconds(2);
        Instant fetched = accepted.plusSeconds(3);
        String resultDigest = sha("ci-result-" + outcome + '-' + exitCode);
        AuthoritativeCiRun authoritative = new AuthoritativeCiRun(
                handle, request.binding(), request.orderedTestIds(), outcome, exitCode,
                started, finished, resultDigest,
                List.of(evidence("ci-" + outcome, EvidenceKind.CI_RUN, resultDigest, fetched)), fetched);
        return verifier.verify(command, approval, request, handle, authoritative);
    }

    private ServerCiApprovalClaim approval(
            RegressionAssessment assessment,
            String scopeHash,
            String configurationHash,
            UUID ciStepId,
            UUID ciRequestId,
            String ciIdempotencyKey
    ) {
        CiApprovalTarget draft = new CiApprovalTarget(
                scopeHash, assessment.workspaceId(), assessment.journeyId(),
                ciStepId, ciRequestId, ciIdempotencyKey,
                assessment.assessmentHash(), assessment.plan().planHash(),
                assessment.plan().selectedTestSetHash(), configurationHash, "0".repeat(64));
        CiApprovalTarget target = new CiApprovalTarget(
                draft.scopeHash(), draft.workspaceId(), draft.journeyId(), draft.ciStepId(),
                draft.ciRequestId(), draft.ciIdempotencyKey(), draft.assessmentHash(),
                draft.regressionPlanHash(), draft.selectedTestSetHash(), draft.ciConfigurationHash(),
                RegressionHashing.ciApprovalTargetHash(draft));
        Instant approvedAt = assessment.createdAt().plusSeconds(1);
        EvidenceRef evidence = new EvidenceRef(
                UUID.nameUUIDFromBytes(("j2-approval:" + target.targetHash())
                        .getBytes(StandardCharsets.UTF_8)),
                EvidenceKind.APPROVAL, target.targetHash(), EvidenceIntegrity.VERIFIED,
                "fixture-approval-authority", "approval:j2", approvedAt);
        return new ServerCiApprovalClaim(
                UUID.nameUUIDFromBytes(("j2-approval-id:" + target.targetHash())
                        .getBytes(StandardCharsets.UTF_8)),
                target, "fixture-approval-authority", "reviewer@example.test",
                sha("approval-token"), evidence, approvedAt, approvedAt.plusSeconds(300));
    }

    private VerifiedCiApproval verifiedApproval(ServerCiApprovalClaim claim) {
        return new VerifiedCiApproval(
                claim, "fixture-approval-verifier", claim.approvedAt().plusSeconds(1),
                RegressionHashing.ciApprovalHash(claim));
    }

    private String envelope(
            ObjectMapper mapper,
            String artifactType,
            Object value,
            boolean addUnknownField
    ) throws Exception {
        ObjectNode root = mapper.createObjectNode();
        root.put("schemaVersion", "workspace-step-artifact-v1");
        root.put("artifactType", artifactType);
        root.put("summary", "Verified parent artifact");
        root.set("value", mapper.valueToTree(value));
        if (addUnknownField) root.put("unexpected", true);
        return mapper.writeValueAsString(root);
    }

    private ParentArtifactReference parentReference(String artifactType, String payload) {
        return new ParentArtifactReference(
                UUID.nameUUIDFromBytes(payload.getBytes(StandardCharsets.UTF_8)), artifactType,
                sha(payload), payload.getBytes(StandardCharsets.UTF_8).length,
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                UUID.fromString("30000000-0000-0000-0000-000000000002"),
                UUID.fromString("30000000-0000-0000-0000-000000000003"),
                "b".repeat(64), "workspace-receipt-verifier-v1", "verification-j2",
                "c".repeat(64), NOW.plusSeconds(2));
    }

    private StoredArtifact stored(
            ParentArtifactReference reference,
            UUID workspaceId,
            String payload
    ) {
        return new StoredArtifact(
                reference.artifactId(), workspaceId,
                UUID.fromString("40000000-0000-0000-0000-000000000001"), RUN_ID,
                reference.parentStepId(), reference.parentTaskId(), "tenant-a", PROJECT_ID, SESSION_ID,
                reference.artifactType(), reference.contentHash(), reference.size(), payload, NOW.plusSeconds(1));
    }

    private String sha(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private record Fixture(
            WorkspaceJourneyChangeSetContext context,
            DiffSnapshot diff,
            ChangeImpact impact,
            AffectedTestSet tests,
            RegressionAssessment assessment
    ) {
    }
}
