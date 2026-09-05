package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .BatchDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ClaimedExport;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportJob;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportStatus;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushExportProcessorTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "72000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "72000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW = Instant.parse("2026-07-28T09:00:00Z");

    private ExportRepository repository;
    private PushExportSnapshotService snapshots;
    private PushExportReportService reports;
    private PushExportCsvWriter csvWriter;
    private PushArtifactStorePort artifacts;
    private PushExportProcessor processor;

    @BeforeEach
    void setUp() {
        repository = mock(ExportRepository.class);
        snapshots = mock(PushExportSnapshotService.class);
        reports = mock(PushExportReportService.class);
        csvWriter = mock(PushExportCsvWriter.class);
        artifacts = mock(PushArtifactStorePort.class);
        processor = new PushExportProcessor(
                repository,
                snapshots,
                reports,
                csvWriter,
                artifacts,
                Clock.fixed(NOW, ZoneOffset.UTC),
                Duration.ofMinutes(5)
        );
    }

    @Test
    void reclaimDeletesAbandonedLeaseArtifactBeforeWritingNewOne() {
        UUID abandonedId = UUID.randomUUID();
        ClaimedExport claimed = claimed(abandonedId);
        ExportRunContext context = policyContext();
        ExportSnapshot snapshot = snapshot(context);
        StoredArtifact stored = stored(claimed.leaseToken());
        when(artifacts.deleteExport(PROJECT_ID, RUN_ID, abandonedId))
                .thenReturn(Mono.empty());
        when(repository.findCompletedRun(RUN_ID)).thenReturn(Mono.just(context));
        when(repository.loadSelections(claimed.job().id()))
                .thenReturn(Mono.just(List.of()));
        when(snapshots.load(context, List.of())).thenReturn(Mono.just(snapshot));
        when(reports.fingerprint(ExportType.CORRECTED_CSV, snapshot))
                .thenReturn(Mono.just("f".repeat(64)));
        when(artifacts.writeExportReactive(
                eq(PROJECT_ID),
                eq(RUN_ID),
                eq(claimed.leaseToken()),
                any()
        )).thenReturn(Mono.just(stored));
        when(repository.complete(
                eq(claimed),
                eq(stored),
                eq("f".repeat(64)),
                eq(1),
                any(),
                eq(NOW),
                eq(NOW.plus(Duration.ofMinutes(5)))
        )).thenReturn(Mono.just(true));

        assertThat(processor.process(claimed).block()).isTrue();

        InOrder order = inOrder(artifacts);
        order.verify(artifacts).deleteExport(
                PROJECT_ID,
                RUN_ID,
                abandonedId
        );
        order.verify(artifacts).writeExportReactive(
                eq(PROJECT_ID),
                eq(RUN_ID),
                eq(claimed.leaseToken()),
                any()
        );
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> metadata =
            ArgumentCaptor.forClass(Map.class);
        verify(repository).complete(
            eq(claimed),
            eq(stored),
            eq("f".repeat(64)),
            eq(1),
            metadata.capture(),
            eq(NOW),
            eq(NOW.plus(Duration.ofMinutes(5)))
        );
        assertThat(metadata.getValue())
            .containsEntry(
                "decisionPolicyVersion",
                "push-score-decision-policy-v1"
            )
            .containsEntry(
                "decisionPolicySnapshotVersion",
                "push-score-decision-policy-snapshot-v1"
            )
            .containsKey("batchDecisionPolicyOutcome");
    }

    @Test
    void uncertainCompleteKeepsArtifactWhenDatabaseActuallyCommitted() {
        ClaimedExport claimed = claimed(null);
        ExportRunContext context = context("AVAILABLE");
        ExportSnapshot snapshot = snapshot(context);
        StoredArtifact stored = stored(claimed.leaseToken());
        ExportJob completed = completed(claimed.job(), stored);
        when(repository.findCompletedRun(RUN_ID)).thenReturn(Mono.just(context));
        when(repository.loadSelections(claimed.job().id()))
                .thenReturn(Mono.just(List.of()));
        when(snapshots.load(context, List.of())).thenReturn(Mono.just(snapshot));
        when(reports.fingerprint(ExportType.CORRECTED_CSV, snapshot))
                .thenReturn(Mono.just("f".repeat(64)));
        when(artifacts.writeExportReactive(
                eq(PROJECT_ID),
                eq(RUN_ID),
                eq(claimed.leaseToken()),
                any()
        )).thenReturn(Mono.just(stored));
        when(repository.complete(
                eq(claimed),
                eq(stored),
                any(),
                any(Integer.class),
                any(),
                any(),
                any()
        )).thenReturn(Mono.error(new IllegalStateException("connection lost")));
        when(repository.findById(claimed.job().id()))
                .thenReturn(Mono.just(completed));

        assertThat(processor.process(claimed).block()).isTrue();
        verify(artifacts, never()).deleteExport(
                PROJECT_ID,
                RUN_ID,
                claimed.leaseToken()
        );
    }

    @Test
    void expiredSourceIsAStableNonRetryableFailure() {
        ClaimedExport claimed = claimed(null);
        when(repository.findCompletedRun(RUN_ID)).thenReturn(
                Mono.just(context("EXPIRED"))
        );

        StepVerifier.create(processor.process(claimed))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(PushExportFailure.class);
                    PushExportFailure failure = (PushExportFailure) error;
                    assertThat(failure.failureCode()).isEqualTo(
                            "SOURCE_EXPIRED"
                    );
                    assertThat(failure.retryable()).isFalse();
                })
                .verify();
        verify(artifacts, never()).writeExportReactive(
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    void expireDueLeavesDurableRetentionToSharedWorkflowAndCleansOnlySpool() {
        int limit = 7;
        when(artifacts.deleteExpiredEphemeralExports(
                NOW.minus(Duration.ofMinutes(5)),
                limit
        )).thenReturn(Mono.just(3));

        assertThat(processor.expireDue(limit).block()).isEqualTo(3);
        verifyNoInteractions(repository);
        verify(artifacts).deleteExpiredEphemeralExports(
                NOW.minus(Duration.ofMinutes(5)),
                limit
        );
    }

    @Test
    void expireDueRejectsInvalidLimitBeforeTouchingPersistenceOrArtifacts() {
        StepVerifier.create(processor.expireDue(0))
                .expectErrorMessage(
                        "Export cleanup limit must be within [1, 500]"
                )
                .verify();
        StepVerifier.create(processor.expireDue(501))
                .expectErrorMessage(
                        "Export cleanup limit must be within [1, 500]"
                )
                .verify();

        verifyNoInteractions(repository, artifacts);
    }

    private static ClaimedExport claimed(UUID abandonedId) {
        UUID exportId = UUID.randomUUID();
        UUID leaseToken = UUID.randomUUID();
        ExportJob job = new ExportJob(
                exportId,
                PROJECT_ID,
                RUN_ID,
                "owner-1",
                ExportType.CORRECTED_CSV,
                ExportStatus.RUNNING,
                selectionFingerprint(),
                null,
                null,
                null,
                0,
                0,
                "a".repeat(64),
                "b".repeat(64),
                null,
                Map.of(),
                1,
                "worker-1",
                leaseToken,
                NOW.plusSeconds(60),
                NOW.minusSeconds(10),
                null,
                null
        );
        return new ClaimedExport(
                job,
                "worker-1",
                leaseToken,
                abandonedId
        );
    }

    private static ExportRunContext context(String sourceState) {
        return new ExportRunContext(
                PROJECT_ID,
                RUN_ID,
                "c".repeat(64),
                sourceState,
                InputSchemaSnapshot.v2(),
                1,
                1,
                1,
                "d".repeat(64)
        );
    }

    private static ExportRunContext policyContext() {
        String policyDigest = "e".repeat(64);
        return new ExportRunContext(
            PROJECT_ID,
            RUN_ID,
            "c".repeat(64),
            "AVAILABLE",
            InputSchemaSnapshot.v2(),
            1,
            1,
            47,
            "d".repeat(64),
            "push-score-decision-policy-v1",
            policyDigest,
            new BatchDecisionProvenance(
                "push-score-decision-policy-snapshot-v1",
                policyDigest,
                new BigDecimal("0.90"),
                BigDecimal.ZERO,
                Verdict.PASS,
                false,
                false,
                false,
                Verdict.PASS
            )
        );
    }

    private static ExportSnapshot snapshot(ExportRunContext context) {
        return new ExportSnapshot(
                context,
                List.of(),
                selectionFingerprint()
        );
    }

    private static String selectionFingerprint() {
        return com.svedentsov.qa.pushquality.domain.PushReportFingerprint
                .selectionFingerprint(PROJECT_ID, RUN_ID, List.of());
    }

    private static StoredArtifact stored(UUID artifactId) {
        return new StoredArtifact(
                "pushquality://projects/" + PROJECT_ID + "/runs/" + RUN_ID
                        + "/exports/" + artifactId,
                "e".repeat(64),
                100
        );
    }

    private static ExportJob completed(
            ExportJob running,
            StoredArtifact artifact
    ) {
        return new ExportJob(
                running.id(),
                running.projectId(),
                running.runId(),
                running.requestedBy(),
                running.type(),
                ExportStatus.COMPLETED,
                running.selectionFingerprint(),
                "f".repeat(64),
                artifact.locator(),
                artifact.plaintextSha256(),
                artifact.plaintextBytes(),
                1,
                running.downloadTokenHash(),
                running.idempotencyKeyHash(),
                null,
                Map.of(),
                running.attemptCount(),
                null,
                null,
                null,
                running.createdAt(),
                NOW,
                NOW.plusSeconds(300)
        );
    }
}
