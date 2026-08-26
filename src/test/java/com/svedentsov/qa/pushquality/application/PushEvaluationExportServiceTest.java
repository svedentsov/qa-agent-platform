package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluationExportService.CreatedExport;
import com.svedentsov.qa.pushquality.application.PushEvaluationExportService.GeneratedExport;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts
        .ReactiveArtifactWriter;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.application.port.artifact
        .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportTokenCodec;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.CorrectedSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportJob;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportStatus;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.RequestIdentity.TrustLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluationExportServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "71000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "71000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW = Instant.parse("2026-07-28T08:00:00Z");

    private ExportRepository repository;
    private PushExportSnapshotService snapshots;
    private PushExportReportService reports;
    private PushExportCsvWriter csvWriter;
    private PushExportSummaryWriter summaryWriter;
    private PushArtifactStorePort artifacts;
    private ExportTokenCodec tokens;
    private PushProjectScopeAuthorizer authorizer;
    private PushQualityAuditPort audit;
    private PushQualityAuditReceiptBoundary auditReceipts;
    private PushEvaluationExportService service;

    @BeforeEach
    void setUp() {
        repository = mock(ExportRepository.class);
        snapshots = mock(PushExportSnapshotService.class);
        reports = mock(PushExportReportService.class);
        csvWriter = mock(PushExportCsvWriter.class);
        summaryWriter = mock(PushExportSummaryWriter.class);
        artifacts = mock(PushArtifactStorePort.class);
        tokens = mock(ExportTokenCodec.class);
        authorizer = mock(PushProjectScopeAuthorizer.class);
        audit = mock(PushQualityAuditPort.class);
        auditReceipts = mock(PushQualityAuditReceiptBoundary.class);
        when(auditReceipts.transactional(
                any(),
                any(),
                any(),
                any()
        )).thenAnswer(invocation -> invocation.getArgument(3));
        when(audit.exportCompleted(any())).thenReturn(Mono.empty());
        when(repository.databaseTime()).thenReturn(Mono.just(NOW));
        when(csvWriter.writeAnnotated(any(), any()))
                .thenReturn(Mono.empty());
        when(csvWriter.writeEvaluatorResults(any(), any()))
                .thenReturn(Mono.empty());
        service = new PushEvaluationExportService(
                repository,
                snapshots,
                reports,
                csvWriter,
                summaryWriter,
                artifacts,
                tokens,
                authorizer,
                audit,
                auditReceipts,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void annotatedWaitsForEncryptedSpoolBeforeEmittingGeneratedExport() {
        ExportSnapshot snapshot = annotatedSnapshot();
        stubAnnotatedRequest(snapshot);
        Sinks.One<StoredArtifact> spoolReady = Sinks.one();
        ArgumentCaptor<UUID> artifactId = ArgumentCaptor.forClass(UUID.class);
        ArgumentCaptor<ReactiveArtifactWriter> artifactWriter =
                ArgumentCaptor.forClass(ReactiveArtifactWriter.class);
        when(artifacts.writeEphemeralExportReactive(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any(UUID.class),
                any(ReactiveArtifactWriter.class)
        )).thenReturn(spoolReady.asMono());

        StepVerifier.create(service.annotated(
                        RUN_ID,
                        DefaultDataBufferFactory.sharedInstance
                ))
                .expectSubscription()
                .then(() -> {
                    verify(artifacts).writeEphemeralExportReactive(
                            eq(PROJECT_ID),
                            eq(RUN_ID),
                            artifactId.capture(),
                            artifactWriter.capture()
                    );
                    assertThat(artifactWriter.getValue()).isNotNull();
                })
                .expectNoEvent(Duration.ofMillis(25))
                .then(() -> assertThat(spoolReady.tryEmitValue(
                        stored(artifactId.getValue())
                )).isEqualTo(Sinks.EmitResult.OK))
                .assertNext(generated -> {
                    assertThat(generated.reportFingerprint())
                            .isEqualTo("f".repeat(64));
                    assertThat(generated.content()).isNotNull();
                })
                .verifyComplete();

        ArgumentCaptor<PushQualityAuditPort.ExportCompleted> auditCommand =
                ArgumentCaptor.forClass(PushQualityAuditPort.ExportCompleted.class);
        verify(audit).exportCompleted(auditCommand.capture());
        assertThat(auditCommand.getValue().projectId()).isEqualTo(PROJECT_ID);
        assertThat(auditCommand.getValue().runId()).isEqualTo(RUN_ID);
        assertThat(auditCommand.getValue().exportId())
                .isEqualTo(artifactId.getValue());
        assertThat(auditCommand.getValue().completionContext())
                .isInstanceOf(PushQualityAuditPort.HumanRequest.class);
        assertThat(auditCommand.getValue().reportFingerprint())
                .isEqualTo("f".repeat(64));
        assertThat(auditCommand.getValue().rowCount()).isEqualTo(1);
        verify(auditReceipts).transactional(
                eq(PushQualityAuditReceiptBoundary.Event.EXPORT_COMPLETED),
                eq(artifactId.getValue()),
                eq(NOW),
                any()
        );
        verify(artifacts, never()).streamEphemeralExport(
                any(),
                any(),
                any(),
                any()
        );
        verify(artifacts, never()).deleteEphemeralExport(
                any(),
                any(),
                any()
        );
    }

    @Test
    void evaluatorResultsUsesDetailedWriterAndDedicatedSchema() {
        ExportRunContext pausedContext = new ExportRunContext(
                PROJECT_ID,
                RUN_ID,
                "a".repeat(64),
                "AVAILABLE",
                InputSchemaSnapshot.v2(),
                0,
                1,
                1,
                "b".repeat(64)
        );
        ExportSnapshot snapshot = new ExportSnapshot(
                pausedContext,
                List.of(),
                "9".repeat(64)
        );
        when(repository.findReportableRun(RUN_ID))
                .thenReturn(Mono.just(snapshot.context()));
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(snapshots.loadReportable(snapshot.context(), null))
                .thenReturn(Mono.just(snapshot));
        when(reports.fingerprint(
                ExportType.EVALUATOR_RESULTS_CSV,
                snapshot
        )).thenReturn(Mono.just("e".repeat(64)));
        AtomicReference<UUID> artifactId = new AtomicReference<>();
        AtomicBoolean writerCompleted = new AtomicBoolean();
        stubSuccessfulSpool(snapshot, artifactId, writerCompleted);

        GeneratedExport generated = service.evaluatorResults(
                RUN_ID,
                null,
                DefaultDataBufferFactory.sharedInstance
        ).block();

        assertThat(generated).isNotNull();
        assertThat(generated.reportFingerprint()).isEqualTo("e".repeat(64));
        assertThat(generated.csvSchemaVersion())
                .isEqualTo("push-evaluator-results-csv-v2");
        assertThat(generated.formulaEscapeVersion())
                .isEqualTo("push-spreadsheet-escape-v1");
        assertThat(generated.filename()).isEqualTo(
                "push-quality-" + RUN_ID + "-evaluator-results.csv"
        );
        assertThat(writerCompleted).isTrue();
        verify(csvWriter).writeEvaluatorResults(eq(snapshot), any());
    }

    @Test
    void annotatedAuditFailureFailsClosedAndDeletesPreparedSpool() {
        ExportSnapshot snapshot = annotatedSnapshot();
        stubAnnotatedRequest(snapshot);
        AtomicReference<UUID> artifactId = new AtomicReference<>();
        AtomicBoolean writerCompleted = new AtomicBoolean();
        stubSuccessfulSpool(snapshot, artifactId, writerCompleted);
        when(artifacts.deleteEphemeralExport(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any(UUID.class)
        )).thenReturn(Mono.empty());
        when(audit.exportCompleted(any()))
                .thenReturn(Mono.error(new IllegalStateException(
                        "canonical audit unavailable"
                )));

        StepVerifier.create(service.annotated(
                        RUN_ID,
                        DefaultDataBufferFactory.sharedInstance
                ))
                .expectErrorMatches(error ->
                        error instanceof IllegalStateException
                                && "canonical audit unavailable".equals(
                                error.getMessage()
                        ))
                .verify();

        assertThat(writerCompleted).isTrue();
        assertThat(artifactId.get()).isNotNull();
        verify(artifacts).deleteEphemeralExport(
                PROJECT_ID,
                RUN_ID,
                artifactId.get()
        );
        verify(artifacts, never()).streamEphemeralExport(
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    void annotatedSnapshotChangeDuringSpoolReturnsConflictAndCleansArtifact()
            throws Exception {
        ExportSnapshot snapshot = annotatedSnapshot();
        stubAnnotatedRequest(snapshot);
        AtomicReference<UUID> artifactId = new AtomicReference<>();
        when(artifacts.writeEphemeralExportReactive(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any(UUID.class),
                any(ReactiveArtifactWriter.class)
        )).thenAnswer(invocation -> {
            UUID capturedId = invocation.getArgument(2);
            ReactiveArtifactWriter writer = invocation.getArgument(3);
            artifactId.set(capturedId);
            return writer.write(OutputStream.nullOutputStream())
                    .thenReturn(stored(capturedId));
        });
        when(artifacts.deleteEphemeralExport(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any(UUID.class)
        )).thenReturn(Mono.empty());
        when(csvWriter.writeAnnotated(
                eq(snapshot),
                any(OutputStream.class)
        )).thenReturn(Mono.error(
                new PushExportSnapshotChangedException()
        ));

        StepVerifier.create(service.annotated(
                        RUN_ID,
                        DefaultDataBufferFactory.sharedInstance
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(
                            PushQualityFailure.class
                    );
                    assertThat(((PushQualityFailure) error)
                            .kind()).isEqualTo(FailureKind.CONFLICT);
                })
                .verify();

        assertThat(artifactId.get()).isNotNull();
        verify(artifacts).deleteEphemeralExport(
                PROJECT_ID,
                RUN_ID,
                artifactId.get()
        );
        verify(artifacts, never()).streamEphemeralExport(
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    void annotatedFailsGoneAndDeletesSpoolWhenSourceExpiresDuringBuild()
            throws Exception {
        ExportSnapshot snapshot = annotatedSnapshot();
        stubAnnotatedRequest(snapshot);
        when(repository.findCompletedRun(RUN_ID)).thenReturn(
                Mono.just(snapshot.context()),
                Mono.just(context("EXPIRED"))
        );
        AtomicReference<UUID> artifactId = new AtomicReference<>();
        AtomicBoolean writerCompleted = new AtomicBoolean();
        stubSuccessfulSpool(snapshot, artifactId, writerCompleted);
        when(artifacts.deleteEphemeralExport(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any(UUID.class)
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.annotated(
                        RUN_ID,
                        DefaultDataBufferFactory.sharedInstance
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(
                            PushQualityFailure.class
                    );
                    assertThat(((PushQualityFailure) error)
                            .kind()).isEqualTo(FailureKind.GONE);
                })
                .verify();

        assertThat(writerCompleted).isTrue();
        verify(artifacts).deleteEphemeralExport(
                PROJECT_ID,
                RUN_ID,
                artifactId.get()
        );
        verify(audit, never()).exportCompleted(any());
    }

    @Test
    void annotatedContentReadsPreparedArtifactAndDeletesItAfterCompletion()
            throws Exception {
        ExportSnapshot snapshot = annotatedSnapshot();
        stubAnnotatedRequest(snapshot);
        AtomicReference<UUID> artifactId = new AtomicReference<>();
        AtomicBoolean writerCompleted = new AtomicBoolean();
        stubSuccessfulSpool(snapshot, artifactId, writerCompleted);
        DataBufferFactory buffers = DefaultDataBufferFactory.sharedInstance;
        when(artifacts.streamEphemeralExport(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any(UUID.class),
                eq(buffers)
        )).thenAnswer(ignored -> Flux.just(
                buffers.wrap("prepared-csv".getBytes(StandardCharsets.UTF_8))
        ));
        when(artifacts.deleteEphemeralExport(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any(UUID.class)
        )).thenReturn(Mono.empty());

        GeneratedExport generated = service.annotated(RUN_ID, buffers).block();

        assertThat(generated).isNotNull();
        assertThat(writerCompleted).isTrue();
        verify(artifacts, never()).deleteEphemeralExport(
                any(),
                any(),
                any()
        );

        StepVerifier.create(generated.content())
                .assertNext(buffer -> assertBufferAndRelease(
                        buffer,
                        "prepared-csv"
                ))
                .verifyComplete();

        verify(artifacts).streamEphemeralExport(
                PROJECT_ID,
                RUN_ID,
                artifactId.get(),
                buffers
        );
        verify(artifacts, timeout(1_000)).deleteEphemeralExport(
                PROJECT_ID,
                RUN_ID,
                artifactId.get()
        );
    }

    @Test
    void annotatedContentDeletesPreparedArtifactAfterCancellation()
            throws Exception {
        ExportSnapshot snapshot = annotatedSnapshot();
        stubAnnotatedRequest(snapshot);
        AtomicReference<UUID> artifactId = new AtomicReference<>();
        AtomicBoolean writerCompleted = new AtomicBoolean();
        stubSuccessfulSpool(snapshot, artifactId, writerCompleted);
        DataBufferFactory buffers = DefaultDataBufferFactory.sharedInstance;
        when(artifacts.streamEphemeralExport(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any(UUID.class),
                eq(buffers)
        )).thenReturn(Flux.never());
        when(artifacts.deleteEphemeralExport(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any(UUID.class)
        )).thenReturn(Mono.empty());

        GeneratedExport generated = service.annotated(RUN_ID, buffers).block();

        assertThat(generated).isNotNull();
        assertThat(writerCompleted).isTrue();
        verify(artifacts, never()).deleteEphemeralExport(
                any(),
                any(),
                any()
        );

        StepVerifier.create(generated.content())
                .expectSubscription()
                .thenCancel()
                .verify();

        verify(artifacts).streamEphemeralExport(
                PROJECT_ID,
                RUN_ID,
                artifactId.get(),
                buffers
        );
        verify(artifacts, timeout(1_000)).deleteEphemeralExport(
                PROJECT_ID,
                RUN_ID,
                artifactId.get()
        );
    }

    @Test
    void correctedJobFreezesExplicitSelectionAndReturnsDeterministicToken() {
        ExportRunContext context = context();
        ExportSelection requested = new ExportSelection(
                UUID.randomUUID(),
                UUID.randomUUID()
        );
        CorrectedSelection validated = corrected(requested);
        when(repository.findCompletedRun(RUN_ID)).thenReturn(Mono.just(context));
        when(repository.findByIdempotency(
                eq(PROJECT_ID),
                eq("owner-id"),
                any()
        )).thenReturn(Mono.empty());
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
                identity()
        ));
        when(repository.validateCorrectedSelections(
                context,
                List.of(requested)
        )).thenReturn(Mono.just(List.of(validated)));
        when(tokens.token(eq(PROJECT_ID), eq("owner-id"), any()))
                .thenReturn("raw-download-token-with-sufficient-length");
        when(tokens.hash("raw-download-token-with-sufficient-length"))
                .thenReturn("d".repeat(64));
        when(repository.createOrReplay(
                any(),
                eq(List.of(validated)),
                eq(5L)
        ))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        CreatedExport created = service.createCorrected(
                RUN_ID,
                "push-op-v1:corrected-export:g5:"
                        + "71000000-0000-0000-0000-000000000005",
                List.of(requested)
        ).block();

        assertThat(created).isNotNull();
        assertThat(created.downloadToken())
                .isEqualTo("raw-download-token-with-sufficient-length");
        assertThat(created.job().status()).isEqualTo(ExportStatus.QUEUED);
        assertThat(created.job().type()).isEqualTo(ExportType.CORRECTED_CSV);
        assertThat(created.job().runId()).isEqualTo(RUN_ID);
        assertThat(created.job().requestedBy()).isEqualTo("owner-id");
        assertThat(created.job().downloadTokenHash()).isEqualTo("d".repeat(64));
        assertThat(created.job().idempotencyKeyHash()).matches("[0-9a-f]{64}");
        assertThat(created.job().selectionFingerprint()).matches("[0-9a-f]{64}");

        ArgumentCaptor<ExportJob> draft = ArgumentCaptor.forClass(
                ExportJob.class
        );
        verify(repository).createOrReplay(
                draft.capture(),
                eq(List.of(validated)),
                eq(5L)
        );
        assertThat(draft.getValue().reportFingerprint()).isNull();
        assertThat(draft.getValue().createdAt()).isEqualTo(NOW);
    }

    @Test
    void downloadFailsGoneAtExpiryEvenWhenJobWasNotReconciledYet() {
        UUID exportId = UUID.randomUUID();
        ExportJob expired = expiredJob(
                exportId,
                NOW.minusSeconds(1)
        );
        when(repository.findById(exportId)).thenReturn(Mono.just(expired));
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
                identity()
        ));

        StepVerifier.create(service.download(
                        RUN_ID,
                        exportId,
                        "raw-download-token-with-sufficient-length",
                        DefaultDataBufferFactory.sharedInstance
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(
                            PushQualityFailure.class
                    );
                    assertThat(((PushQualityFailure) error)
                            .kind()).isEqualTo(FailureKind.GONE);
                })
                .verify();
    }

    @Test
    void idempotentReplayRejectsGoneAfterSourceExpiry() {
        ExportSelection requested = new ExportSelection(
                UUID.randomUUID(),
                UUID.randomUUID()
        );
        ExportRunContext expiredContext = context("EXPIRED");
        when(repository.findCompletedRun(RUN_ID)).thenReturn(
                Mono.just(expiredContext)
        );
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
                identity()
        ));
        StepVerifier.create(service.createCorrected(
                        RUN_ID,
                        "same-client-key",
                        List.of(requested)
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(
                            PushQualityFailure.class
                    );
                    assertThat(((PushQualityFailure) error)
                            .kind()).isEqualTo(FailureKind.GONE);
                })
                .verify();

        verify(repository, never()).findByIdempotency(any(), any(), any());
        verify(repository, never()).validateCorrectedSelections(any(), any());
        verify(repository, never()).createOrReplay(any(), any());
    }

    @Test
    void downloadRejectsWrongTokenWithoutOpeningArtifact() {
        UUID exportId = UUID.randomUUID();
        ExportJob completed = completedJob(
                exportId,
                NOW.plusSeconds(60)
        );
        when(repository.findById(exportId)).thenReturn(Mono.just(completed));
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
                identity()
        ));
        when(tokens.hash("wrong-download-token-with-sufficient-length"))
                .thenReturn("e".repeat(64));

        StepVerifier.create(service.download(
                        RUN_ID,
                        exportId,
                        "wrong-download-token-with-sufficient-length",
                        DefaultDataBufferFactory.sharedInstance
                ))
                .expectError()
                .verify();
        org.mockito.Mockito.verifyNoInteractions(artifacts);
    }

    private static ExportRunContext context() {
        return context("AVAILABLE");
    }

    private void stubAnnotatedRequest(ExportSnapshot snapshot) {
        when(repository.findCompletedRun(RUN_ID))
                .thenReturn(Mono.just(snapshot.context()));
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(snapshots.load(snapshot.context(), List.of()))
                .thenReturn(Mono.just(snapshot));
        when(reports.fingerprint(ExportType.ANNOTATED_CSV, snapshot))
                .thenReturn(Mono.just("f".repeat(64)));
    }

    private void stubSuccessfulSpool(
            ExportSnapshot snapshot,
            AtomicReference<UUID> artifactId,
            AtomicBoolean writerCompleted
    ) {
        when(artifacts.writeEphemeralExportReactive(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any(UUID.class),
                any(ReactiveArtifactWriter.class)
        )).thenAnswer(invocation -> {
            UUID capturedId = invocation.getArgument(2);
            ReactiveArtifactWriter writer = invocation.getArgument(3);
            artifactId.set(capturedId);
            return writer.write(OutputStream.nullOutputStream())
                    .doOnSuccess(ignored -> writerCompleted.set(true))
                    .thenReturn(stored(capturedId));
        });
    }

    private static ExportSnapshot annotatedSnapshot() {
        return new ExportSnapshot(
                context(),
                List.of(),
                "9".repeat(64)
        );
    }

    private static StoredArtifact stored(UUID artifactId) {
        return new StoredArtifact(
                "pushquality://projects/" + PROJECT_ID + "/runs/" + RUN_ID
                        + "/exports/" + artifactId,
                "8".repeat(64),
                12
        );
    }

    private static void assertBufferAndRelease(
            DataBuffer buffer,
            String expected
    ) {
        byte[] bytes = new byte[buffer.readableByteCount()];
        buffer.read(bytes);
        try {
            assertThat(new String(bytes, StandardCharsets.UTF_8))
                    .isEqualTo(expected);
        } finally {
            DataBufferUtils.release(buffer);
        }
    }

    private static ExportRunContext context(String sourceState) {
        return new ExportRunContext(
                PROJECT_ID,
                RUN_ID,
                "a".repeat(64),
                sourceState,
                InputSchemaSnapshot.v2(),
                1,
                1,
                1,
                "b".repeat(64)
        );
    }

    private static CorrectedSelection corrected(ExportSelection requested) {
        return new CorrectedSelection(
                requested.rowId(),
                UUID.randomUUID(),
                requested.rowEvaluationId(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                "c".repeat(64),
                "PASS",
                BigDecimal.valueOf(90),
                "LOW",
                List.of(),
                1,
                "rules-v1",
                null,
                null
        );
    }

    private static ExportJob completedJob(
            UUID exportId,
            Instant expiresAt
    ) {
        return completedJob(exportId, expiresAt, "c".repeat(64));
    }

    private static ExportJob completedJob(
            UUID exportId,
            Instant expiresAt,
            String selectionFingerprint
    ) {
        UUID artifactId = UUID.randomUUID();
        return new ExportJob(
                exportId,
                PROJECT_ID,
                RUN_ID,
                "owner-id",
                ExportType.CORRECTED_CSV,
                ExportStatus.COMPLETED,
                selectionFingerprint,
                "d".repeat(64),
                "pushquality://projects/" + PROJECT_ID + "/runs/" + RUN_ID
                        + "/exports/" + artifactId,
                "e".repeat(64),
                100,
                1,
                "f".repeat(64),
                "1".repeat(64),
                null,
                Map.of(),
                1,
                null,
                null,
                null,
                NOW.minusSeconds(120),
                NOW.minusSeconds(60),
                expiresAt
        );
    }

    private static ExportJob expiredJob(
            UUID exportId,
            Instant expiresAt
    ) {
        ExportJob completed = completedJob(exportId, expiresAt);
        return new ExportJob(
                completed.id(),
                completed.projectId(),
                completed.runId(),
                completed.requestedBy(),
                completed.type(),
                ExportStatus.EXPIRED,
                completed.selectionFingerprint(),
                completed.reportFingerprint(),
                completed.artifactLocator(),
                completed.artifactSha256(),
                completed.artifactBytes(),
                completed.rowCount(),
                completed.downloadTokenHash(),
                completed.idempotencyKeyHash(),
                completed.failureCode(),
                completed.manifestMetadata(),
                completed.attemptCount(),
                completed.leaseOwner(),
                completed.leaseToken(),
                completed.leaseExpiresAt(),
                completed.createdAt(),
                completed.completedAt(),
                completed.expiresAt()
        );
    }

    private static RequestIdentity identity() {
        return new RequestIdentity(
                "owner",
                "owner-id",
                List.of(),
                List.of(),
                List.of(PROJECT_ID.toString()),
                List.of(),
                TrustLevel.AUTHENTICATED
        );
    }
}
