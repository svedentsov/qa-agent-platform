package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactReader;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceAccess;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .EvaluationProfileOption;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RescoreCommit;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartRequest;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushOperationalMetricCatalog;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.infrastructure.PushMetricCardinalityGuard;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityOperationalMetrics;
import com.svedentsov.qa.pushquality.infrastructure.PushQualitySafeTelemetry;
import com.svedentsov.qa.shared.security.RequestIdentity;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.codec.multipart.FilePart;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluationApplicationServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "60000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "60000000-0000-0000-0000-000000000002"
    );
    private static final UUID PROVIDER_ID = UUID.fromString(
            "60000000-0000-0000-0000-000000000003"
    );
    private static final Instant NOW = Instant.parse("2026-07-28T05:00:00Z");

    private PushProjectScopeAuthorizer authorizer;
    private PushArtifactStorePort artifactStore;
    private PushCsvParserPort csvParser;
    private PushRunRepositoryPort repository;
    private PushQualityAuditPort audit;
    private PushQualityAuditReceiptBoundary auditReceipts;
    private PushRowSemanticVersionPinProvider semanticPins;
    private PushProfileRuntimeSnapshotResolver profileRuntime;
    private PushEvaluatorProfileRuntimeSelector evaluatorRuntimeProfiles;
    private PushEvaluatorProfileDefaultService evaluatorDefaults;
    private PushEvaluationApplicationService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        artifactStore = mock(PushArtifactStorePort.class);
        csvParser = mock(PushCsvParserPort.class);
        repository = mock(PushRunRepositoryPort.class);
        audit = mock(PushQualityAuditPort.class);
        auditReceipts = mock(PushQualityAuditReceiptBoundary.class);
        semanticPins = mock(PushRowSemanticVersionPinProvider.class);
        profileRuntime = mock(PushProfileRuntimeSnapshotResolver.class);
        evaluatorRuntimeProfiles = mock(
                PushEvaluatorProfileRuntimeSelector.class
        );
        evaluatorDefaults = mock(PushEvaluatorProfileDefaultService.class);
        when(semanticPins.capture()).thenReturn(Mono.just(
                semanticVersions()
        ));
        when(auditReceipts.transactional(
                any(),
                any(),
                any(),
                any()
        )).thenAnswer(invocation -> invocation.getArgument(3));
        service = new PushEvaluationApplicationService(
                authorizer,
                artifactStore,
                csvParser,
                repository,
                audit,
                auditReceipts,
                new ObjectMapper().findAndRegisterModules(),
                Clock.fixed(NOW, ZoneOffset.UTC),
                PushQualityMetricsPort.noop(),
                PushQualityTelemetryPort.noop(),
                semanticPins,
                PushReferenceSnapshotPort.noop(),
                profileRuntime,
                evaluatorRuntimeProfiles,
                evaluatorDefaults
        );
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
                RequestIdentity.authenticated(
                        "owner",
                        "owner-1",
                        List.of("USER"),
                        List.of(),
                        List.of(PROJECT_ID.toString()),
                        List.of()
                )
        ));
        when(audit.preflightFailed(any())).thenReturn(Mono.empty());
        when(profileRuntime.resolve(
                eq(PROJECT_ID),
                any(PublishedProfile.class),
                any(SemanticVersionSnapshot.class),
                any(Instant.class)
        )).thenAnswer(invocation -> Mono.just(managedRuntime(
                invocation.getArgument(1),
                invocation.getArgument(3)
        )));
        when(evaluatorRuntimeProfiles.selected(PROJECT_ID, PROFILE_ID))
                .thenReturn(Mono.just(storedPublication(
                        publishedProfile(1)
                )));
    }

    @Test
    void listsProfilesOnlyAfterProjectAuthorization() {
        EvaluationProfileOption profile = new EvaluationProfileOption(
                PROFILE_ID,
                profileFamilyId(2),
                "Default mobile quality",
                2,
                true,
                "ADVISORY"
        );
        when(repository.listPublishedProfiles(PROJECT_ID))
                .thenReturn(Flux.just(profile));

        StepVerifier.create(service.listPublishedProfiles(PROJECT_ID))
                .expectNext(profile)
                .verifyComplete();

        verify(authorizer).requireProjectAccess(PROJECT_ID);
        verify(repository).listPublishedProfiles(PROJECT_ID);
    }

    @Test
    void downloadsTheAuthorizedEncryptedSourceAsAStableCsvFilename() {
        Run run = draft();
        byte[] source = csvBytes();
        when(repository.findSourceAccess(run.id())).thenReturn(Mono.just(
                new SourceAccess(
                        run.id(),
                        PROJECT_ID,
                        SourceState.AVAILABLE,
                        NOW
                )
        ));
        when(artifactStore.streamSource(
                eq(PROJECT_ID),
                eq(run.id()),
                any()
        )).thenReturn(Flux.just(
                DefaultDataBufferFactory.sharedInstance.wrap(source)
        ));

        var download = service.downloadSource(
                run.id(),
                DefaultDataBufferFactory.sharedInstance
        ).block();

        assertThat(download).isNotNull();
        assertThat(download.filename()).isEqualTo(
                "push-quality-source-" + run.id() + ".csv"
        );
        byte[] downloaded = download.content()
                .map(buffer -> {
                    byte[] bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    org.springframework.core.io.buffer.DataBufferUtils.release(
                            buffer
                    );
                    return bytes;
                })
                .blockFirst();
        assertThat(downloaded).isEqualTo(source);
        verify(authorizer).requireProjectAccess(PROJECT_ID);
        verify(artifactStore).streamSource(
                eq(PROJECT_ID),
                eq(run.id()),
                any()
        );
    }

    @Test
    void refusesToDownloadAnExpiredSourceArtifact() {
        UUID expiredRunId = UUID.randomUUID();
        when(repository.findSourceAccess(expiredRunId)).thenReturn(Mono.just(
                new SourceAccess(
                        expiredRunId,
                        PROJECT_ID,
                        SourceState.EXPIRED,
                        NOW
                )
        ));

        StepVerifier.create(service.downloadSource(
                        expiredRunId,
                        DefaultDataBufferFactory.sharedInstance
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error)
                            .isInstanceOf(PushQualityFailure.class);
                    PushQualityFailure response =
                            (PushQualityFailure) error;
                    assertThat(response.kind())
                            .isEqualTo(FailureKind.GONE);
                    assertThat(response.getMessage())
                            .isEqualTo("SOURCE_EXPIRED");
                })
                .verify();

        verify(authorizer).requireProjectAccess(PROJECT_ID);
        verify(artifactStore, never()).streamSource(any(), any(), any());
    }

    @Test
    void rebuildsAnAuthorizedUploadedDraftPreviewFromEncryptedSource()
            throws Exception {
        Run run = draft();
        Preflight preview = readyPreflightWithPreview();
        when(repository.findById(run.id())).thenReturn(Mono.just(run));
        when(repository.findSourceAccess(run.id())).thenReturn(Mono.just(
                new SourceAccess(
                        run.id(),
                        PROJECT_ID,
                        SourceState.AVAILABLE,
                        NOW
                )
        ));
        when(artifactStore.readSource(
                eq(PROJECT_ID),
                eq(run.id()),
                any()
        )).thenAnswer(invocation -> {
            ArtifactReader<?> reader = invocation.getArgument(2);
            return Mono.just(reader.read(
                    new ByteArrayInputStream(csvBytes())
            ));
        });
        when(csvParser.draftPreview(any())).thenReturn(preview);

        StepVerifier.create(service.loadDraftPreview(run.id()))
                .expectNext(preview)
                .verifyComplete();

        verify(authorizer).requireProjectAccess(PROJECT_ID);
        verify(artifactStore).readSource(
                eq(PROJECT_ID),
                eq(run.id()),
                any()
        );
        verify(csvParser).draftPreview(any());
    }

    @Test
    void refusesToRebuildPreviewAfterTheDraftHasStarted() {
        Run started = terminalRun(RunStatus.EVALUATING);
        when(repository.findById(started.id())).thenReturn(Mono.just(started));

        StepVerifier.create(service.loadDraftPreview(started.id()))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(PushQualityFailure.class);
                    PushQualityFailure response = (PushQualityFailure) error;
                    assertThat(response.kind()).isEqualTo(FailureKind.CONFLICT);
                    assertThat(response.getMessage())
                            .isEqualTo("DRAFT_PREVIEW_UNAVAILABLE");
                })
                .verify();

        verify(repository, never()).findSourceAccess(any());
        verify(artifactStore, never()).readSource(any(), any(), any());
    }

    @Test
    void refusesToRebuildPreviewAfterTheDraftSourceHasExpired() {
        Run run = draft();
        when(repository.findById(run.id())).thenReturn(Mono.just(run));
        when(repository.findSourceAccess(run.id())).thenReturn(Mono.just(
                new SourceAccess(
                        run.id(),
                        PROJECT_ID,
                        SourceState.EXPIRED,
                        NOW
                )
        ));

        StepVerifier.create(service.loadDraftPreview(run.id()))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(PushQualityFailure.class);
                    PushQualityFailure response = (PushQualityFailure) error;
                    assertThat(response.kind()).isEqualTo(FailureKind.GONE);
                    assertThat(response.getMessage())
                            .isEqualTo("SOURCE_EXPIRED");
                })
                .verify();

        verify(artifactStore, never()).readSource(any(), any(), any());
    }

    @Test
    void uploadCreatesOnlyUploadedDraftAfterPrivateStorageAndPreflight() throws Exception {
        FilePart file = csvFile();
        Preflight preflight = readyPreflight();
        when(artifactStore.storeSource(any(), any(), any())).thenAnswer(invocation -> {
            UUID runId = invocation.getArgument(1);
            return Mono.just(new StoredArtifact(
                    "pushquality://projects/" + PROJECT_ID + "/runs/" + runId + "/source",
                    "a".repeat(64),
                    48
            ));
        });
        when(artifactStore.readSource(any(), any(), any())).thenAnswer(invocation -> {
            ArtifactReader<?> reader = invocation.getArgument(2);
            return Mono.just(reader.read(new ByteArrayInputStream(csvBytes())));
        });
        when(csvParser.preflight(any())).thenReturn(preflight);
        when(repository.insertDraft(any(), anyLong()))
                .thenAnswer(invocation -> {
                    Run persisted = invocation.getArgument(0);
                    return Mono.just(persisted.withPreflight(
                            persisted.preflight().withoutPreview()
                    ));
                });

        Run result = service.upload(PROJECT_ID, source(file)).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(RunStatus.UPLOADED);
        assertThat(result.evaluationStarted()).isFalse();
        assertThat(result.startedAt()).isNull();
        assertThat(result.profileId()).isNull();
        assertThat(result.configFingerprint()).isNull();
        assertThat(result.totalScore()).isNull();
        assertThat(result.verdict()).isNull();
        assertThat(result.preflight()).isEqualTo(preflight);
        org.mockito.ArgumentCaptor<Run> inserted =
                org.mockito.ArgumentCaptor.forClass(Run.class);
        verify(repository).insertDraft(inserted.capture(), eq(48L));
        assertThat(inserted.getValue().sourceFilename())
                .isEqualTo("pushes.csv");
        assertThat(result.sourceFilename()).isEqualTo("pushes.csv");
        verify(repository, never()).start(any());
    }

    @Test
    void trustedWorkerUploadPersistsItsActorWithoutRequestAuthorization()
            throws Exception {
        FilePart file = csvFile();
        Preflight preflight = readyPreflight();
        when(artifactStore.storeSource(any(), any(), any())).thenAnswer(invocation -> {
            UUID runId = invocation.getArgument(1);
            return Mono.just(new StoredArtifact(
                    "pushquality://projects/" + PROJECT_ID + "/runs/"
                            + runId + "/source",
                    "a".repeat(64),
                    48
            ));
        });
        when(artifactStore.readSource(any(), any(), any())).thenAnswer(invocation -> {
            ArtifactReader<?> reader = invocation.getArgument(2);
            return Mono.just(reader.read(new ByteArrayInputStream(csvBytes())));
        });
        when(csvParser.preflight(any())).thenReturn(preflight);
        when(repository.insertDraft(any(), anyLong()))
                .thenAnswer(invocation -> Mono.deferContextual(context -> {
                    RequestIdentity identity = context.get(
                            RequestIdentity.CONTEXT_KEY
                    );
                    assertThat(identity.userId()).isEqualTo(
                            "push-evaluator-quality-comparison-worker-v1"
                    );
                    assertThat(identity.trustLevel()).isEqualTo(
                            RequestIdentity.TrustLevel.SERVER_INTERNAL
                    );
                    assertThat(identity.projectIds())
                            .containsExactly(PROJECT_ID.toString());
                    return Mono.just(invocation.getArgument(0));
                }));

        Run result = service.uploadForTrustedWorker(
                PROJECT_ID,
                source(file),
                "push-evaluator-quality-comparison-worker-v1"
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.ownerId())
                .isEqualTo("push-evaluator-quality-comparison-worker-v1");
        verify(authorizer, never()).requireProjectAccess(any());
    }

    @Test
    void invalidUploadIsCountedAsPreflightNotEvaluationLatency() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        PushMetricCardinalityGuard guard =
                new PushMetricCardinalityGuard();
        meters.config().meterFilter(guard);
        PushQualityOperationalMetrics operational =
                new PushQualityOperationalMetrics(
                        meters,
                        guard,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );
        PushEvaluationApplicationService instrumented =
                new PushEvaluationApplicationService(
                        authorizer,
                        artifactStore,
                        csvParser,
                        repository,
                        audit,
                        auditReceipts,
                        new ObjectMapper().findAndRegisterModules(),
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        operational,
                        PushQualitySafeTelemetry.noop(),
                        semanticPins,
                        PushReferenceSnapshotPort.noop(),
                        profileRuntime,
                        evaluatorRuntimeProfiles,
                        evaluatorDefaults
                );
        FilePart invalid = mock(FilePart.class);
        when(invalid.filename()).thenReturn("pushes.txt");

        StepVerifier.create(instrumented.upload(
                        PROJECT_ID,
                        source(invalid)
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error)
                            .isInstanceOf(PushQualityFailure.class);
                    assertThat(((PushQualityFailure) error)
                            .kind()
                            ).isEqualTo(FailureKind.UNPROCESSABLE_ENTITY);
                })
                .verify();

        assertThat(meters.get(
                        PushOperationalMetricCatalog
                                .UPLOAD_PREFLIGHT_DURATION
                )
                .tag("status", "CONTRACT_FAILURE")
                .timer()
                .count()).isEqualTo(1);
        assertThat(meters.get(
                        PushOperationalMetricCatalog.UPLOAD_DRAFTS_TOTAL
                )
                .tag("status", "PREFLIGHT_FAILED")
                .counter()
                .count()).isEqualTo(1);
        assertThat(meters.find(
                        PushOperationalMetricCatalog.EVALUATION_DURATION
                )
                .meters()).isEmpty();
        verify(authorizer, never()).requireProjectAccess(any());
    }

    @Test
    void uploadCommitAcknowledgementLossPreservesExactCommittedDraftAndSource()
            throws Exception {
        FilePart file = csvFile();
        Preflight preflight = readyPreflight();
        AtomicReference<Run> attempted = new AtomicReference<>();
        when(artifactStore.storeSource(any(), any(), any())).thenAnswer(invocation -> {
            UUID runId = invocation.getArgument(1);
            return Mono.just(new StoredArtifact(
                    "pushquality://projects/" + PROJECT_ID + "/runs/" + runId + "/source",
                    "a".repeat(64),
                    48
            ));
        });
        when(artifactStore.readSource(any(), any(), any())).thenAnswer(invocation -> {
            ArtifactReader<?> reader = invocation.getArgument(2);
            return Mono.just(reader.read(new ByteArrayInputStream(csvBytes())));
        });
        when(csvParser.preflight(any())).thenReturn(preflight);
        when(repository.insertDraft(any(), anyLong())).thenAnswer(invocation -> {
            attempted.set(invocation.getArgument(0));
            return Mono.error(new IllegalStateException("commit acknowledgement lost"));
        });
        when(repository.findById(any())).thenAnswer(invocation ->
                Mono.just(attempted.get()));

        Run result = service.upload(PROJECT_ID, source(file)).block();

        assertThat(result).isEqualTo(attempted.get());
        verify(repository).findById(result.id());
        verify(artifactStore, never()).deleteSource(any(), any());
    }

    @Test
    void uploadRolledBackDraftDeletesSourceAfterConfirmedMissingReconciliation()
            throws Exception {
        FilePart file = csvFile();
        Preflight preflight = readyPreflight();
        when(artifactStore.storeSource(any(), any(), any())).thenAnswer(invocation -> {
            UUID runId = invocation.getArgument(1);
            return Mono.just(new StoredArtifact(
                    "pushquality://projects/" + PROJECT_ID + "/runs/" + runId + "/source",
                    "a".repeat(64),
                    48
            ));
        });
        when(artifactStore.readSource(any(), any(), any())).thenAnswer(invocation -> {
            ArtifactReader<?> reader = invocation.getArgument(2);
            return Mono.just(reader.read(new ByteArrayInputStream(csvBytes())));
        });
        when(csvParser.preflight(any())).thenReturn(preflight);
        when(repository.insertDraft(any(), anyLong())).thenReturn(Mono.error(
                new IllegalStateException("draft transaction rolled back")
        ));
        when(repository.findById(any())).thenReturn(Mono.empty());
        when(artifactStore.deleteSource(any(), any())).thenReturn(Mono.empty());

        StepVerifier.create(service.upload(PROJECT_ID, source(file)))
                .expectErrorSatisfies(error ->
                        assertThat(error)
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessage("draft transaction rolled back"))
                .verify();

        verify(repository).findById(any());
        verify(artifactStore).deleteSource(eq(PROJECT_ID), any());
    }

    @Test
    void fatalPreflightFailureDeletesEncryptedArtifactAndCreatesNoDraft() throws Exception {
        FilePart file = csvFile();
        when(artifactStore.storeSource(any(), any(), any())).thenAnswer(invocation -> {
            UUID runId = invocation.getArgument(1);
            return Mono.just(new StoredArtifact(
                    "pushquality://projects/" + PROJECT_ID + "/runs/" + runId + "/source",
                    "a".repeat(64),
                    48
            ));
        });
        when(artifactStore.readSource(any(), any(), any()))
                .thenReturn(Mono.error(new IllegalArgumentException("malformed")));
        when(artifactStore.deleteSource(any(), any())).thenReturn(Mono.empty());

        StepVerifier.create(service.upload(PROJECT_ID, source(file)))
                .expectError(IllegalArgumentException.class)
                .verify();
        verify(artifactStore).deleteSource(any(), any());
        verify(repository, never()).insertDraft(any(), anyLong());
        verify(audit, never()).preflightFailed(any());
    }

    @Test
    void fatalContractPreflightFailureIsAuditedWithoutLeakingParserCause() {
        FilePart file = csvFile();
        when(artifactStore.storeSource(any(), any(), any())).thenAnswer(invocation -> {
            UUID runId = invocation.getArgument(1);
            return Mono.just(new StoredArtifact(
                    "pushquality://projects/" + PROJECT_ID + "/runs/" + runId + "/source",
                    "a".repeat(64),
                    48
            ));
        });
        when(artifactStore.readSource(any(), any(), any())).thenReturn(Mono.error(
                new PushCsvContractException(
                        "CSV_MALFORMED",
                        "raw recipient@example.test and private push text"
                )
        ));
        when(artifactStore.deleteSource(any(), any())).thenReturn(Mono.empty());

        StepVerifier.create(service.upload(PROJECT_ID, source(file)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(PushQualityFailure.class);
                    PushQualityFailure response = (PushQualityFailure) error;
                    assertThat(response.getMessage()).isEqualTo("CSV_MALFORMED");
                    assertThat(response.getCause()).isNull();
                    assertThat(response.toString())
                            .doesNotContain("recipient@example.test")
                            .doesNotContain("private push text");
                })
                .verify();

        ArgumentCaptor<PushQualityAuditPort.PreflightFailed> command =
                ArgumentCaptor.forClass(PushQualityAuditPort.PreflightFailed.class);
        verify(audit).preflightFailed(command.capture());
        assertThat(command.getValue().projectId()).isEqualTo(PROJECT_ID);
        assertThat(command.getValue().failureCode()).isEqualTo("CSV_MALFORMED");
        verify(auditReceipts).transactional(
                eq(PushQualityAuditReceiptBoundary.Event.PREFLIGHT_FAILED),
                eq(command.getValue().runId()),
                eq(NOW),
                any()
        );
        verify(repository, never()).insertDraft(any(), anyLong());
    }

    @Test
    void contractPreflightFailureIsAuditedWhenArtifactCleanupFails() {
        FilePart file = csvFile();
        when(artifactStore.storeSource(any(), any(), any())).thenAnswer(invocation -> {
            UUID runId = invocation.getArgument(1);
            return Mono.just(new StoredArtifact(
                    "pushquality://projects/" + PROJECT_ID + "/runs/" + runId + "/source",
                    "a".repeat(64),
                    48
            ));
        });
        when(artifactStore.readSource(any(), any(), any())).thenReturn(Mono.error(
                new PushCsvContractException(
                        "CSV_MALFORMED",
                        "raw recipient@example.test and private push text"
                )
        ));
        when(artifactStore.deleteSource(any(), any())).thenReturn(Mono.error(
                new IllegalStateException(
                        "cleanup path exposed recipient@example.test"
                )
        ));

        StepVerifier.create(service.upload(PROJECT_ID, source(file)))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(PushQualityFailure.class);
                    PushQualityFailure response =
                            (PushQualityFailure) error;
                    assertThat(response.getMessage())
                            .isEqualTo("CSV_MALFORMED");
                    assertThat(response.getCause()).isNull();
                    assertThat(response.toString())
                            .doesNotContain("recipient@example.test")
                            .doesNotContain("private push text")
                            .doesNotContain("cleanup path");
                })
                .verify();

        ArgumentCaptor<PushQualityAuditPort.PreflightFailed> command =
                ArgumentCaptor.forClass(
                        PushQualityAuditPort.PreflightFailed.class
                );
        verify(artifactStore).deleteSource(any(), any());
        verify(audit).preflightFailed(command.capture());
        assertThat(command.getValue().projectId()).isEqualTo(PROJECT_ID);
        assertThat(command.getValue().failureCode()).isEqualTo("CSV_MALFORMED");
        verify(repository, never()).insertDraft(any(), anyLong());
    }

    @Test
    void startBuildsStableSnapshotAndDelegatesOneAtomicCommit() {
        Run draft = draft();
        StartRequest request = startRequest();
        PublishedProfile profile = publishedProfile(3);
        when(repository.findById(draft.id())).thenReturn(Mono.just(draft));
        when(repository.findPublishedProfile(PROJECT_ID, PROFILE_ID)).thenReturn(Mono.just(profile));
        when(repository.start(any())).thenAnswer(invocation -> {
            StartCommit commit = invocation.getArgument(0);
            return Mono.just(new Run(
                    draft.id(),
                    draft.projectId(),
                    draft.ownerId(),
                    draft.sourceArtifactUri(),
                    draft.sourceSha256(),
                    draft.preflight(),
                    commit.profileId(),
                    commit.profileVersion(),
                    RunStatus.VALIDATING,
                    0,
                    draft.totalRows(),
                    0,
                    null,
                    null,
                    0,
                    draft.createdAt(),
                    draft.uploadedAt(),
                    commit.startedAt(),
                    commit.startedAt(),
                    null,
                    null,
                    RunType.INITIAL,
                    1,
                    commit.configFingerprint(),
                    commit.idempotencyKeyHash()
            ));
        });

        Run started = service.start(
                draft.id(),
                draft.etag(),
                "stable-client-key",
                request
        ).block();

        assertThat(started).isNotNull();
        assertThat(started.status()).isEqualTo(RunStatus.VALIDATING);
        assertThat(started.startedAt()).isEqualTo(NOW);
        ArgumentCaptor<StartCommit> captor = ArgumentCaptor.forClass(StartCommit.class);
        verify(repository).start(captor.capture());
        StartCommit commit = captor.getValue();
        assertThat(commit.profileVersion()).isEqualTo(3);
        assertThat(commit.inputSnapshot().get("inputSchema").toString())
                .contains("push-candidate-row-v2")
                .contains("insight_title")
                .contains("push_text");
        assertThat(commit.inputSnapshotHash()).matches("[0-9a-f]{64}");
        assertThat(commit.configFingerprint()).matches("[0-9a-f]{64}");
        assertThat(commit.idempotencyKeyHash()).matches("[0-9a-f]{64}");
        assertThat(commit.inputSnapshot())
                .containsEntry("schemaVersion", "push-input-snapshot-v5")
                .containsKey("profileRuntime");
        assertThat(commit.inputSnapshot().toString())
                .doesNotContain("stable-client-key");
        assertThat(commit.inputSnapshot())
                .containsKey("semanticVersions");
        assertThat(commit.inputSnapshot().get("semanticVersions").toString())
                .contains("push-semantic-initial-prompts-v1")
                .contains("gpt-oss-20b-local-v1")
                .contains("2".repeat(64));
        assertThat(commit.inputSnapshot())
                .doesNotContainKeys(
                        "toneOfVoiceContext",
                        "toneOfVoiceContextDigest"
                );
    }

    @Test
    void startFreezesExactManagedEvaluatorPublication() {
        Run draft = draft();
        PublishedProfile profile = publishedProfile(
                4,
                profileFamilyId(7),
                "DECISION"
        );
        ProfileRuntimeSnapshot runtime = managedRuntime(profile);
        PushProfileRuntimeSnapshotResolver runtimeResolver = mock(
                PushProfileRuntimeSnapshotResolver.class
        );
        when(runtimeResolver.resolve(
                PROJECT_ID,
                profile,
                semanticVersions(),
                NOW
        )).thenReturn(Mono.just(runtime));
        PushEvaluationApplicationService managedService =
                new PushEvaluationApplicationService(
                        authorizer,
                        artifactStore,
                        csvParser,
                        repository,
                        audit,
                        auditReceipts,
                        new ObjectMapper().findAndRegisterModules(),
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        PushQualityMetricsPort.noop(),
                        PushQualityTelemetryPort.noop(),
                        semanticPins,
                        PushReferenceSnapshotPort.noop(),
                        runtimeResolver,
                        evaluatorRuntimeProfiles,
                        evaluatorDefaults
                );
        when(repository.findById(draft.id())).thenReturn(Mono.just(draft));
        when(repository.findPublishedProfile(PROJECT_ID, PROFILE_ID))
                .thenReturn(Mono.just(profile));
        when(repository.start(any())).thenReturn(Mono.just(draft));

        managedService.start(
                draft.id(),
                draft.etag(),
                "managed-profile-start",
                startRequest()
        ).block();

        ArgumentCaptor<StartCommit> captor = ArgumentCaptor.forClass(
                StartCommit.class
        );
        verify(repository).start(captor.capture());
        StartCommit commit = captor.getValue();
        assertThat(commit.profileId()).isEqualTo(profile.id());
        assertThat(commit.profileVersion()).isEqualTo(profile.version());
        assertThat(commit.inputSnapshot().get("profileRuntime"))
                .isEqualTo(runtime);
        assertThat(runtime.profileFamilyId())
                .isEqualTo(profile.profileFamilyId());
        assertThat(runtime.evaluatorPublication().bindings())
                .extracting(binding -> binding.evaluatorCode())
                .containsExactly("TOV_TITLE_LENGTH");
        assertThat(runtime.evaluatorPublication().bindings().get(0)
                .evaluatorVersionId()).isEqualTo(
                        evaluatorVersionId()
                );
        assertThat(commit.configFingerprint()).matches("[0-9a-f]{64}");
        assertThat(commit.inputSnapshot())
                .doesNotContainKeys(
                        "toneOfVoiceContext",
                        "toneOfVoiceContextDigest"
                );
        verify(runtimeResolver).resolve(
                PROJECT_ID,
                profile,
                semanticVersions(),
                NOW
        );
    }

    @Test
    void configurableStartDoesNotCreateHiddenEvaluatorContext() {
        Run draft = draft();
        PublishedProfile profile = publishedProfile(
                5,
                profileFamilyId(8),
                "ADVISORY"
        );
        ProfileRuntimeSnapshot runtime = managedRuntime(profile);
        PushProfileRuntimeSnapshotResolver runtimeResolver = mock(
                PushProfileRuntimeSnapshotResolver.class
        );
        when(runtimeResolver.resolve(
                PROJECT_ID,
                profile,
                semanticVersions(),
                NOW
        )).thenReturn(Mono.just(runtime));
        PushEvaluationApplicationService configurableService =
                new PushEvaluationApplicationService(
                        authorizer,
                        artifactStore,
                        csvParser,
                        repository,
                        audit,
                        auditReceipts,
                        new ObjectMapper().findAndRegisterModules(),
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        PushQualityMetricsPort.noop(),
                        PushQualityTelemetryPort.noop(),
                        semanticPins,
                        PushReferenceSnapshotPort.noop(),
                        runtimeResolver,
                        evaluatorRuntimeProfiles,
                        evaluatorDefaults
                );
        when(repository.findById(draft.id())).thenReturn(Mono.just(draft));
        when(repository.findPublishedProfile(PROJECT_ID, PROFILE_ID))
                .thenReturn(Mono.just(profile));
        when(repository.start(any())).thenReturn(Mono.just(draft));

        configurableService.start(
                draft.id(),
                draft.etag(),
                "configurable-context-start",
                startRequest()
        ).block();

        ArgumentCaptor<StartCommit> captor = ArgumentCaptor.forClass(
                StartCommit.class
        );
        verify(repository).start(captor.capture());
        StartCommit commit = captor.getValue();
        assertThat(commit.inputSnapshot())
                .containsKey("profileRuntimeCommand")
                .doesNotContainKeys(
                        "toneOfVoiceContext",
                        "toneOfVoiceContextDigest",
                        "toneOfVoiceContextCommand"
                );
    }

    @Test
    void configurableRetryKeepsStableCommandFingerprintWhenClockAdvances() {
        Run draft = draft();
        PublishedProfile profile = publishedProfile(
                5,
                profileFamilyId(9),
                "ADVISORY"
        );
        Clock advancingClock = mock(Clock.class);
        when(advancingClock.instant()).thenReturn(
                NOW,
                NOW.plusSeconds(1)
        );
        PushProfileRuntimeSnapshotResolver runtimeResolver = mock(
                PushProfileRuntimeSnapshotResolver.class
        );
        when(runtimeResolver.resolve(
                eq(PROJECT_ID),
                eq(profile),
                eq(semanticVersions()),
                any(Instant.class)
        )).thenAnswer(invocation -> Mono.just(managedRuntime(
                profile,
                invocation.getArgument(3)
        )));
        PushEvaluationApplicationService configurableService =
                new PushEvaluationApplicationService(
                        authorizer,
                        artifactStore,
                        csvParser,
                        repository,
                        audit,
                        auditReceipts,
                        new ObjectMapper().findAndRegisterModules(),
                        advancingClock,
                        PushQualityMetricsPort.noop(),
                        PushQualityTelemetryPort.noop(),
                        semanticPins,
                        PushReferenceSnapshotPort.noop(),
                        runtimeResolver,
                        evaluatorRuntimeProfiles,
                        evaluatorDefaults
                );
        when(repository.findById(draft.id())).thenReturn(Mono.just(draft));
        when(repository.findPublishedProfile(PROJECT_ID, PROFILE_ID))
                .thenReturn(Mono.just(profile));
        when(repository.start(any())).thenReturn(Mono.just(draft));

        configurableService.start(
                draft.id(),
                draft.etag(),
                "same-retry-key",
                startRequest()
        ).block();
        configurableService.start(
                draft.id(),
                draft.etag(),
                "same-retry-key",
                startRequest()
        ).block();

        ArgumentCaptor<StartCommit> captor = ArgumentCaptor.forClass(
                StartCommit.class
        );
        verify(repository, times(2)).start(captor.capture());
        StartCommit first = captor.getAllValues().get(0);
        StartCommit retry = captor.getAllValues().get(1);
        assertThat(first.inputSnapshotHash())
                .isNotEqualTo(retry.inputSnapshotHash());
        assertThat(first.configFingerprint())
                .isEqualTo(retry.configFingerprint());
        assertThat(first.inputSnapshot().get(
                "profileRuntimeCommand"
        )).isEqualTo(retry.inputSnapshot().get(
                "profileRuntimeCommand"
        ));
        assertThat(first.inputSnapshot()).doesNotContainKeys(
                "toneOfVoiceContext",
                "toneOfVoiceContextDigest",
                "toneOfVoiceContextCommand"
        );
    }

    @Test
    void startSeparatesInputIdentityFromComparableConfiguration() {
        Run firstDraft = draft();
        Run secondDraft = draft(
                UUID.fromString(
                        "60000000-0000-0000-0000-000000000005"
                ),
                "c".repeat(64)
        );
        Run changedConfigDraft = draft(
                UUID.fromString(
                        "60000000-0000-0000-0000-000000000006"
                ),
                "d".repeat(64)
        );
        PublishedProfile profile = publishedProfile(3);
        when(repository.findById(firstDraft.id()))
                .thenReturn(Mono.just(firstDraft));
        when(repository.findById(secondDraft.id()))
                .thenReturn(Mono.just(secondDraft));
        when(repository.findById(changedConfigDraft.id()))
                .thenReturn(Mono.just(changedConfigDraft));
        when(repository.findPublishedProfile(PROJECT_ID, PROFILE_ID))
                .thenReturn(Mono.just(profile));
        when(repository.start(any())).thenAnswer(invocation -> {
            StartCommit commit = invocation.getArgument(0);
            if (commit.runId().equals(secondDraft.id())) {
                return Mono.just(secondDraft);
            }
            if (commit.runId().equals(changedConfigDraft.id())) {
                return Mono.just(changedConfigDraft);
            }
            return Mono.just(firstDraft);
        });

        service.start(
                firstDraft.id(),
                firstDraft.etag(),
                "configuration-key-1",
                startRequest()
        ).block();
        service.start(
                secondDraft.id(),
                secondDraft.etag(),
                "configuration-key-2",
                startRequest()
        ).block();
        service.start(
                changedConfigDraft.id(),
                changedConfigDraft.etag(),
                "configuration-key-3",
                new StartRequest(PROFILE_ID, "Другой контекст кампании")
        ).block();

        ArgumentCaptor<StartCommit> captor =
                ArgumentCaptor.forClass(StartCommit.class);
        verify(repository, times(3)).start(captor.capture());
        List<StartCommit> commits = captor.getAllValues();
        StartCommit first = commits.get(0);
        StartCommit equivalent = commits.get(1);
        StartCommit changed = commits.get(2);
        assertThat(first.inputSnapshotHash())
                .isNotEqualTo(equivalent.inputSnapshotHash());
        assertThat(first.configFingerprint())
                .isEqualTo(equivalent.configFingerprint())
                .isNotEqualTo(changed.configFingerprint());
        assertThat(first.inputSnapshot())
                .containsEntry("runId", firstDraft.id().toString())
                .containsEntry("sourceSha256", firstDraft.sourceSha256());
        assertThat(equivalent.inputSnapshot())
                .containsEntry("runId", secondDraft.id().toString())
                .containsEntry("sourceSha256", secondDraft.sourceSha256());
    }

    @Test
    void startsFromSelectedConfigurablePublicationWithoutLegacyProfileLookup() {
        Run draft = draft();
        PublishedProfile profile = publishedProfile(
                2,
                profileFamilyId(10),
                "ADVISORY"
        );
        PushProfileRuntimeSnapshotResolver runtime = mock(
                PushProfileRuntimeSnapshotResolver.class
        );
        PushEvaluatorProfileRuntimeSelector runtimeProfiles = mock(
                PushEvaluatorProfileRuntimeSelector.class
        );
        PushEvaluatorProfileDefaultService defaults = mock(
                PushEvaluatorProfileDefaultService.class
        );
        PushEvaluationApplicationService configurableService =
                new PushEvaluationApplicationService(
                        authorizer,
                        artifactStore,
                        csvParser,
                        repository,
                        audit,
                        auditReceipts,
                        new ObjectMapper().findAndRegisterModules(),
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        PushQualityMetricsPort.noop(),
                        PushQualityTelemetryPort.noop(),
                        semanticPins,
                        PushReferenceSnapshotPort.noop(),
                        runtime,
                        runtimeProfiles,
                        defaults
                );
        when(repository.findById(draft.id())).thenReturn(Mono.just(draft));
        var storedPublication = storedPublication(profile);
        when(defaults.current(PROJECT_ID)).thenReturn(Mono.just(
                new PushEvaluatorProfileDefaultService.DefaultSelection(
                        new PushEvaluatorProfileDefaultPort.DefaultEvent(
                                UUID.randomUUID(), PROJECT_ID,
                                storedPublication.id(), "test", NOW
                        ),
                        storedPublication
                )
        ));
        when(runtime.resolveConfigurable(
                eq(PROJECT_ID),
                eq(storedPublication),
                any(),
                any()
        )).thenReturn(Mono.just(managedRuntime(profile)));
        when(repository.start(any())).thenReturn(Mono.just(draft));

        StepVerifier.create(configurableService.startWithConfigurableProfile(
                        draft.id(),
                        draft.etag(),
                        "configurable-runtime-key",
                        startRequest()
                ))
                .expectNext(draft)
                .verifyComplete();

        verify(repository, never()).findPublishedProfile(
                PROJECT_ID, PROFILE_ID
        );
    }

    @Test
    void trustedWorkerStartsExactPublicationWithoutRequestAuthorization() {
        Run draft = draft();
        PublishedProfile profile = publishedProfile(
                2,
                profileFamilyId(10),
                "ADVISORY"
        );
        var storedPublication = storedPublication(profile);
        when(repository.findById(draft.id())).thenReturn(Mono.just(draft));
        when(profileRuntime.resolveConfigurable(
                eq(PROJECT_ID),
                eq(storedPublication),
                any(),
                any()
        )).thenReturn(Mono.just(managedRuntime(profile)));
        when(repository.start(any())).thenAnswer(invocation ->
                Mono.deferContextual(context -> {
                    RequestIdentity identity = context.get(
                            RequestIdentity.CONTEXT_KEY
                    );
                    assertThat(identity.userId()).isEqualTo(
                            "push-evaluator-quality-comparison-worker-v1"
                    );
                    assertThat(identity.trustLevel()).isEqualTo(
                            RequestIdentity.TrustLevel.SERVER_INTERNAL
                    );
                    assertThat(identity.projectIds())
                            .containsExactly(PROJECT_ID.toString());
                    return Mono.just(draft);
                }));

        StepVerifier.create(service.startWithTrustedPublicationForWorker(
                        draft.id(),
                        draft.etag(),
                        "trusted-worker-start",
                        startRequest(),
                        storedPublication,
                        "push-evaluator-quality-comparison-worker-v1"
                ))
                .expectNext(draft)
                .verifyComplete();

        ArgumentCaptor<StartCommit> commit = ArgumentCaptor.forClass(
                StartCommit.class
        );
        verify(repository).start(commit.capture());
        assertThat(commit.getValue().ownerId())
                .isEqualTo("push-evaluator-quality-comparison-worker-v1");
        verify(authorizer, never()).requireProjectAccess(any());
        verify(repository, never()).findPublishedProfile(any(), any());
    }

    @Test
    void stableProfileRuntimePinsTheExactEvaluatorPublication() {
        PublishedProfile profile = publishedProfile(
                2,
                profileFamilyId(9),
                "ADVISORY"
        );
        var runtime = managedRuntime(profile);

        Map<String, Object> stable = PushEvaluationApplicationService
                .stableProfileRuntime(runtime);

        assertThat(stable).containsEntry(
                "evaluatorPublication",
                runtime.evaluatorPublication()
        );
    }

    private static SemanticVersionSnapshot semanticVersions() {
        return new SemanticVersionSnapshot(
                PushRowSemanticRuntimeService.INITIAL_PROMPT_SET_VERSION,
                com.svedentsov.qa.pushquality.domain
                        .PushSemanticRubricContracts.REGISTRY_VERSION,
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                "2".repeat(64)
        );
    }

    private static PublishedProfile publishedProfile(int version) {
        return publishedProfile(
                version,
                profileFamilyId(version),
                "ADVISORY"
        );
    }

    private static PublishedProfile publishedProfile(
            int version,
            UUID familyId,
            String aiMode
    ) {
        return new PublishedProfile(
                PROFILE_ID,
                PROJECT_ID,
                familyId,
                version,
                "PUBLISHED",
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluationProfileSchemaCatalog.CURRENT,
                "b".repeat(64),
                aiMode,
                true,
                null
        );
    }

    private static UUID profileFamilyId(int suffix) {
        return UUID.fromString(
                "60000000-0000-0000-0000-%012d".formatted(suffix)
        );
    }

    private static UUID evaluatorVersionId() {
        return UUID.fromString(
                "10000000-0000-0000-0000-000000000001"
        );
    }

    private static PushEvaluatorProfilePublicationPort.StoredPublication
            storedPublication(PublishedProfile profile) {
        return new PushEvaluatorProfilePublicationPort.StoredPublication(
                UUID.nameUUIDFromBytes((profile.id() + ":" + profile.version())
                        .getBytes(StandardCharsets.UTF_8)),
                exactPublication(profile, NOW),
                "test",
                NOW
        );
    }

    private static com.svedentsov.qa.pushquality.domain
            .PushEvaluatorProfileContracts.Publication exactPublication(
            PublishedProfile profile,
            Instant capturedAt
    ) {
        var bindings = List.of(new com.svedentsov.qa.pushquality.domain
                .PushEvaluatorProfileContracts.EvaluatorBinding(
                "TOV_TITLE_LENGTH",
                "TONE_OF_VOICE",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                evaluatorVersionId(),
                1,
                "a".repeat(64),
                Map.of(),
                "prompt-v1",
                "d".repeat(64)
        ));
        var runtimeConfiguration = com.svedentsov.qa.pushquality.domain
                .PushEvaluatorProfileContracts.RuntimeConfiguration
                .from(profile)
                .withEvaluatorPromptLineage(
                        com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorProfileContracts
                                .EvaluatorPromptLineage.materialized(
                                        bindings,
                                        "e".repeat(64)
                                )
                );
        return new PushEvaluatorProfilePublicationCompiler()
                .compileBindings(
                        profile.projectId(),
                        profile.id(),
                        profile.version(),
                        bindings,
                        runtimeConfiguration,
                        capturedAt
                );
    }

    private static ProfileRuntimeSnapshot managedRuntime(
            PublishedProfile profile
    ) {
        return managedRuntime(profile, NOW);
    }

    private static ProfileRuntimeSnapshot managedRuntime(
            PublishedProfile profile,
            Instant capturedAt
    ) {
        var publication = exactPublication(profile, NOW);
        return new ProfileRuntimeSnapshot(
                "push-profile-run-lineage-v1",
                profile.id(),
                profile.profileFamilyId(),
                profile.version(),
                profile.profileSchemaVersion(),
                profile.configFingerprint(),
                profile.requestedAiMode(),
                "ADVISORY",
                capturedAt,
                profile.scorePolicy(),
                publication
        );
    }

    @Test
    void invalidEtagOrMappingDoesNotCreateApprovalOrQueueCommit() {
        Run draft = draft();
        when(repository.findById(draft.id())).thenReturn(Mono.just(draft));

        StepVerifier.create(service.start(
                        draft.id(),
                        "\"stale\"",
                        "key",
                        startRequest()
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(PushQualityFailure.class);
                    assertThat(((PushQualityFailure) error).kind())
                            .isEqualTo(FailureKind.PRECONDITION_FAILED);
                })
                .verify();
        verify(repository, never()).findPublishedProfile(any(), any());
        verify(repository, never()).start(any());
    }

    @Test
    void expiredDraftRejectsStartBeforeProfileLookupOrCommit() {
        Run draft = draft();
        Run expired = new Run(
                draft.id(),
                draft.projectId(),
                draft.ownerId(),
                draft.sourceArtifactUri(),
                draft.sourceSha256(),
                draft.preflight(),
                null,
                null,
                RunStatus.CANCELLED,
                0,
                draft.totalRows(),
                0,
                null,
                null,
                0,
                draft.createdAt(),
                draft.uploadedAt(),
                null,
                NOW,
                NOW,
                "DRAFT_EXPIRED",
                RunType.INITIAL,
                1,
                null,
                null
        );
        when(repository.findById(draft.id())).thenReturn(Mono.just(expired));

        StepVerifier.create(service.start(
                        draft.id(),
                        draft.etag(),
                        "key",
                        startRequest()
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(PushQualityFailure.class);
                    PushQualityFailure response =
                            (PushQualityFailure) error;
                    assertThat(response.kind()).isEqualTo(FailureKind.GONE);
                    assertThat(response.getMessage()).isEqualTo("DRAFT_EXPIRED");
                })
                .verify();

        verify(repository, never()).findPublishedProfile(any(), any());
        verify(repository, never()).start(any());
    }

    @Test
    void rescoreClonesSourceAndCreatesLinkedImmutableRun() {
        Run parent = terminalRun(RunStatus.CANCELLED);
        when(repository.findById(parent.id())).thenReturn(Mono.just(parent));
        when(repository.findRescoreByIdempotency(
                eq(PROJECT_ID),
                eq("owner-1"),
                eq(parent.id()),
                anyString()
        )).thenReturn(Mono.empty());
        when(artifactStore.cloneSource(
                eq(PROJECT_ID),
                eq(parent.id()),
                any()
        )).thenAnswer(invocation -> {
            UUID childId = invocation.getArgument(2);
            return Mono.just(new StoredArtifact(
                    "pushquality://projects/" + PROJECT_ID
                            + "/runs/" + childId + "/source",
                    parent.sourceSha256(),
                    48
            ));
        });
        when(repository.rescore(any())).thenAnswer(invocation -> {
            RescoreCommit commit = invocation.getArgument(0);
            return Mono.just(new Run(
                    commit.runId(),
                    commit.projectId(),
                    commit.ownerId(),
                    commit.sourceArtifactUri(),
                    commit.sourceSha256(),
                    parent.preflight(),
                    parent.profileId(),
                    parent.profileVersion(),
                    RunStatus.VALIDATING,
                    0,
                    parent.totalRows(),
                    0,
                    null,
                    null,
                    0,
                    NOW,
                    NOW,
                    NOW,
                    NOW,
                    null,
                    null,
                    parent.id(),
                    parent.id(),
                    RunType.FULL_RESCORE,
                    1,
                    parent.configFingerprint(),
                    commit.idempotencyKeyHash()
            ));
        });

        Run child = service.rescore(
                parent.id(),
                "rescore-client-key"
        ).block();

        assertThat(child).isNotNull();
        assertThat(child.id()).isNotEqualTo(parent.id());
        assertThat(child.parentRunId()).isEqualTo(parent.id());
        assertThat(child.rootRunId()).isEqualTo(parent.id());
        assertThat(child.runType()).isEqualTo(RunType.FULL_RESCORE);
        assertThat(child.status()).isEqualTo(RunStatus.VALIDATING);
        ArgumentCaptor<RescoreCommit> captor =
                ArgumentCaptor.forClass(RescoreCommit.class);
        verify(repository).rescore(captor.capture());
        assertThat(captor.getValue().parentRunId()).isEqualTo(parent.id());
        assertThat(captor.getValue().sourceSha256())
                .isEqualTo(parent.sourceSha256());
        assertThat(captor.getValue().idempotencyKeyHash())
                .matches("[0-9a-f]{64}");
        verify(artifactStore, never()).deleteSource(any(), any());
    }

    @Test
    void rescoreReplayAvoidsArtifactIoEvenWhenParentSourceIsUnavailable() {
        Run terminal = terminalRun(RunStatus.COMPLETED);
        Run unavailableParent = new Run(
                terminal.id(),
                terminal.projectId(),
                terminal.ownerId(),
                null,
                terminal.sourceSha256(),
                terminal.preflight(),
                terminal.profileId(),
                terminal.profileVersion(),
                terminal.status(),
                terminal.progress(),
                terminal.totalRows(),
                terminal.processedRows(),
                terminal.totalScore(),
                terminal.verdict(),
                terminal.decisionVersion(),
                terminal.createdAt(),
                terminal.uploadedAt(),
                terminal.startedAt(),
                terminal.updatedAt(),
                terminal.completedAt(),
                terminal.failureCode(),
                terminal.parentRunId(),
                terminal.rootRunId(),
                terminal.runType(),
                terminal.version(),
                terminal.configFingerprint(),
                terminal.idempotencyKeyHash()
        );
        Run replay = rescoreRun(
                unavailableParent,
                UUID.randomUUID(),
                "d".repeat(64)
        );
        when(repository.findById(unavailableParent.id()))
                .thenReturn(Mono.just(unavailableParent));
        when(repository.findRescoreByIdempotency(
                eq(PROJECT_ID),
                eq("owner-1"),
                eq(unavailableParent.id()),
                anyString()
        )).thenReturn(Mono.just(replay));

        StepVerifier.create(service.rescore(
                        unavailableParent.id(),
                        "rescore-replay-key"
                ))
                .expectNext(replay)
                .verifyComplete();

        verify(artifactStore, never()).cloneSource(any(), any(), any());
        verify(artifactStore, never()).deleteSource(any(), any());
        verify(repository, never()).rescore(any());
    }

    @Test
    void concurrentRescoreLoserCleanupCannotFailConfirmedReplay() {
        Run parent = terminalRun(RunStatus.COMPLETED);
        Run winner = rescoreRun(
                parent,
                UUID.randomUUID(),
                "e".repeat(64)
        );
        when(repository.findById(parent.id())).thenReturn(Mono.just(parent));
        when(repository.findRescoreByIdempotency(
                eq(PROJECT_ID),
                eq("owner-1"),
                eq(parent.id()),
                anyString()
        )).thenReturn(Mono.empty());
        when(artifactStore.cloneSource(
                eq(PROJECT_ID),
                eq(parent.id()),
                any()
        )).thenAnswer(invocation -> {
            UUID loserId = invocation.getArgument(2);
            return Mono.just(new StoredArtifact(
                    "pushquality://projects/" + PROJECT_ID
                            + "/runs/" + loserId + "/source",
                    parent.sourceSha256(),
                    48
            ));
        });
        when(repository.rescore(any())).thenReturn(Mono.just(winner));
        when(artifactStore.deleteSource(eq(PROJECT_ID), any()))
                .thenReturn(Mono.error(new IllegalStateException(
                        "temporary cleanup failure"
                )));

        StepVerifier.create(service.rescore(
                        parent.id(),
                        "concurrent-rescore-key"
                ))
                .expectNext(winner)
                .verifyComplete();

        verify(artifactStore).deleteSource(eq(PROJECT_ID), any());
    }

    @Test
    void rescoreRejectsANonTerminalParentBeforeCloningSource() {
        Run parent = terminalRun(RunStatus.EVALUATING);
        when(repository.findById(parent.id())).thenReturn(Mono.just(parent));
        when(repository.findRescoreByIdempotency(
                eq(PROJECT_ID),
                eq("owner-1"),
                eq(parent.id()),
                anyString()
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.rescore(parent.id(), "rescore-key"))
                .expectErrorSatisfies(error -> {
                    assertThat(error)
                            .isInstanceOf(PushQualityFailure.class);
                    PushQualityFailure response =
                            (PushQualityFailure) error;
                    assertThat(response.kind())
                            .isEqualTo(FailureKind.CONFLICT);
                    assertThat(response.getMessage())
                            .isEqualTo("RESCORE_SOURCE_NOT_TERMINAL");
                })
                .verify();

        verify(artifactStore, never())
                .cloneSource(any(), any(), any());
        verify(repository, never()).rescore(any());
    }

    private static FilePart csvFile() {
        FilePart file = mock(FilePart.class);
        when(file.filename()).thenReturn("pushes.csv");
        when(file.content()).thenReturn(Flux.just(
                DefaultDataBufferFactory.sharedInstance.wrap(csvBytes())
        ));
        return file;
    }

    private static byte[] csvBytes() {
        return ("id,insight_title,insight_description,push_title,push_text\n"
                + "u-1,Interest,Observed interest,Hello,World\n")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static Preflight readyPreflight() {
        return new Preflight(
                PreflightStatus.READY,
                "UTF-8",
                ",",
                List.of(
                        "id",
                        "insight_title",
                        "insight_description",
                        "push_title",
                        "push_text"
                ),
                1,
                20,
                InputSchemaSnapshot.v2(),
                List.of()
        );
    }

    private static Preflight readyPreflightWithPreview() {
        return new Preflight(
                PreflightStatus.READY,
                "UTF-8",
                ",",
                List.of(
                        "id",
                        "insight_title",
                        "insight_description",
                        "push_title",
                        "push_text"
                ),
                1,
                20,
                List.of(Map.of(
                        "id", "u-1",
                        "insight_title", "Interest",
                        "insight_description", "Observed interest",
                        "push_title", "Hello",
                        "push_text", "World"
                )),
                InputSchemaSnapshot.v2(),
                List.of()
        );
    }

    private static Run draft() {
        return draft(
                UUID.fromString(
                        "60000000-0000-0000-0000-000000000004"
                ),
                "a".repeat(64)
        );
    }

    private static Run draft(UUID runId, String sourceSha256) {
        return new Run(
                runId,
                PROJECT_ID,
                "owner-1",
                "pushquality://projects/" + PROJECT_ID + "/runs/" + runId + "/source",
                sourceSha256,
                readyPreflight(),
                null,
                null,
                RunStatus.UPLOADED,
                0,
                1,
                0,
                null,
                null,
                0,
                NOW.minusSeconds(10),
                NOW.minusSeconds(10),
                null,
                NOW.minusSeconds(10),
                null,
                null,
                RunType.INITIAL,
                0,
                null,
                null
        );
    }

    private static Run terminalRun(RunStatus status) {
        Run draft = draft();
        return new Run(
                draft.id(),
                draft.projectId(),
                draft.ownerId(),
                draft.sourceArtifactUri(),
                draft.sourceSha256(),
                draft.preflight(),
                PROFILE_ID,
                3,
                status,
                status == RunStatus.EVALUATING ? 0.5 : 1,
                draft.totalRows(),
                status == RunStatus.EVALUATING ? 0 : draft.totalRows(),
                null,
                null,
                2,
                draft.createdAt(),
                draft.uploadedAt(),
                NOW.minusSeconds(5),
                NOW,
                status == RunStatus.EVALUATING ? null : NOW,
                status == RunStatus.CANCELLED ? "USER_CANCELLED" : null,
                null,
                null,
                RunType.INITIAL,
                2,
                "b".repeat(64),
                "c".repeat(64)
        );
    }

    private static Run rescoreRun(
            Run parent,
            UUID runId,
            String idempotencyKeyHash
    ) {
        return new Run(
                runId,
                parent.projectId(),
                "owner-1",
                "pushquality://projects/" + parent.projectId()
                        + "/runs/" + runId + "/source",
                parent.sourceSha256(),
                parent.preflight(),
                parent.profileId(),
                parent.profileVersion(),
                RunStatus.VALIDATING,
                0,
                parent.totalRows(),
                0,
                null,
                null,
                0,
                NOW,
                NOW,
                NOW,
                NOW,
                null,
                null,
                parent.id(),
                parent.rootRunId() == null
                        ? parent.id()
                        : parent.rootRunId(),
                RunType.FULL_RESCORE,
                1,
                parent.configFingerprint(),
                idempotencyKeyHash
        );
    }

    private static StartRequest startRequest() {
        return new StartRequest(
                PROFILE_ID,
                null
        );
    }

    private static PushUploadSource source(FilePart part) {
        return new PushUploadSource(part.filename(), part.content());
    }
}
