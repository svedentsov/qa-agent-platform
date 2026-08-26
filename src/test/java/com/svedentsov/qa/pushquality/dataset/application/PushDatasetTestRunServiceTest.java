package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationApplicationService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionPlan;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptLineageCompiler;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushUploadSource;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.RevisionItemSnapshot;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.EvaluatorExpectation;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Oracle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.DatasetRevision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationAttestationRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.EvaluatorVersionSelection;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ExactSingleEvaluatorLaunchRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.LaunchRunRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.TestRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.PUBLICATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RUNTIME_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

class PushDatasetTestRunServiceTest {

    @Test
    void recordsStrongAppendOnlyHeldOutContaminationAttestation() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        Instant now = Instant.parse("2026-08-30T15:00:00Z");
        DatasetRevision unknown = new DatasetRevision(
            revisionId, projectId, datasetId, 1, 1,
            DatasetPurpose.HELD_OUT, 30, "a".repeat(64),
            ContaminationStatus.UNKNOWN, null, "dataset-owner", now
        );
        DatasetRevision clean = new DatasetRevision(
            revisionId, projectId, datasetId, 1, 1,
            DatasetPurpose.HELD_OUT, 30, "a".repeat(64),
            ContaminationStatus.CLEAN, null, "dataset-owner", now
        );
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            RequestIdentity.authenticated(
                "qa-lead", "qa-lead-id", List.of(), List.of(),
                List.of(projectId.toString()), List.of()
            )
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
            mock(PushEvaluationApplicationService.class),
            mock(PushArtifactStorePort.class),
            Clock.fixed(now, ZoneOffset.UTC),
            new ObjectMapper().findAndRegisterModules()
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
            mock(PushEvaluationApplicationService.class),
            mock(PushArtifactStorePort.class),
            Clock.systemUTC(),
            new ObjectMapper().findAndRegisterModules()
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
            "d".repeat(64),
            ContaminationStatus.UNKNOWN,
            null,
            "tester",
            now
        );
        TestRun completed = new TestRun(
            UUID.randomUUID(), projectId, datasetId, revisionId,
            null, null, null, publicationId, profileId, 1,
            executionPlanDigest, DatasetPurpose.REGRESSION,
            RunStatus.COMPLETED, 1, 1, 1, 1, 0,
            null, null, now, now, now, now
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
            RequestIdentity.authenticated(
                "tester", "tester-id", List.of(), List.of(),
                List.of(projectId.toString()), List.of()
            )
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
            mock(PushEvaluationApplicationService.class),
            mock(PushArtifactStorePort.class),
            Clock.systemUTC(),
            new ObjectMapper().findAndRegisterModules()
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

    @Test
    void publishesOnlyChangedEvaluatorsWithExactLineageAndMatchingScorePolicy() {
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
        ProfileScorePolicy baseScorePolicy = new ProfileScorePolicy(
            Map.of(
                unchanged.evaluatorCode(), 1,
                target.evaluatorCode(), 1
            ),
            50,
            50,
            "SHOW",
            null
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
            "d".repeat(64),
            ContaminationStatus.UNKNOWN,
            null,
            "tester",
            now
        );
        TestRun completed = new TestRun(
            UUID.randomUUID(), projectId, datasetId, revisionId,
            null, null, null, exactPublicationId, profileId, 1,
            basePlanDigest, DatasetPurpose.REGRESSION,
            RunStatus.COMPLETED, 1, 1, 1, 1, 0,
            null, null, now, now, now, now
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
            RequestIdentity.authenticated(
                "tester", "tester-id", List.of(), List.of(),
                List.of(projectId.toString()), List.of()
            )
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
            mock(PushEvaluationApplicationService.class),
            mock(PushArtifactStorePort.class),
            Clock.systemUTC(),
            new ObjectMapper().findAndRegisterModules()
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
        Publication exact = publicationCaptor.getValue();
        assertThat(exact.bindings())
            .extracting(EvaluatorBinding::evaluatorCode)
            .containsExactly(target.evaluatorCode());
        assertThat(exact.bindings().getFirst().evaluatorVersionId())
            .isEqualTo(replacementVersionId);
        assertThat(exact.runtimeConfiguration().scorePolicy().weights())
            .containsExactlyEntriesOf(Map.of(target.evaluatorCode(), 1));
        assertThat(exact.runtimeConfiguration().scorePolicy().scoreFormula())
            .isNull();
        assertThat(exact.runtimeConfiguration().evaluatorPromptLineage()
            .matchesBindings(exact.bindings())).isTrue();
        assertThat(exact.profileVersion()).isNotEqualTo(1L);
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
            DatasetPurpose.SCREENING, 1, "a".repeat(64),
            ContaminationStatus.UNKNOWN, null, "screening-worker", now
        );
        TestRun preparing = new TestRun(
            datasetRunId, projectId, datasetId, revisionId,
            null, null, null, publicationId, profileId, 1,
            planDigest, DatasetPurpose.SCREENING,
            RunStatus.PREPARING, 1, 1, 1, 0, 0,
            null, null, now, null, now, null
        );
        TestRun running = new TestRun(
            datasetRunId, projectId, datasetId, revisionId,
            null, null, operationalRunId, publicationId, profileId, 1,
            planDigest, DatasetPurpose.SCREENING,
            RunStatus.RUNNING, 2, 1, 1, 0, 0,
            null, null, now, now, now, null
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
        PushEvaluationApplicationService operational = mock(
            PushEvaluationApplicationService.class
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
        when(operational.uploadForTrustedWorker(
            eq(projectId), any(PushUploadSource.class), anyString()
        )).thenReturn(Mono.just(draft));
        when(operational.startWithTrustedPublicationForWorker(
            eq(operationalRunId), eq("\"push-draft-1\""), anyString(),
            any(), any(), anyString()
        )).thenReturn(Mono.just(started));
        when(runs.attachOperationalRun(
            projectId, datasetRunId, 1, operationalRunId, now
        )).thenReturn(Mono.just(running));

        PushDatasetTestRunService service = new PushDatasetTestRunService(
            mock(PushProjectScopeAuthorizer.class),
            mock(PermissionDecisionService.class),
            mock(PushDatasetPort.class), runs, publications,
            evaluators, lineages, operational,
            artifacts, Clock.fixed(now, ZoneOffset.UTC),
            new ObjectMapper().findAndRegisterModules()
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

        ArgumentCaptor<PushUploadSource> upload = ArgumentCaptor.forClass(
            PushUploadSource.class
        );
        verify(operational).uploadForTrustedWorker(
            eq(projectId), upload.capture(), anyString()
        );
        DataBuffer joined = DataBufferUtils.join(
            Flux.from(upload.getValue().content())
        ).block();
        assertThat(joined).isNotNull();
        byte[] bytes = new byte[joined.readableByteCount()];
        joined.read(bytes);
        DataBufferUtils.release(joined);
        String csv = new String(bytes, StandardCharsets.UTF_8);
        assertThat(csv)
            .contains("Живой заголовок", "Живое описание")
            .contains("Заголовок инсайта", "Описание инсайта")
            .doesNotContain("[SCREENING_CONTENT_REDACTED]")
            .contains(sourceRowId.toString());
        verify(artifacts).readContentRevision(
            projectId, sourceRunId, "pushquality://private/row"
        );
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
