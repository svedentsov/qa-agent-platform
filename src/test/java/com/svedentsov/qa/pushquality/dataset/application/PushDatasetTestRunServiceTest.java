package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationStartService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.GoldenWorkingTarget;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.RevisionItemSnapshot;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.*;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.IntStream;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.PUBLICATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RUNTIME_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.DECISION_POLICY_SNAPSHOT_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.FORMULA_ENGINE_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.FORMULA_SNAPSHOT_VERSION;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.migratedCurrentBehaviorDecisionPolicy;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushDatasetTestRunServiceTest {

    @Test
    void freezesGoldenWorkingHeadAndResumesItsBoundExactEvaluation() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        UUID evaluatorVersionId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Instant now = Instant.parse("2026-09-14T05:00:00Z");
        String evaluatorCode = "TOV_LETTER_YO";

        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        PushDatasetPort datasets = mock(PushDatasetPort.class);
        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("curator", Optional.of("curator"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(runs.findGoldenWorkingTarget(projectId, datasetId)).thenReturn(
            Mono.just(new GoldenWorkingTarget(
                programId, publicationId, evaluatorCode,
                evaluatorVersionId, 7, 19
            ))
        );
        when(datasets.findDataset(projectId, datasetId)).thenReturn(Mono.just(
            new Dataset(
                datasetId, projectId, "Golden · TOV_LETTER_YO", "working",
                DatasetPurpose.CALIBRATION, DatasetStatus.ACTIVE,
                7, 1, 1, now, now
            )
        ));
        DatasetItem item = new DatasetItem(
            UUID.randomUUID(), projectId, datasetId, "value",
            new PushInput(
                "title", "body", "ru-RU", "PUSH", "GOLDEN_WORKING",
                "subject", null, null, null
            ),
            new Oracle(Decision.PASS, Map.of(
                evaluatorCode,
                new EvaluatorExpectation(
                    Decision.PASS, null, null, List.of()
                )
            )),
            true, LabelStatus.ADJUDICATED, ItemLifecycle.ACTIVE,
            3, now, now
        );
        when(datasets.listItems(projectId, datasetId))
            .thenReturn(Flux.just(item));
        DatasetRevision revision = new DatasetRevision(
            revisionId, projectId, datasetId, 2, 7,
            DatasetPurpose.CALIBRATION, 1, "a".repeat(64), null, null,
            ContaminationStatus.UNKNOWN, null, "curator", now
        );
        when(runs.createRevision(any())).thenReturn(Mono.just(revision));
        when(runs.findRevision(projectId, datasetId, revisionId))
            .thenReturn(Mono.just(revision));
        TestRun existing = new TestRun(
            runId, projectId, datasetId, revisionId,
            null, null, UUID.randomUUID(), publicationId, UUID.randomUUID(), 3,
            "b".repeat(64), List.of(), DatasetPurpose.CALIBRATION,
            RunStatus.RUNNING, 2, 1, 1, 0, 0,
            null, null, now, now, now, null, RunTarget.EVALUATOR_VERSION
        );
        when(runs.findRunByKey(eq(projectId), anyString(), anyString()))
            .thenReturn(Mono.just(existing));
        when(runs.loadRunPlan(projectId, runId)).thenReturn(Mono.just(Map.of(
            "launchPurpose", "GOLDEN_WORKING_EVALUATION",
            "request", new LaunchRunRequest(
                revisionId, publicationId,
                List.of(new EvaluatorVersionSelection(
                    evaluatorCode, evaluatorVersionId
                ))
            )
        )));

        PushDatasetTestRunService service = new PushDatasetTestRunService(
            projects, permissions, datasets, runs,
            mock(PushEvaluatorProfilePublicationPort.class),
            mock(PushGlobalEvaluatorPort.class),
            mock(PushEvaluatorPromptLineageCompiler.class),
            mock(PushEvaluationUploadService.class), mock(PushEvaluationStartService.class),
            mock(PushArtifactStorePort.class),
            Clock.fixed(now, ZoneOffset.UTC),
            new ObjectMapper().findAndRegisterModules(), controlDependencies
        );

        StepVerifier.create(service.launchGoldenWorkingEvaluation(
                projectId, datasetId, "\"push-dataset-7\"",
                "golden-working-evaluation-key"
            ))
            .assertNext(receipt -> {
                assertThat(receipt.programId()).isEqualTo(programId);
                assertThat(receipt.evaluatorCode()).isEqualTo(evaluatorCode);
                assertThat(receipt.evaluatorVersionId())
                    .isEqualTo(evaluatorVersionId);
                assertThat(receipt.datasetRevision()).isEqualTo(revision);
                assertThat(receipt.testRun()).isEqualTo(existing);
            })
            .verifyComplete();

        ArgumentCaptor<PushDatasetTestRunPort.CreateRevisionCommand> frozen =
            ArgumentCaptor.forClass(
                PushDatasetTestRunPort.CreateRevisionCommand.class
            );
        verify(runs).createRevision(frozen.capture());
        assertThat(frozen.getValue().expectedDatasetRevision()).isEqualTo(7);
        assertThat(frozen.getValue().actor()).isEqualTo("curator");
        verify(runs).findRunByKey(
            eq(projectId),
            eq("push-golden-working-evaluation-worker-v1"),
            anyString()
        );
        verify(runs, never()).createRun(any());
    }

    @Test
    void recoversGoldenWorkingEvaluationThroughItsFrozenPlanBeforeProvisioning() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        UUID datasetRunId = UUID.randomUUID();
        UUID operationalRunId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        Instant now = Instant.parse("2026-09-20T05:00:00Z");
        EvaluatorBinding exactBinding = binding("GOLDEN_RECOVERY_TEST", 1);
        String executionPlanDigest = PushEvaluatorExecutionPlan
            .compileBindings(List.of(exactBinding)).digest();
        RuntimeConfiguration runtime = new RuntimeConfiguration(
            RUNTIME_CONFIGURATION_VERSION,
            UUID.randomUUID(),
            PushEvaluationProfileSchemaCatalog.CURRENT,
            "f".repeat(64),
            "DECISION",
            null,
            EvaluatorPromptLineage.materialized(
                List.of(exactBinding), "c".repeat(64)
            )
        );
        Publication publication = new Publication(
            PUBLICATION_VERSION,
            projectId,
            profileId,
            1,
            List.of(exactBinding),
            executionPlanDigest,
            now,
            runtime
        );
        StoredPublication storedPublication = new StoredPublication(
            publicationId, publication, "golden-worker", now
        );
        LaunchRunRequest request = new LaunchRunRequest(
            revisionId,
            publicationId,
            List.of(new EvaluatorVersionSelection(
                exactBinding.evaluatorCode(), exactBinding.evaluatorVersionId()
            ))
        );
        Map<String, Object> frozenPlan = Map.ofEntries(
            Map.entry("schemaVersion", "push-dataset-test-run-plan-v1"),
            Map.entry("provisioningVersion", "push-dataset-provisioning-v1"),
            Map.entry("storedPublication", storedPublication),
            Map.entry("request", request),
            Map.entry("publicationId", publicationId),
            Map.entry("publication", publication),
            Map.entry("executionPlanDigest", executionPlanDigest),
            Map.entry(
                "launchProvenanceVersion",
                "push-dataset-exact-launch-provenance-v1"
            ),
            Map.entry("launchPurpose", "GOLDEN_WORKING_EVALUATION")
        );
        TestRun preparing = new TestRun(
            datasetRunId, projectId, datasetId, revisionId,
            null, null, null, publicationId, profileId, 1,
            executionPlanDigest, List.of(), DatasetPurpose.CALIBRATION,
            RunStatus.PREPARING, 1, 1, 1, 0, 0,
            null, null, now, null, now, null, RunTarget.EVALUATOR_VERSION
        );
        TestRun attached = new TestRun(
            datasetRunId, projectId, datasetId, revisionId,
            null, null, operationalRunId, publicationId, profileId, 1,
            executionPlanDigest, List.of(), DatasetPurpose.CALIBRATION,
            RunStatus.RUNNING, 2, 1, 1, 0, 0,
            null, null, now, now, now, null, RunTarget.EVALUATOR_VERSION
        );

        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        when(runs.loadRunPlan(projectId, datasetRunId))
            .thenReturn(Mono.just(frozenPlan));
        when(runs.createExactBinding(any())).thenReturn(Mono.empty());
        when(runs.loadRevisionItems(revisionId)).thenReturn(Flux.just(
            new RevisionItemSnapshot(
                itemId, 1, 1, "Golden recovery row",
                new PushInput(
                    "title", "body", "ru-RU", "PUSH", "GOLDEN_WORKING",
                    "subject", null, null, null
                ),
                new Oracle(Decision.PASS, Map.of(
                    exactBinding.evaluatorCode(), new EvaluatorExpectation(
                        Decision.PASS, null, null, List.of()
                    )
                )),
                LabelStatus.ADJUDICATED
            )
        ));
        PushDatasetTestRunPort.Provisioning attachedPhase =
            new PushDatasetTestRunPort.Provisioning(
                projectId, datasetRunId, operationalRunId,
                "a".repeat(64), "start-key", "ATTACHED", 1, null
            );
        when(runs.reserveProvisioning(
            eq(projectId), eq(datasetRunId), anyString()
        )).thenReturn(Mono.just(attachedPhase));
        when(runs.withProvisioningFence(
            eq(projectId), eq(datasetRunId), any()
        )).thenAnswer(invocation ->
            ((java.util.function.Function<PushDatasetTestRunPort.Provisioning,
                Mono<PushDatasetTestRunPort.Provisioning>>)
                invocation.getArgument(2)).apply(attachedPhase)
        );
        when(runs.findRun(projectId, datasetRunId))
            .thenReturn(Mono.just(attached));

        PushDatasetTestRunService service = new PushDatasetTestRunService(
            mock(PushProjectScopeAuthorizer.class),
            mock(PermissionDecisionService.class),
            mock(PushDatasetPort.class),
            runs,
            mock(PushEvaluatorProfilePublicationPort.class),
            mock(PushGlobalEvaluatorPort.class),
            mock(PushEvaluatorPromptLineageCompiler.class),
            mock(PushEvaluationUploadService.class), mock(PushEvaluationStartService.class),
            mock(PushArtifactStorePort.class),
            Clock.fixed(now, ZoneOffset.UTC),
            new ObjectMapper().findAndRegisterModules(), controlDependencies
        );

        StepVerifier.create(service.recoverProvisioning(preparing))
            .expectNext(attached)
            .verifyComplete();

        verify(runs).createExactBinding(any());
        verify(runs).reserveProvisioning(
            eq(projectId), eq(datasetRunId), anyString()
        );
        verify(runs).withProvisioningFence(
            eq(projectId), eq(datasetRunId), any()
        );
    }

    @Test
    void exactReplayRejectsUnmanagedPreparationButObservesLinkedRunAndRechecksPermission() {
        UUID project = UUID.randomUUID(), dataset = UUID.randomUUID(), revision = UUID.randomUUID(), publication = UUID.randomUUID();
        var selected = new EvaluatorVersionSelection("TEST", UUID.randomUUID());
        var request = new ExactSingleEvaluatorLaunchRequest(revision, publication, selected);
        var run = mock(TestRun.class);
        when(run.id()).thenReturn(UUID.randomUUID());
        when(run.datasetId()).thenReturn(dataset);
        when(run.datasetRevisionId()).thenReturn(revision);
        when(run.status()).thenReturn(RunStatus.PREPARING);
        var projects = mock(PushProjectScopeAuthorizer.class);
        var permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(project)).thenReturn(
            Mono.just(new PushActor("owner", Optional.of("owner"), PushActor.TrustLevel.AUTHENTICATED))
        );
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        var runs = mock(PushDatasetTestRunPort.class);
        when(runs.findRevision(project, dataset, revision)).thenReturn(Mono.empty());
        when(runs.findRunByKey(eq(project), eq("owner"), anyString())).thenReturn(Mono.just(run));
        var mapper = new ObjectMapper().findAndRegisterModules();
        var planRequest = mapper.convertValue(new LaunchRunRequest(revision, publication, List.of(selected)), Map.class);
        when(runs.loadRunPlan(project, run.id())).thenReturn(Mono.just(Map.of(
            "launchPurpose", "INDEPENDENT_CONTROL", "request", new java.util.TreeMap<>(planRequest))));
        var operationalUploads = mock(PushEvaluationUploadService.class);
        var operationalStarts = mock(PushEvaluationStartService.class);
        var service = new PushDatasetTestRunService(projects, permissions, mock(PushDatasetPort.class), runs,
            mock(PushEvaluatorProfilePublicationPort.class), mock(PushGlobalEvaluatorPort.class), mock(PushEvaluatorPromptLineageCompiler.class),
            operationalUploads, operationalStarts, mock(PushArtifactStorePort.class), Clock.systemUTC(), mapper, controlDependencies);
        StepVerifier.create(service.launchIndependentControlExactSingleEvaluator(project, dataset, "same-key", request))
            .expectErrorMatches(error -> error instanceof PushQualityFailure failure
                && failure.code().equals("PUSH_DATASET_TEST_RUN_IDEMPOTENCY_CONFLICT")).verify();
        when(run.status()).thenReturn(RunStatus.RUNNING);
        StepVerifier.create(service.launchIndependentControlExactSingleEvaluator(project, dataset, "same-key", request))
            .expectNext(run).verifyComplete();
        when(permissions.require(anyString())).thenReturn(Mono.error(new SecurityException("revoked")));
        StepVerifier.create(service.launchIndependentControlExactSingleEvaluator(project, dataset, "same-key", request))
            .expectErrorMessage("revoked").verify();
        org.mockito.Mockito.verifyNoInteractions(operationalUploads, operationalStarts);
        verify(runs, never()).reserveProvisioning(any(), any(), anyString());
        verify(runs, never()).createRun(any());
    }

    private final com.svedentsov.qa.pushquality.application.PushEvaluatorControlDependencyCapture controlDependencies =
        mock(com.svedentsov.qa.pushquality.application.PushEvaluatorControlDependencyCapture.class);

    @Test
    void exactDatasetLaunchRequiresTheSeparateDatasetRunPermission() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("runner-id", Optional.of("runner"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require("PUSH_QUALITY_DATASET_RUN"))
            .thenReturn(Mono.error(new SecurityException("dataset run denied")));
        PushDatasetTestRunService service = new PushDatasetTestRunService(
            projects, permissions, mock(PushDatasetPort.class), runs,
            mock(PushEvaluatorProfilePublicationPort.class),
            mock(PushGlobalEvaluatorPort.class),
            mock(PushEvaluatorPromptLineageCompiler.class),
            mock(PushEvaluationUploadService.class), mock(PushEvaluationStartService.class),
            mock(PushArtifactStorePort.class), Clock.systemUTC(),
            new ObjectMapper().findAndRegisterModules(), controlDependencies
        );

        StepVerifier.create(service.launchExactSingleEvaluator(
                projectId, datasetId, "run-1",
                new ExactSingleEvaluatorLaunchRequest(
                    UUID.randomUUID(), UUID.randomUUID(),
                    new EvaluatorVersionSelection("CHECK", UUID.randomUUID())
                )
            ))
            .expectErrorMessage("dataset run denied")
            .verify();

        verify(permissions).require("PUSH_QUALITY_DATASET_RUN");
        org.mockito.Mockito.verifyNoInteractions(runs);
    }

    @Test
    void recordsStrongAppendOnlyHeldOutContaminationAttestation() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        Instant now = Instant.parse("2026-08-30T15:00:00Z");
        DatasetRevision unknown = new DatasetRevision(
            revisionId, projectId, datasetId, 1, 1,
            DatasetPurpose.HELD_OUT, 30, "a".repeat(64), null, null,
            ContaminationStatus.UNKNOWN, null, "dataset-owner", now
        );
        DatasetRevision clean = new DatasetRevision(
            revisionId, projectId, datasetId, 1, 1,
            DatasetPurpose.HELD_OUT, 30, "a".repeat(64), null, null,
            ContaminationStatus.CLEAN, null, "dataset-owner", now
        );
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("qa-lead-id", Optional.of("qa-lead"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(runs.findRevision(projectId, datasetId, revisionId))
            .thenReturn(Mono.just(unknown));
        when(runs.attestContamination(any())).thenReturn(Mono.just(clean));
        PushDatasetTestRunService service = new PushDatasetTestRunService(
            projects, permissions, mock(PushDatasetPort.class), runs,
            mock(PushEvaluatorProfilePublicationPort.class),
            mock(PushGlobalEvaluatorPort.class),
            mock(PushEvaluatorPromptLineageCompiler.class),
            mock(PushEvaluationUploadService.class), mock(PushEvaluationStartService.class),
            mock(PushArtifactStorePort.class),
            Clock.fixed(now, ZoneOffset.UTC),
            new ObjectMapper().findAndRegisterModules(), controlDependencies
        );

        StepVerifier.create(service.attestContamination(
                projectId, datasetId, revisionId, "attestation-1",
                new ContaminationAttestationRequest(
                    ContaminationStatus.CLEAN, null,
                    "Held-out access review found no candidate-author exposure"
                )
            ))
            .expectNext(clean)
            .verifyComplete();

        ArgumentCaptor<PushDatasetTestRunPort.ContaminationAttestationCommand>
            command = ArgumentCaptor.forClass(
            PushDatasetTestRunPort.ContaminationAttestationCommand.class
        );
        verify(runs).attestContamination(command.capture());
        assertThat(command.getValue().targetStatus())
            .isEqualTo(ContaminationStatus.CLEAN);
        assertThat(command.getValue().actor()).isEqualTo("qa-lead-id");
        assertThat(command.getValue().requestHash()).hasSize(64);
        assertThat(command.getValue().idempotencyKeyHash()).hasSize(64);
        verify(permissions).require("PUSH_QUALITY_EVALUATION_POLICY_MANAGE");
        verify(permissions).require("PUSH_QUALITY_EVALUATOR_APPROVE");
    }

    @Test
    void acceptsExactVersionSelectionForTheWholePublishedProfile() {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        IllegalStateException authorizationBoundary = new IllegalStateException("authorization-boundary");
        when(projects.requireProjectAccess(any())).thenReturn(Mono.error(authorizationBoundary));

        PushDatasetTestRunService service = new PushDatasetTestRunService(
            projects,
            mock(PermissionDecisionService.class),
            mock(PushDatasetPort.class),
            mock(PushDatasetTestRunPort.class),
            mock(PushEvaluatorProfilePublicationPort.class),
            mock(PushGlobalEvaluatorPort.class),
            mock(PushEvaluatorPromptLineageCompiler.class),
            mock(PushEvaluationUploadService.class), mock(PushEvaluationStartService.class),
            mock(PushArtifactStorePort.class),
            Clock.systemUTC(),
            new ObjectMapper().findAndRegisterModules(), controlDependencies
        );
        List<EvaluatorVersionSelection> selections = IntStream.range(0, 81)
            .mapToObj(index -> new EvaluatorVersionSelection(
                "EVALUATOR_" + index,
                UUID.randomUUID()
            ))
            .toList();

        StepVerifier.create(service.launch(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "exact-profile-run",
                new LaunchRunRequest(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    selections
                )
            ))
            .expectErrorMatches(error -> error == authorizationBoundary)
            .verify();
    }

    @Test
    void rejectsPublicExactRunUnlessControlRevisionIsCleanHeldOutAndLargeEnough() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        Instant now = Instant.parse("2026-09-06T09:00:00Z");
        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        PushEvaluatorProfilePublicationPort publications = mock(
            PushEvaluatorProfilePublicationPort.class
        );
        EvaluatorBinding exactPublishedBinding = binding(
            "CONTROL_EVALUATOR", 1
        );
        Publication basePublication = mock(Publication.class);
        when(basePublication.bindings()).thenReturn(
            List.of(exactPublishedBinding)
        );
        when(publications.findById(projectId, publicationId)).thenReturn(
            Mono.just(new StoredPublication(
                publicationId, basePublication, "qa-lead", now
            ))
        );
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("qa-lead-id", Optional.of("qa-lead"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        PushDatasetTestRunService service = new PushDatasetTestRunService(
            projects, permissions, mock(PushDatasetPort.class), runs,
            publications, mock(PushGlobalEvaluatorPort.class),
            mock(PushEvaluatorPromptLineageCompiler.class),
            mock(PushEvaluationUploadService.class), mock(PushEvaluationStartService.class),
            mock(PushArtifactStorePort.class),
            Clock.fixed(now, ZoneOffset.UTC),
            new ObjectMapper().findAndRegisterModules(), controlDependencies
        );
        ExactSingleEvaluatorLaunchRequest request =
            new ExactSingleEvaluatorLaunchRequest(
                revisionId, publicationId,
                new EvaluatorVersionSelection(
                    "CONTROL_EVALUATOR",
                    exactPublishedBinding.evaluatorVersionId()
                )
            );
        List<DatasetRevision> invalidRevisions = List.of(
            new DatasetRevision(
                revisionId, projectId, datasetId, 1, 1,
                DatasetPurpose.REGRESSION, 120, "a".repeat(64), null, null,
                ContaminationStatus.CLEAN, null, "dataset-owner", now
            ),
            new DatasetRevision(
                revisionId, projectId, datasetId, 1, 1,
                DatasetPurpose.HELD_OUT, 120, "b".repeat(64), null, null,
                ContaminationStatus.UNKNOWN, null, "dataset-owner", now
            ),
            new DatasetRevision(
                revisionId, projectId, datasetId, 1, 1,
                DatasetPurpose.HELD_OUT, 119, "c".repeat(64), null, null,
                ContaminationStatus.CLEAN, null, "dataset-owner", now
            )
        );

        for (DatasetRevision invalid : invalidRevisions) {
            when(runs.findRevision(projectId, datasetId, revisionId))
                .thenReturn(Mono.just(invalid));
            StepVerifier.create(
                    service.launchIndependentControlExactSingleEvaluator(
                        projectId, datasetId, "control-run", request
                    ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(PushQualityFailure.class);
                    assertThat(((PushQualityFailure) error).code()).isEqualTo(
                        "PUSH_DATASET_INDEPENDENT_CONTROL_REVISION_NOT_READY"
                    );
                })
                .verify();
        }

        DatasetRevision counterfeitClean = new DatasetRevision(revisionId, projectId,
            datasetId, 1, 1, DatasetPurpose.HELD_OUT, 120, "d".repeat(64), null, null,
            ContaminationStatus.CLEAN, null, "dataset-owner", now);
        when(runs.findRevision(projectId, datasetId, revisionId)).thenReturn(Mono.just(counterfeitClean));
        when(runs.hasIndependentControlIsolation(any(), any(), any(), any(), any(), any(), any(), anyInt(), any()))
            .thenReturn(Mono.just(false));
        StepVerifier.create(service.launchIndependentControlExactSingleEvaluator(
                projectId, datasetId, "counterfeit-clean", request))
            .expectErrorSatisfies(error -> assertThat(((PushQualityFailure) error).code())
                .isEqualTo("PUSH_DATASET_INDEPENDENT_CONTROL_ISOLATION_REQUIRED"))
            .verify();

        verify(publications, atLeastOnce()).findById(any(), any());
        verify(runs, never()).createRun(any());
        verify(permissions, org.mockito.Mockito.times(4))
            .require("PUSH_QUALITY_EVALUATOR_APPROVE");
    }

    @Test
    void keepsUnchangedPublishedBindingsWithoutRevalidatingTheirCurrentLifecycle() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        Instant now = Instant.parse("2026-08-24T15:00:00Z");
        EvaluatorBinding unchanged = binding("EVALUATOR_UNCHANGED", 1);
        EvaluatorBinding target = binding("EVALUATOR_TARGET", 2);
        List<EvaluatorBinding> bindings = List.of(unchanged, target);
        RuntimeConfiguration runtime = new RuntimeConfiguration(
            RUNTIME_CONFIGURATION_VERSION,
            UUID.randomUUID(),
            PushEvaluationProfileSchemaCatalog.CURRENT,
            "f".repeat(64),
            "DECISION",
            null,
            EvaluatorPromptLineage.materialized(bindings, "c".repeat(64))
        );
        String executionPlanDigest = PushEvaluatorExecutionPlan
            .compileBindings(bindings)
            .digest();
        Publication publication = new Publication(
            PUBLICATION_VERSION,
            projectId,
            profileId,
            1,
            bindings,
            executionPlanDigest,
            now,
            runtime
        );
        StoredPublication storedPublication = new StoredPublication(
            publicationId,
            publication,
            "tester",
            now
        );
        DatasetRevision revision = new DatasetRevision(
            revisionId,
            projectId,
            datasetId,
            1,
            1,
            DatasetPurpose.REGRESSION,
            1,
            "d".repeat(64), null, null,
            ContaminationStatus.UNKNOWN,
            null,
            "tester",
            now
        );
        TestRun completed = new TestRun(
            UUID.randomUUID(), projectId, datasetId, revisionId,
            null, null, null, publicationId, profileId, 1,
            executionPlanDigest, List.of(), DatasetPurpose.REGRESSION,
            RunStatus.COMPLETED, 1, 1, 1, 1, 0,
            null, null, now, now, now, now, RunTarget.PROFILE
        );

        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        PushDatasetPort datasets = mock(PushDatasetPort.class);
        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        PushEvaluatorProfilePublicationPort publications = mock(
            PushEvaluatorProfilePublicationPort.class
        );
        PushGlobalEvaluatorPort evaluators = mock(PushGlobalEvaluatorPort.class);
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("tester-id", Optional.of("tester"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(runs.findRevision(projectId, datasetId, revisionId))
            .thenReturn(Mono.just(revision));
        when(publications.findById(projectId, publicationId))
            .thenReturn(Mono.just(storedPublication));
        when(runs.createRun(any())).thenReturn(Mono.just(completed));
        PushDatasetTestRunService service = new PushDatasetTestRunService(
            projects,
            permissions,
            datasets,
            runs,
            publications,
            evaluators,
            mock(PushEvaluatorPromptLineageCompiler.class),
            mock(PushEvaluationUploadService.class), mock(PushEvaluationStartService.class),
            mock(PushArtifactStorePort.class),
            Clock.systemUTC(),
            new ObjectMapper().findAndRegisterModules(), controlDependencies
        );

        StepVerifier.create(service.launch(
                projectId,
                datasetId,
                "unchanged-exact-profile",
                new LaunchRunRequest(
                    revisionId,
                    publicationId,
                    bindings.stream()
                        .map(binding -> new EvaluatorVersionSelection(
                            binding.evaluatorCode(),
                            binding.evaluatorVersionId()
                        ))
                        .toList()
                )
            ))
            .expectNext(completed)
            .verifyComplete();

        verify(evaluators, never()).findVersion(anyString(), any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void publishesOnlyChangedEvaluatorsWithExactLineageAndMatchingScorePolicy(boolean targetScored) {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        UUID exactPublicationId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        UUID replacementVersionId = UUID.randomUUID();
        Instant now = Instant.parse("2026-08-24T15:00:00Z");
        EvaluatorBinding unchanged = binding("EVALUATOR_UNCHANGED", 1);
        EvaluatorBinding target = binding("EVALUATOR_TARGET", 2);
        List<EvaluatorBinding> baseBindings = List.of(unchanged, target);
        ScoreFormulaDefinition formulaDefinition = new ScoreFormulaDefinition(
            "push-profile-score-formula-v2",
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true, null)),
            targetScored ? List.of(
                new EvaluatorWeight(
                    unchanged.evaluatorCode(),
                    unchanged.evaluatorVersionId(),
                    "QUALITY",
                    50,
                    EvaluatorAggregation.AVERAGE,
                    true,
                    null
                ),
                new EvaluatorWeight(
                    target.evaluatorCode(),
                    target.evaluatorVersionId(),
                    "QUALITY",
                    50,
                    EvaluatorAggregation.AVERAGE,
                    true,
                    null
                )
            ) : List.of(new EvaluatorWeight(unchanged.evaluatorCode(), unchanged.evaluatorVersionId(), "QUALITY", 100, EvaluatorAggregation.AVERAGE, true, null)),
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            new BigDecimal("0.90"),
            List.of(new DisplayBand(
                "QUALITY",
                "Quality",
                BigDecimal.ZERO,
                BigDecimal.ONE,
                "quality"
            )),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 2),
            List.of()
        );
        ScoreFormulaSnapshot scoreFormula = new ScoreFormulaSnapshot(
            FORMULA_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            formulaDefinition,
            "7".repeat(64)
        );
        var defaults = migratedCurrentBehaviorDecisionPolicy();
        var groupFloor = new ScoreFloorRule(ScoreFloorScope.GROUP, List.of("QUALITY"), new BigDecimal("0.4"), ScoreThresholdOperator.GREATER_THAN_OR_EQUAL, ReviewAction.REVIEW, false, false);
        var omittedFloor = new ScoreFloorRule(ScoreFloorScope.EVALUATOR, List.of(unchanged.evaluatorCode()), new BigDecimal("0.2"), ScoreThresholdOperator.GREATER_THAN_OR_EQUAL, ReviewAction.REVIEW, false, false);
        var retainedFloor = new ScoreFloorRule(ScoreFloorScope.EVALUATOR, List.of(target.evaluatorCode()), new BigDecimal("0.6"), ScoreThresholdOperator.GREATER_THAN_OR_EQUAL, ReviewAction.REVIEW, !targetScored, false);
        var baseDecision = new ScoreDecisionPolicy(defaults.schemaVersion(), defaults.rowVerdictBands(), List.of(groupFloor, omittedFloor, retainedFloor),
            defaults.incompleteResultAction(), defaults.batchPolicy(), defaults.platformHardGatePolicyVersion(), defaults.zoneRules());
        baseDecision.validateAgainst(formulaDefinition, java.util.Set.of(unchanged.evaluatorCode(), target.evaluatorCode()));
        ScoreDecisionPolicySnapshot decisionPolicy =
            new ScoreDecisionPolicySnapshot(
                DECISION_POLICY_SNAPSHOT_VERSION,
                baseDecision,
                "8".repeat(64)
            );
        ProfileScorePolicy baseScorePolicy = new ProfileScorePolicy(
            targetScored ? Map.of(
                unchanged.evaluatorCode(), 1,
                target.evaluatorCode(), 1
            ) : Map.of(unchanged.evaluatorCode(), 1),
            50,
            50,
            "SHOW",
            scoreFormula,
            decisionPolicy
        );
        RuntimeConfiguration baseRuntime = new RuntimeConfiguration(
            RUNTIME_CONFIGURATION_VERSION,
            UUID.randomUUID(),
            PushEvaluationProfileSchemaCatalog.CURRENT,
            "f".repeat(64),
            "DECISION",
            baseScorePolicy,
            EvaluatorPromptLineage.materialized(
                baseBindings,
                "c".repeat(64)
            )
        );
        String basePlanDigest = PushEvaluatorExecutionPlan
            .compileBindings(baseBindings)
            .digest();
        StoredPublication basePublication = new StoredPublication(
            publicationId,
            new Publication(
                PUBLICATION_VERSION,
                projectId,
                profileId,
                1,
                baseBindings,
                basePlanDigest,
                now,
                baseRuntime
            ),
            "tester",
            now
        );
        DatasetRevision revision = new DatasetRevision(
            revisionId,
            projectId,
            datasetId,
            1,
            1,
            DatasetPurpose.REGRESSION,
            1,
            "d".repeat(64), null, null,
            ContaminationStatus.UNKNOWN,
            null,
            "tester",
            now
        );
        TestRun completed = new TestRun(
            UUID.randomUUID(), projectId, datasetId, revisionId,
            null, null, null, exactPublicationId, profileId, 1,
            basePlanDigest, List.of(), DatasetPurpose.REGRESSION,
            RunStatus.COMPLETED, 1, 1, 1, 1, 0,
            null, null, now, now, now, now, RunTarget.PROFILE
        );

        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        PushEvaluatorProfilePublicationPort publications = mock(
            PushEvaluatorProfilePublicationPort.class
        );
        PushGlobalEvaluatorPort evaluators = mock(PushGlobalEvaluatorPort.class);
        PushEvaluatorPromptLineageCompiler promptLineages = mock(
            PushEvaluatorPromptLineageCompiler.class
        );
        StoredGlobalEvaluatorDefinition definition = mock(
            StoredGlobalEvaluatorDefinition.class
        );
        StoredGlobalEvaluatorVersion replacement = mock(
            StoredGlobalEvaluatorVersion.class
        );
        GlobalEvaluatorContent content = mock(GlobalEvaluatorContent.class);
        when(definition.evaluatorCode()).thenReturn(target.evaluatorCode());
        when(definition.familyCode()).thenReturn("TEST_FAMILY");
        when(definition.lifecycleState()).thenReturn(LifecycleState.ACTIVE);
        when(definition.definitionRevision()).thenReturn(53L);
        when(content.requiredReferenceTypes()).thenReturn(Set.of());
        when(replacement.definition()).thenReturn(definition);
        when(replacement.versionId()).thenReturn(replacementVersionId);
        when(replacement.version()).thenReturn(53);
        when(replacement.promptDigest()).thenReturn("a".repeat(64));
        when(replacement.content()).thenReturn(content);
        when(replacement.runtimeConfiguration()).thenReturn(
            com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
                .RuntimeConfiguration.DEFAULT_LLM
        );
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("tester-id", Optional.of("tester"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(runs.findRevision(projectId, datasetId, revisionId))
            .thenReturn(Mono.just(revision));
        when(publications.findById(projectId, publicationId))
            .thenReturn(Mono.just(basePublication));
        when(evaluators.findVersion(target.evaluatorCode(), replacementVersionId))
            .thenReturn(Mono.just(replacement));
        when(promptLineages.capture(eq(projectId), anyList()))
            .thenAnswer(invocation -> {
                List<EvaluatorBinding> exactBindings = invocation.getArgument(1);
                return Mono.just(EvaluatorPromptLineage.materialized(
                    exactBindings,
                    "e".repeat(64)
                ));
            });
        when(publications.append(any(Publication.class), anyString()))
            .thenAnswer(invocation -> Mono.just(new StoredPublication(
                exactPublicationId,
                invocation.getArgument(0),
                "tester",
                now
            )));
        when(runs.createRun(any())).thenReturn(Mono.just(completed));
        PushDatasetTestRunService service = new PushDatasetTestRunService(
            projects,
            permissions,
            mock(PushDatasetPort.class),
            runs,
            publications,
            evaluators,
            promptLineages,
            mock(PushEvaluationUploadService.class), mock(PushEvaluationStartService.class),
            mock(PushArtifactStorePort.class),
            Clock.systemUTC(),
            new ObjectMapper().findAndRegisterModules(), controlDependencies
        );

        StepVerifier.create(service.launch(
                projectId,
                datasetId,
                "exact-evaluator-override",
                new LaunchRunRequest(
                    revisionId,
                    publicationId,
                    List.of(new EvaluatorVersionSelection(
                        target.evaluatorCode(),
                        replacementVersionId
                    ))
                )
            ))
            .expectNext(completed)
            .verifyComplete();

        ArgumentCaptor<Publication> publicationCaptor = ArgumentCaptor.forClass(
            Publication.class
        );
        verify(publications).append(publicationCaptor.capture(), eq("tester-id"));
        ArgumentCaptor<PushDatasetTestRunPort.CreateRunCommand> runCaptor =
            ArgumentCaptor.forClass(PushDatasetTestRunPort.CreateRunCommand.class);
        verify(runs).createRun(runCaptor.capture());
        assertThat(runCaptor.getValue().runPlan())
            .containsEntry("target", "PROFILE");
        Publication exact = publicationCaptor.getValue();
        assertThat(exact.bindings())
            .extracting(EvaluatorBinding::evaluatorCode)
            .containsExactly(target.evaluatorCode());
        assertThat(exact.bindings().getFirst().evaluatorVersionId())
            .isEqualTo(replacementVersionId);
        assertThat(exact.runtimeConfiguration().scorePolicy().weights())
            .containsExactlyEntriesOf(Map.of(
                target.evaluatorCode(), 1
            ));
        ScoreFormulaSnapshot exactFormula = exact.runtimeConfiguration()
            .scorePolicy().scoreFormula();
        assertThat(exactFormula).isNotNull();
        assertThat(exactFormula.formulaDigest())
            .isNotEqualTo(scoreFormula.formulaDigest());
        assertThat(exactFormula.definition().evaluatorWeights())
            .satisfiesExactly(
                binding -> {
                    assertThat(binding.evaluatorCode())
                        .isEqualTo(target.evaluatorCode());
                    assertThat(binding.evaluatorVersionId())
                        .isEqualTo(replacementVersionId);
                    assertThat(binding.weight()).isEqualTo(100);
                }
            );
        var exactDecision = exact.runtimeConfiguration().scorePolicy().decisionPolicy();
        assertThat(exactDecision.policyDigest()).isNotEqualTo(decisionPolicy.policyDigest());
        assertThat(exactDecision.definition().floorRules()).containsExactlyElementsOf(targetScored ? List.of(groupFloor, retainedFloor) : List.of(retainedFloor));
        assertThat(exactDecision.definition().rowVerdictBands()).isEqualTo(baseDecision.rowVerdictBands());
        assertThat(exactDecision.definition().batchPolicy()).isEqualTo(baseDecision.batchPolicy());
        assertThat(exactDecision.definition().incompleteResultAction()).isEqualTo(baseDecision.incompleteResultAction());
        assertThat(exactDecision.definition().platformHardGatePolicyVersion()).isEqualTo(baseDecision.platformHardGatePolicyVersion());
        assertThat(exact.runtimeConfiguration().evaluatorPromptLineage()
            .matchesBindings(exact.bindings())).isTrue();
        assertThat(exact.profileVersion()).isNotEqualTo(1L);
        assertThat(scoreFormula.definition().evaluatorWeights().size()).isEqualTo(targetScored ? 2 : 1);
        assertThat(baseDecision.floorRules().size()).isEqualTo(3);
        assertThat(exactFormula.definition().groups().stream().mapToInt(ScoreGroup::weight).sum()).isEqualTo(100);
    }

    @Test
    void exactScopeWeightsUseStableRoundingAndKeepEverySelectedEvaluatorPositive() {
        var first = PushDatasetTestRunService.normalizePercentWeights(Map.of("A", 1, "B", 1, "C", 1));
        var reversed = new java.util.LinkedHashMap<String, Integer>();
        reversed.put("C", 1);
        reversed.put("B", 1);
        reversed.put("A", 1);
        assertThat(first).containsExactlyInAnyOrderEntriesOf(Map.of("A", 34, "B", 33, "C", 33));
        assertThat(PushDatasetTestRunService.normalizePercentWeights(reversed)).isEqualTo(first);
        assertThat(PushDatasetTestRunService.normalizePercentWeights(Map.of("ONLY", 3))).containsEntry("ONLY", 100);
    }

    @Test
    void decryptsPrivateScreeningContentOnlyWhenBuildingOperationalCsv() {
        UUID projectId = UUID.randomUUID();
        UUID sourceRunId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        UUID datasetRunId = UUID.randomUUID();
        UUID operationalRunId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID sourceRowId = UUID.randomUUID();
        Instant now = Instant.parse("2026-08-31T09:00:00Z");
        EvaluatorBinding exactBinding = binding("TOV_SCREENING_TEST", 1);
        String planDigest = PushEvaluatorExecutionPlan
            .compileBindings(List.of(exactBinding)).digest();
        RuntimeConfiguration runtime = new RuntimeConfiguration(
            RUNTIME_CONFIGURATION_VERSION,
            UUID.randomUUID(),
            PushEvaluationProfileSchemaCatalog.CURRENT,
            "f".repeat(64),
            "DECISION",
            new ProfileScorePolicy(
                Map.of(exactBinding.evaluatorCode(), 1),
                50,
                50,
                "SHOW",
                null,
                null
            ),
            EvaluatorPromptLineage.materialized(
                List.of(exactBinding), "c".repeat(64)
            )
        );
        Publication publication = new Publication(
            PUBLICATION_VERSION, projectId, profileId, 1,
            List.of(exactBinding), planDigest, now, runtime
        );
        StoredPublication stored = new StoredPublication(
            publicationId, publication, "screening-worker", now
        );
        DatasetRevision revision = new DatasetRevision(
            revisionId, projectId, datasetId, 1, 1,
            DatasetPurpose.SCREENING, 1, "a".repeat(64), null, null,
            ContaminationStatus.UNKNOWN, null, "screening-worker", now
        );
        TestRun preparing = new TestRun(
            datasetRunId, projectId, datasetId, revisionId,
            null, null, null, publicationId, profileId, 1,
            planDigest, List.of(), DatasetPurpose.SCREENING,
            RunStatus.PREPARING, 1, 1, 1, 0, 0,
            null, null, now, null, now, null, RunTarget.EVALUATOR_VERSION
        );
        TestRun running = new TestRun(
            datasetRunId, projectId, datasetId, revisionId,
            null, null, operationalRunId, publicationId, profileId, 1,
            planDigest, List.of(), DatasetPurpose.SCREENING,
            RunStatus.RUNNING, 2, 1, 1, 0, 0,
            null, null, now, now, now, null, RunTarget.EVALUATOR_VERSION
        );
        PushInput privateInput = new PushInput(
            "[SCREENING_CONTENT_REDACTED]",
            "[SCREENING_CONTENT_REDACTED]",
            "und", "PUSH", "SCREENING", sourceRowId.toString(),
            null, null, null, sourceRunId, "pushquality://private/row"
        );
        RevisionItemSnapshot snapshot = new RevisionItemSnapshot(
            itemId, 1, 1, "Screening row 1", privateInput,
            new Oracle(Decision.REVIEW, Map.of(
                exactBinding.evaluatorCode(), new EvaluatorExpectation(
                    Decision.ABSTAIN, null, null, List.of()
                )
            )),
            LabelStatus.ADJUDICATED
        );

        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        PushEvaluatorProfilePublicationPort publications = mock(
            PushEvaluatorProfilePublicationPort.class
        );
        PushEvaluatorPromptLineageCompiler lineages = mock(
            PushEvaluatorPromptLineageCompiler.class
        );
        PushEvaluationUploadService operationalUploads = mock(
            PushEvaluationUploadService.class
        );
        PushEvaluationStartService operationalStarts = mock(
            PushEvaluationStartService.class
        );
        PushArtifactStorePort artifacts = mock(PushArtifactStorePort.class);
        PushGlobalEvaluatorPort evaluators = mock(PushGlobalEvaluatorPort.class);
        when(evaluators.findVersion(anyString(), any(UUID.class)))
            .thenReturn(Mono.empty());
        when(runs.findRevision(projectId, datasetId, revisionId))
            .thenReturn(Mono.just(revision));
        when(publications.findById(projectId, publicationId))
            .thenReturn(Mono.just(stored));
        when(lineages.capture(eq(projectId), anyList()))
            .thenReturn(Mono.just(EvaluatorPromptLineage.materialized(
                List.of(exactBinding), "d".repeat(64)
            )));
        when(publications.append(any(Publication.class), anyString()))
            .thenReturn(Mono.just(stored));
        when(runs.createRun(any())).thenReturn(Mono.just(preparing));
        when(runs.createExactBinding(any())).thenReturn(Mono.empty());
        when(runs.loadRevisionItems(revisionId)).thenReturn(Flux.just(snapshot));
        when(artifacts.readContentRevision(
            projectId, sourceRunId, "pushquality://private/row"
        )).thenReturn(Mono.just(new NormalizedContent(
            "Живой заголовок", "Живое описание",
            "Заголовок инсайта", "Описание инсайта"
        )));
        com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run draft =
            mock(com.svedentsov.qa.pushquality.domain
                .PushEvaluationContracts.Run.class);
        com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run started =
            mock(com.svedentsov.qa.pushquality.domain
                .PushEvaluationContracts.Run.class);
        when(draft.id()).thenReturn(operationalRunId);
        when(draft.etag()).thenReturn("\"push-draft-1\"");
        when(started.id()).thenReturn(operationalRunId);
        when(operationalUploads.uploadExactForTrustedWorker(
            eq(projectId), eq(operationalRunId), any(byte[].class), anyString()
        )).thenReturn(Mono.just(draft));
        var frozenStart = mock(com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit.class);
        when(operationalStarts.readForTrustedWorker(eq(projectId), eq(operationalRunId), anyString())).thenReturn(Mono.just(draft));
        when(operationalStarts.prepareStartForTrustedWorker(eq(projectId), eq(operationalRunId), anyString(), anyString(),
            any(), any(), anyString())).thenReturn(Mono.just(frozenStart));
        when(operationalStarts.commitPreparedStartForTrustedWorker(eq(frozenStart), anyString())).thenReturn(Mono.just(started));
        var phase = new java.util.concurrent.atomic.AtomicReference<>(new PushDatasetTestRunPort.Provisioning(
            projectId, datasetRunId, operationalRunId, "a".repeat(64), "start-key", "RESERVED", 1, null));
        when(runs.reserveProvisioning(eq(projectId), eq(datasetRunId), anyString())).thenReturn(Mono.defer(() -> Mono.just(phase.get())));
        when(runs.withProvisioningFence(eq(projectId), eq(datasetRunId), any())).thenAnswer(invocation ->
            ((java.util.function.Function<PushDatasetTestRunPort.Provisioning, Mono<PushDatasetTestRunPort.Provisioning>>) invocation.getArgument(2)).apply(phase.get()));
        when(runs.advanceProvisioning(any(), anyString(), any())).thenAnswer(invocation -> {
            var previous = phase.get();
            var next = new PushDatasetTestRunPort.Provisioning(projectId, datasetRunId, operationalRunId,
                previous.sourceHash(), previous.startKey(), invocation.getArgument(1), 1,
                invocation.getArgument(2) == null ? previous.start() : invocation.getArgument(2));
            phase.set(next);
            return Mono.just(next);
        });
        when(runs.findRun(projectId, datasetRunId)).thenReturn(Mono.defer(() -> Mono.just(
            "ATTACHED".equals(phase.get().phase()) ? running : preparing)));
        when(runs.loadRunPlan(projectId, datasetRunId)).thenReturn(Mono.just(Map.of("launchPurpose", "QUALITY_EVALUATION")));
        when(runs.bindOperationalDraft(projectId, datasetRunId, 1, operationalRunId)).thenReturn(Mono.empty());
        when(runs.attachOperationalRun(
            projectId, datasetRunId, 1, operationalRunId, now
        )).thenReturn(Mono.just(running));

        var controlProjects = mock(PushProjectScopeAuthorizer.class);
        var controlPermissions = mock(PermissionDecisionService.class);
        PushDatasetTestRunService service = new PushDatasetTestRunService(
            controlProjects,
            controlPermissions,
            mock(PushDatasetPort.class), runs, publications,
            evaluators, lineages, operationalUploads, operationalStarts,
            artifacts, Clock.fixed(now, ZoneOffset.UTC),
            new ObjectMapper().findAndRegisterModules(), controlDependencies
        );

        StepVerifier.create(service.launchExactSingleEvaluatorForQualityWorker(
                projectId, datasetId, "screening-run-idempotency",
                new ExactSingleEvaluatorLaunchRequest(
                    revisionId, publicationId,
                    new EvaluatorVersionSelection(
                        exactBinding.evaluatorCode(),
                        exactBinding.evaluatorVersionId()
                    )
                )
            ))
            .expectNext(running)
            .verifyComplete();

        var admissionOrder = org.mockito.Mockito.inOrder(runs, operationalUploads, operationalStarts);
        var createdRun = ArgumentCaptor.forClass(PushDatasetTestRunPort.CreateRunCommand.class);
        verify(runs).createRun(createdRun.capture());
        assertThat(createdRun.getValue().runPlan()).containsEntry("launchPurpose", "QUALITY_EVALUATION")
            .containsEntry("launchProvenanceVersion", "push-dataset-exact-launch-provenance-v1")
            .containsEntry("target", "EVALUATOR_VERSION");
        admissionOrder.verify(runs).bindOperationalDraft(projectId, datasetRunId, 1, operationalRunId);
        admissionOrder.verify(operationalStarts).commitPreparedStartForTrustedWorker(eq(frozenStart), anyString());
        admissionOrder.verify(runs).attachOperationalRun(projectId, datasetRunId, 1, operationalRunId, now);

        ArgumentCaptor<byte[]> upload = ArgumentCaptor.forClass(byte[].class);
        verify(operationalUploads).uploadExactForTrustedWorker(
            eq(projectId), eq(operationalRunId), upload.capture(), anyString()
        );
        String csv = new String(upload.getValue(), StandardCharsets.UTF_8);
        assertThat(csv)
            .contains("Живой заголовок", "Живое описание")
            .contains("Заголовок инсайта", "Описание инсайта")
            .doesNotContain("[SCREENING_CONTENT_REDACTED]")
            .contains(sourceRowId.toString());
        verify(artifacts).readContentRevision(
            projectId, sourceRunId, "pushquality://private/row"
        );
        // Same exact inputs/key cannot acquire control provenance through replay of the ordinary fingerprint.
        when(controlProjects.requireProjectAccess(projectId)).thenReturn(
            Mono.just(new PushActor("qa-lead-id", Optional.of("qa-lead"), PushActor.TrustLevel.AUTHENTICATED))
        );
        when(controlPermissions.require(anyString())).thenReturn(Mono.empty());
        when(runs.findRevision(projectId, datasetId, revisionId)).thenReturn(Mono.just(new DatasetRevision(
            revisionId, projectId, datasetId, 1, 1, DatasetPurpose.HELD_OUT, 120, "a".repeat(64), null, null,
            ContaminationStatus.CLEAN, null, "qa-lead", now)));
        when(runs.hasIndependentControlIsolation(any(), any(), any(), any(), any(), any(), any(), anyInt(), any())).thenReturn(Mono.just(true));
        var admittedControl = new IllegalStateException("control-admission-boundary");
        var admissionSnapshot = new com.svedentsov.qa.pushquality.application.PushEvaluatorTestDependencies(
            com.svedentsov.qa.pushquality.application.PushEvaluatorTestDependencies.VERSION,
            projectId, exactBinding.evaluatorVersionId(), "a".repeat(64),
            com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism.DETERMINISTIC,
            null, null, null, List.of(), Map.of("testContract", "v1"), null);
        when(controlDependencies.capture(eq(projectId), any())).thenReturn(Mono.just(admissionSnapshot));
        when(runs.createRun(any())).thenReturn(Mono.error(admittedControl));
        StepVerifier.create(service.launchIndependentControlExactSingleEvaluator(projectId, datasetId,
                "screening-run-idempotency", new ExactSingleEvaluatorLaunchRequest(revisionId, publicationId,
                    new EvaluatorVersionSelection(exactBinding.evaluatorCode(), exactBinding.evaluatorVersionId()))))
            .expectErrorMatches(error -> error == admittedControl).verify();
        var allCommands = ArgumentCaptor.forClass(PushDatasetTestRunPort.CreateRunCommand.class);
        verify(runs, org.mockito.Mockito.times(2)).createRun(allCommands.capture());
        var controlCommand = allCommands.getAllValues().get(1);
        assertThat(createdRun.getValue().runPlan()).doesNotContainKeys(
            "admissionDependencies", "admissionDependenciesVersion");
        assertThat(controlCommand.runPlan()).containsEntry("launchPurpose", "INDEPENDENT_CONTROL")
            .containsEntry("target", "EVALUATOR_VERSION");
        assertThat(controlCommand.runPlan()).containsEntry("admissionDependencies", admissionSnapshot)
            .containsEntry("admissionDependenciesVersion", "push-control-admission-dependencies-v1");
        assertThat(controlCommand.requestFingerprint()).isNotEqualTo(createdRun.getValue().requestFingerprint());
        var unavailable = new IllegalStateException("TEST_MODEL_UNAVAILABLE");
        when(controlDependencies.capture(eq(projectId), any())).thenReturn(Mono.error(unavailable));
        StepVerifier.create(service.launchIndependentControlExactSingleEvaluator(projectId, datasetId,
                "failed-control-admission", new ExactSingleEvaluatorLaunchRequest(revisionId, publicationId,
                    new EvaluatorVersionSelection(exactBinding.evaluatorCode(), exactBinding.evaluatorVersionId()))))
            .expectErrorMatches(error -> error == unavailable).verify();
        verify(runs, org.mockito.Mockito.times(2)).createRun(any());

        // Recovery must not silently replace the original admission snapshot.
        when(runs.loadRunPlan(projectId, datasetRunId)).thenReturn(Mono.just(controlCommand.runPlan()));
        phase.set(new PushDatasetTestRunPort.Provisioning(projectId, datasetRunId, operationalRunId,
            "a".repeat(64), "start-key", "DRAFT_READY", 2, null));
        when(controlDependencies.verifyFrozen(eq(projectId), any(), eq(admissionSnapshot))).thenReturn(Mono.error(
            new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, "TEST_DEPENDENCIES_CHANGED")));
        org.mockito.Mockito.clearInvocations(operationalUploads, operationalStarts);
        StepVerifier.create(service.recoverProvisioning(preparing))
            .expectErrorMatches(error -> error instanceof PushQualityFailure failure
                && failure.code().equals("TEST_DEPENDENCIES_CHANGED")).verify();
        verify(operationalStarts, never()).prepareStartForTrustedWorker(any(), any(), anyString(), anyString(), any(), any(), anyString());
        verify(operationalStarts, never()).prepareIndependentControlStartForTrustedWorker(any(), any(), anyString(), anyString(), any(), any(), any(), anyString());
        verify(operationalStarts, never()).commitPreparedStartForTrustedWorker(any(), anyString());

        // Once frozen, an accepted start uses its command even when live capture is unavailable.
        phase.set(new PushDatasetTestRunPort.Provisioning(projectId, datasetRunId, operationalRunId,
            "a".repeat(64), "start-key", "START_READY", 3, frozenStart));
        when(controlDependencies.capture(eq(projectId), any())).thenReturn(Mono.error(unavailable));
        org.mockito.Mockito.clearInvocations(controlDependencies);
        StepVerifier.create(service.recoverProvisioning(preparing)).expectNext(running).verifyComplete();
        verify(controlDependencies, never()).capture(any(), any());
        verify(operationalStarts).commitPreparedStartForTrustedWorker(eq(frozenStart), anyString());
    }

    private static EvaluatorBinding binding(String code, int version) {
        UUID versionId = UUID.nameUUIDFromBytes(code.getBytes());
        return new EvaluatorBinding(
            code,
            "TEST_FAMILY",
            CONFIGURABLE_EVALUATOR_EXECUTE,
            versionId,
            version,
            Integer.toHexString(version).repeat(64),
            Map.of(),
            "global-evaluator-version:" + versionId + ":" + version,
            Integer.toHexString(version + 2).repeat(64)
        );
    }
}
