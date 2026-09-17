package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactReader;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceAccess;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort.ReplaceDraftSource;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushUploadNormalizerPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushExecutionIdentityPort;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationRescoreService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationSnapshotSupport;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationStartService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushOperationalMetricCatalog;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
    .SemanticVersionSnapshot;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;
import com.svedentsov.qa.pushquality.infrastructure.PushMetricCardinalityGuard;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityOperationalMetrics;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushExecutionIdentityAdapter;
import com.svedentsov.qa.shared.security.RequestIdentity;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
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
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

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
    private PushUploadNormalizerPort uploadNormalizer;
    private PushRunRepositoryPort repository;
    private PushQualityAuditPort audit;
    private PushQualityAuditReceiptBoundary auditReceipts;
    private PushRowSemanticVersionPinProvider semanticPins;
    private PushProfileRuntimeSnapshotResolver profileRuntime;
    private PushEvaluatorProfileRuntimeSelector evaluatorRuntimeProfiles;
    private PushEvaluatorProfileDefaultService evaluatorDefaults;
    private PushEvaluationUploadService uploads;
    private PushEvaluationStartService starts;
    private PushEvaluationRescoreService rescores;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        artifactStore = mock(PushArtifactStorePort.class);
        csvParser = mock(PushCsvParserPort.class);
        uploadNormalizer = source -> Mono.just(source);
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
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        PushExecutionIdentityPort identities =
            new PlatformPushExecutionIdentityAdapter();
        PushQualityMetricsPort metrics =
            PushQualityPortTestDoubles.metrics();
        PushQualityTelemetryPort telemetry =
            PushQualityPortTestDoubles.telemetry();
        uploads = new PushEvaluationUploadService(
            authorizer,
            identities,
            artifactStore,
            csvParser,
            uploadNormalizer,
            repository,
            audit,
            auditReceipts,
            clock,
            metrics,
            telemetry
        );
        starts = new PushEvaluationStartService(
            authorizer,
            identities,
            repository,
            mapper,
            clock,
            telemetry,
            unboundReferenceSnapshots(),
            profileRuntime,
            evaluatorRuntimeProfiles,
            evaluatorDefaults
        );
        rescores = new PushEvaluationRescoreService(
            authorizer,
            artifactStore,
            repository,
            telemetry,
            clock,
            mapper,
            profileRuntime,
            evaluatorRuntimeProfiles
        );
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
            new PushActor(
                "owner-1",
                Optional.of("owner"),
                PushActor.TrustLevel.AUTHENTICATED
            )
        ));
        when(audit.preflightFailed(any())).thenReturn(Mono.empty());
        when(evaluatorRuntimeProfiles.selected(PROJECT_ID, PROFILE_ID))
            .thenReturn(Mono.just(storedPublication(
                publishedProfile(1)
            )));
        when(evaluatorRuntimeProfiles.published(
            PROJECT_ID,
            PROFILE_ID,
            3L
        )).thenReturn(Mono.just(storedPublication(
            publishedProfile(3)
        )));
        when(profileRuntime.resolveConfigurable(
            eq(PROJECT_ID),
            any(PushEvaluatorProfilePublicationPort.StoredPublication.class),
            any(SemanticVersionSnapshot.class),
            any(Instant.class)
        )).thenAnswer(invocation -> {
            PushEvaluatorProfilePublicationPort.StoredPublication stored =
                invocation.getArgument(1);
            PublishedProfile profile = publishedProfile(
                Math.toIntExact(stored.publication().profileVersion())
            );
            return Mono.just(managedRuntime(
                profile,
                invocation.getArgument(3)
            ));
        });
        when(repository.findInputSnapshot(any(UUID.class)))
            .thenReturn(Mono.just(rescoreInputSnapshot()));
    }

    private void selectCurrentPublication(PublishedProfile profile) {
        var stored = storedPublication(profile);
        when(evaluatorDefaults.current(PROJECT_ID)).thenReturn(Mono.just(
            new PushEvaluatorProfileDefaultService.DefaultSelection(
                new PushEvaluatorProfileDefaultPort.DefaultEvent(
                    UUID.nameUUIDFromBytes(("default:" + profile.version())
                        .getBytes(StandardCharsets.UTF_8)),
                    PROJECT_ID,
                    stored.id(),
                    "test",
                    NOW
                ),
                stored
            )
        ));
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

        StepVerifier.create(starts.listPublishedProfiles(PROJECT_ID))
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

        var download = uploads.downloadSource(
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

        StepVerifier.create(uploads.downloadSource(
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

        StepVerifier.create(uploads.loadDraftPreview(run.id()))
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

        StepVerifier.create(uploads.loadDraftPreview(started.id()))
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

        StepVerifier.create(uploads.loadDraftPreview(run.id()))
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
        PushUploadSource file = csvFile();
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

        Run result = uploads.upload(PROJECT_ID, source(file)).block();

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
    void sourceReplacementPreflightsBeforeSubmittingSameRunIdAndVersion() {
        Run existing = draft().withSourceFilename("previous.csv");
        byte[] replacementBytes = syntheticCsvBytes();
        PushUploadSource replacement = new PushUploadSource(
            "replacement.csv",
            Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(replacementBytes))
        );
        Preflight preflight = readyPreflightWithPreview();
        when(repository.findById(existing.id())).thenReturn(Mono.just(existing));
        when(repository.findSourceAccess(existing.id())).thenReturn(Mono.just(
            new SourceAccess(existing.id(), PROJECT_ID, SourceState.AVAILABLE, NOW)
        ));
        when(csvParser.preflight(any())).thenReturn(preflight);
        when(repository.replaceDraftSource(any())).thenAnswer(invocation ->
            Mono.just(existing.withPreflight(preflight))
        );

        Run result = uploads.replaceSource(
            existing.id(),
            existing.etag(),
            replacement
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.id()).isEqualTo(existing.id());
        assertThat(result.preflight()).isEqualTo(preflight);
        ArgumentCaptor<ReplaceDraftSource> replacementCommand =
            ArgumentCaptor.forClass(ReplaceDraftSource.class);
        verify(repository).replaceDraftSource(replacementCommand.capture());
        assertThat(replacementCommand.getValue().runId()).isEqualTo(existing.id());
        assertThat(replacementCommand.getValue().projectId()).isEqualTo(PROJECT_ID);
        assertThat(replacementCommand.getValue().ownerId()).isEqualTo("owner-1");
        assertThat(replacementCommand.getValue().expectedVersion()).isEqualTo(existing.version());
        assertThat(replacementCommand.getValue().sourceSha256())
            .isEqualTo(sha256(replacementBytes));
        assertThat(replacementCommand.getValue().sourceSha256())
            .matches("[0-9a-f]{64}")
            .isNotEqualTo(existing.sourceSha256());
        assertThat(replacementCommand.getValue().sourceFilename())
            .isEqualTo("replacement.csv");
    }

    @Test
    void sourceReplacementRejectsWrongOwnerAndStaleDraftEtagBeforePreflight() {
        Run staleDraft = draft(UUID.fromString(
            "60000000-0000-0000-0000-000000000008"
        ), "c".repeat(64));
        Run otherOwnersDraft = new Run(
            UUID.fromString("60000000-0000-0000-0000-000000000007"),
            PROJECT_ID, "another-owner",
            "pushquality://projects/" + PROJECT_ID
                + "/runs/60000000-0000-0000-0000-000000000007/source",
            "b".repeat(64), readyPreflight(), null, null,
            RunStatus.UPLOADED, 0, 1, 0, null, null, 0,
            NOW.minusSeconds(10), NOW.minusSeconds(10), null,
            NOW.minusSeconds(10), null, null, null, null, RunType.INITIAL,
            0, null, null, "previous.csv"
        );
        when(repository.findById(otherOwnersDraft.id()))
            .thenReturn(Mono.just(otherOwnersDraft));
        when(repository.findById(staleDraft.id())).thenReturn(Mono.just(staleDraft));

        StepVerifier.create(uploads.replaceSource(
                otherOwnersDraft.id(),
                otherOwnersDraft.etag(),
                csvFile()
            ))
            .expectErrorSatisfies(error -> assertThat(error)
                .isInstanceOf(com.svedentsov.qa.shared.exception.NotFoundException.class))
            .verify();

        StepVerifier.create(uploads.replaceSource(
                staleDraft.id(),
                "\"push-draft-99\"",
                csvFile()
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).kind())
                    .isEqualTo(FailureKind.PRECONDITION_FAILED);
            })
            .verify();

        verify(csvParser, never()).preflight(any());
        verify(repository, never()).replaceDraftSource(any());
    }

    @Test
    void trustedWorkerUploadPersistsItsActorWithoutRequestAuthorization()
        throws Exception {
        PushUploadSource file = csvFile();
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

        Run result = uploads.uploadForTrustedWorker(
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
        PushEvaluationUploadService instrumented =
            new PushEvaluationUploadService(
                authorizer,
                new PlatformPushExecutionIdentityAdapter(),
                artifactStore,
                csvParser,
                uploadNormalizer,
                repository,
                audit,
                auditReceipts,
                Clock.fixed(NOW, ZoneOffset.UTC),
                operational,
                PushQualityPortTestDoubles.telemetry()
            );
        PushUploadSource invalid = new PushUploadSource(
            "pushes.txt", Flux.empty()
        );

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
        PushUploadSource file = csvFile();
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

        Run result = uploads.upload(PROJECT_ID, source(file)).block();

        assertThat(result).isEqualTo(attempted.get());
        verify(repository).findById(result.id());
        verify(artifactStore, never()).deleteSource(any(), any());
    }

    @Test
    void uploadRolledBackDraftDeletesSourceAfterConfirmedMissingReconciliation()
        throws Exception {
        PushUploadSource file = csvFile();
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

        StepVerifier.create(uploads.upload(PROJECT_ID, source(file)))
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
        PushUploadSource file = csvFile();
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

        StepVerifier.create(uploads.upload(PROJECT_ID, source(file)))
            .expectError(IllegalArgumentException.class)
            .verify();
        verify(artifactStore).deleteSource(any(), any());
        verify(repository, never()).insertDraft(any(), anyLong());
        verify(audit, never()).preflightFailed(any());
    }

    @Test
    void fatalContractPreflightFailureIsAuditedWithoutLeakingParserCause() {
        PushUploadSource file = csvFile();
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

        StepVerifier.create(uploads.upload(PROJECT_ID, source(file)))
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
        PushUploadSource file = csvFile();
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

        StepVerifier.create(uploads.upload(PROJECT_ID, source(file)))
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
        selectCurrentPublication(profile);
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
                null,
                null,
                RunType.INITIAL,
                1,
                commit.configFingerprint(),
                commit.idempotencyKeyHash(),
                draft.sourceFilename()
            ));
        });

        Run started = starts.startWithConfigurableProfile(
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
        @SuppressWarnings("unchecked")
        Map<String, Object> semanticVersions = (Map<String, Object>) commit
            .inputSnapshot().get("semanticVersions");
        assertThat(semanticVersions)
            .containsEntry("promptVersion", null)
            .containsEntry("rubricVersion", null)
            .containsEntry("modelCapabilityProfileVersion", null)
            .containsEntry("modelFingerprint", null);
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
        var stored = storedPublication(profile);
        selectCurrentPublication(profile);
        ProfileRuntimeSnapshot runtime = managedRuntime(profile);
        PushProfileRuntimeSnapshotResolver runtimeResolver = mock(
            PushProfileRuntimeSnapshotResolver.class
        );
        when(runtimeResolver.resolveConfigurable(
            eq(PROJECT_ID),
            eq(stored),
            any(SemanticVersionSnapshot.class),
            any(Instant.class)
        )).thenReturn(Mono.just(runtime));
        PushEvaluationStartService managedService =
            new PushEvaluationStartService(
                authorizer,
                new PlatformPushExecutionIdentityAdapter(),
                repository,
                new ObjectMapper().findAndRegisterModules(),
                Clock.fixed(NOW, ZoneOffset.UTC),
                PushQualityPortTestDoubles.telemetry(),
                unboundReferenceSnapshots(),
                runtimeResolver,
                evaluatorRuntimeProfiles,
                evaluatorDefaults
            );
        when(repository.findById(draft.id())).thenReturn(Mono.just(draft));
        when(repository.start(any())).thenReturn(Mono.just(draft));

        managedService.startWithConfigurableProfile(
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
        verify(runtimeResolver).resolveConfigurable(
            PROJECT_ID,
            stored,
            PushProfileSemanticVersionPins.baseline(),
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
        var stored = storedPublication(profile);
        selectCurrentPublication(profile);
        ProfileRuntimeSnapshot runtime = managedRuntime(profile);
        PushProfileRuntimeSnapshotResolver runtimeResolver = mock(
            PushProfileRuntimeSnapshotResolver.class
        );
        when(runtimeResolver.resolveConfigurable(
            eq(PROJECT_ID),
            eq(stored),
            any(SemanticVersionSnapshot.class),
            any(Instant.class)
        )).thenReturn(Mono.just(runtime));
        PushEvaluationStartService configurableService =
            new PushEvaluationStartService(
                authorizer,
                new PlatformPushExecutionIdentityAdapter(),
                repository,
                new ObjectMapper().findAndRegisterModules(),
                Clock.fixed(NOW, ZoneOffset.UTC),
                PushQualityPortTestDoubles.telemetry(),
                unboundReferenceSnapshots(),
                runtimeResolver,
                evaluatorRuntimeProfiles,
                evaluatorDefaults
            );
        when(repository.findById(draft.id())).thenReturn(Mono.just(draft));
        when(repository.start(any())).thenReturn(Mono.just(draft));

        configurableService.startWithConfigurableProfile(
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
        var stored = storedPublication(profile);
        selectCurrentPublication(profile);
        Clock advancingClock = mock(Clock.class);
        when(advancingClock.instant()).thenReturn(
            NOW,
            NOW.plusSeconds(1)
        );
        PushProfileRuntimeSnapshotResolver runtimeResolver = mock(
            PushProfileRuntimeSnapshotResolver.class
        );
        when(runtimeResolver.resolveConfigurable(
            eq(PROJECT_ID),
            eq(stored),
            eq(PushProfileSemanticVersionPins.baseline()),
            any(Instant.class)
        )).thenAnswer(invocation -> Mono.just(managedRuntime(
            profile,
            invocation.getArgument(3)
        )));
        PushEvaluationStartService configurableService =
            new PushEvaluationStartService(
                authorizer,
                new PlatformPushExecutionIdentityAdapter(),
                repository,
                new ObjectMapper().findAndRegisterModules(),
                advancingClock,
                PushQualityPortTestDoubles.telemetry(),
                unboundReferenceSnapshots(),
                runtimeResolver,
                evaluatorRuntimeProfiles,
                evaluatorDefaults
            );
        when(repository.findById(draft.id())).thenReturn(Mono.just(draft));
        when(repository.start(any())).thenReturn(Mono.just(draft));

        configurableService.startWithConfigurableProfile(
            draft.id(),
            draft.etag(),
            "same-retry-key",
            startRequest()
        ).block();
        configurableService.startWithConfigurableProfile(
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
        selectCurrentPublication(profile);
        when(repository.findById(firstDraft.id()))
            .thenReturn(Mono.just(firstDraft));
        when(repository.findById(secondDraft.id()))
            .thenReturn(Mono.just(secondDraft));
        when(repository.findById(changedConfigDraft.id()))
            .thenReturn(Mono.just(changedConfigDraft));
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

        starts.startWithConfigurableProfile(
            firstDraft.id(),
            firstDraft.etag(),
            "configuration-key-1",
            startRequest()
        ).block();
        starts.startWithConfigurableProfile(
            secondDraft.id(),
            secondDraft.etag(),
            "configuration-key-2",
            startRequest()
        ).block();
        starts.startWithConfigurableProfile(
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
        PushEvaluationStartService configurableService =
            new PushEvaluationStartService(
                authorizer,
                new PlatformPushExecutionIdentityAdapter(),
                repository,
                new ObjectMapper().findAndRegisterModules(),
                Clock.fixed(NOW, ZoneOffset.UTC),
                PushQualityPortTestDoubles.telemetry(),
                unboundReferenceSnapshots(),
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
        )).thenReturn(Mono.just(observedManagedRuntime(profile)));
        when(repository.start(any())).thenReturn(Mono.just(draft));

        StepVerifier.create(configurableService.startWithConfigurableProfile(
                draft.id(),
                draft.etag(),
                "configurable-runtime-key",
                startRequest()
            ))
            .expectNext(draft)
            .verifyComplete();

        ArgumentCaptor<StartCommit> commit = ArgumentCaptor.forClass(
            StartCommit.class
        );
        verify(repository).start(commit.capture());
        @SuppressWarnings("unchecked")
        Map<String, Object> versions = (Map<String, Object>) commit.getValue()
            .inputSnapshot().get("semanticVersions");
        assertThat(versions).containsEntry(
            "modelCapabilityProfileVersion",
            PushProfileSemanticVersionPins.PROFILE_VERSION
        );
        assertThat(versions.get("modelFingerprint").toString())
            .matches("[0-9a-f]{64}")
            .isNotEqualTo("2".repeat(64));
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

        StepVerifier.create(starts.startWithTrustedPublicationForWorker(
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

        Map<String, Object> stable = PushEvaluationSnapshotSupport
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
            publication,
            Map.of()
        );
    }

    private static PushReferenceSnapshotPort unboundReferenceSnapshots() {
        PushReferenceSnapshotPort references = mock(
            PushReferenceSnapshotPort.class
        );
        when(references.find(any(), any())).thenReturn(Mono.empty());
        return references;
    }

    private static ProfileRuntimeSnapshot observedManagedRuntime(
        PublishedProfile profile
    ) {
        ProfileRuntimeSnapshot legacy = managedRuntime(profile);
        var publication = legacy.evaluatorPublication();
        var binding = publication.bindings().getFirst();
        var settings = new PushEvaluatorLlmSettingsResolver.ResolvedSettings(
            PushEvaluatorLlmSettingsResolver.VERSION,
            profile.projectId(),
            binding.evaluatorCode(),
            PushEvaluatorLlmSettingsResolver.Source.EVALUATOR_OVERRIDE,
            4,
            9,
            new PushEvaluatorLlmSettingsPort.Values(
                com.svedentsov.qa.pushquality.domain.PushLlmProvider.OLLAMA,
                "custom:14b",
                new java.math.BigDecimal("0.45")
            ),
            "8".repeat(64)
        );
        var manifest = PushSemanticResolvedInferenceManifest.resolve(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            new com.svedentsov.qa.pushquality.domain
                .PushEvaluatorPromptContracts.ModelConfiguration(
                java.math.BigDecimal.ZERO,
                4_096
            ),
            settings,
            new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
                "0.18.3",
                "custom:14b",
                "sha256:" + "7".repeat(64),
                "custom",
                "14B",
                "Q4_K_M",
                65_536,
                java.util.Set.of("completion")
            )
        );
        String coordinate = "evaluator-version:"
            + binding.evaluatorVersionId() + ":"
            + binding.evaluatorVersion();
        return new ProfileRuntimeSnapshot(
            "push-profile-run-lineage-v2",
            legacy.profileId(),
            legacy.profileFamilyId(),
            legacy.profileVersion(),
            legacy.profileSchemaVersion(),
            legacy.profileConfigFingerprint(),
            legacy.requestedAiMode(),
            legacy.effectiveAiMode(),
            legacy.capturedAt(),
            legacy.scorePolicy(),
            publication,
            Map.of(coordinate, manifest)
        );
    }

    @Test
    void invalidEtagOrMappingDoesNotCreateApprovalOrQueueCommit() {
        Run draft = draft();
        when(repository.findById(draft.id())).thenReturn(Mono.just(draft));

        StepVerifier.create(starts.startWithConfigurableProfile(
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
        verify(evaluatorDefaults, never()).current(any());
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
            null,
            null,
            RunType.INITIAL,
            1,
            null,
            null,
            draft.sourceFilename()
        );
        when(repository.findById(draft.id())).thenReturn(Mono.just(expired));

        StepVerifier.create(starts.startWithConfigurableProfile(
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

        verify(evaluatorDefaults, never()).current(any());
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
            eq(PROFILE_ID),
            eq(3),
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
                commit.idempotencyKeyHash(),
                parent.sourceFilename()
            ));
        });

        Run child = rescores.rescore(
            parent.id(),
            PROFILE_ID,
            3,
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
        assertThat(captor.getValue().profileId()).isEqualTo(PROFILE_ID);
        assertThat(captor.getValue().profileVersion()).isEqualTo(3);
        assertThat(captor.getValue().inputSnapshot())
            .containsEntry("evaluationProfileVersion", 3);
        assertThat(captor.getValue().inputSnapshotHash())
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
            terminal.idempotencyKeyHash(),
            terminal.sourceFilename()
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
            eq(PROFILE_ID),
            eq(3),
            anyString()
        )).thenReturn(Mono.just(replay));

        StepVerifier.create(rescores.rescore(
                unavailableParent.id(),
                PROFILE_ID,
                3,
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
            eq(PROFILE_ID),
            eq(3),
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

        StepVerifier.create(rescores.rescore(
                parent.id(),
                PROFILE_ID,
                3,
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
            eq(PROFILE_ID),
            eq(3),
            anyString()
        )).thenReturn(Mono.empty());

        StepVerifier.create(rescores.rescore(
                parent.id(),
                PROFILE_ID,
                3,
                "rescore-key"
            ))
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

    private static PushUploadSource csvFile() {
        return new PushUploadSource(
            "pushes.csv",
            Flux.just(
                DefaultDataBufferFactory.sharedInstance.wrap(csvBytes())
            )
        );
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

    private static byte[] syntheticCsvBytes() {
        String rowId = UUID.randomUUID().toString();
        String row = String.join(",", List.of(rowId, rowId, rowId, rowId, rowId));
        return ("id,insight_title,insight_description,push_title,push_text\n"
            + row + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private static String sha256(byte[] bytes) {
        try {
            return java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            );
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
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
            null,
            null,
            RunType.INITIAL,
            0,
            null,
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
            "c".repeat(64),
            draft.sourceFilename()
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
            idempotencyKeyHash,
            parent.sourceFilename()
        );
    }

    private static Map<String, Object> rescoreInputSnapshot() {
        return Map.of(
            "schemaVersion", "push-input-snapshot-v5",
            "runId", draft().id().toString(),
            "projectId", PROJECT_ID.toString(),
            "sourceSha256", draft().sourceSha256(),
            "inputSchema", InputSchemaSnapshot.v2(),
            "profileRuntime", managedRuntime(publishedProfile(3)),
            "profileRuntimeCommand", Map.of(),
            "semanticVersions", Map.of(
                "promptVersion", "prompt-v1",
                "rubricVersion", "rubric-v1",
                "modelCapabilityProfileVersion", "model-v1",
                "modelFingerprint", "model-fingerprint"
            )
        );
    }

    private static StartRequest startRequest() {
        return new StartRequest(
            PROFILE_ID,
            null
        );
    }

    private static PushUploadSource source(PushUploadSource source) {
        return source;
    }
}
