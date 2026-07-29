package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactCleanupPage;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactOrphanCutoff;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactOrphanCursor;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactRunCoordinate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.DatabaseCleanupConfirmation;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceArtifactCandidate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceArtifactKind;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StagedLeaseArtifactCandidate;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StagedLeaseCoordinate;
import com.svedentsov.qa.pushquality.application.PushRetentionPort.OrphanScanClaim;
import com.svedentsov.qa.pushquality.application.PushSemanticArtifactLifecyclePort
        .ArtifactDeleteClaim;
import com.svedentsov.qa.pushquality.application.PushSemanticArtifactLifecyclePort
        .RetentionCleanupTarget;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactKind;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactOrphanCandidate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactPathCoordinate;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.Disposition;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.ExpireDraft;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ClaimedWork;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ResourceCoordinates;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkPhase;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkType;
import com.svedentsov.qa.pushquality.infrastructure.EncryptedFilesystemPushQualityArtifactStore;
import com.svedentsov.qa.pushquality.infrastructure.PushMetricCardinalityGuard;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityOperationalMetrics;
import com.svedentsov.qa.pushquality.infrastructure.PushQualitySafeTelemetry;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityStorageProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushRetentionContracts.POLICY_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushRetentionProcessorTest {

    @TempDir
    Path tempDir;

    private static final Instant NOW =
            Instant.parse("2026-07-28T09:00:00Z");
    private static final UUID PROJECT_ID =
            UUID.fromString("61000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID =
            UUID.fromString("61000000-0000-0000-0000-000000000002");
    private static final UUID WORK_ID =
            UUID.fromString("61000000-0000-0000-0000-000000000003");
    private static final UUID LEASE_TOKEN =
            UUID.fromString("61000000-0000-0000-0000-000000000004");

    private PushRetentionPort retention;
    private PushEvaluationCommandPort commands;
    private PushArtifactStorePort artifacts;
    private PushSemanticArtifactLifecyclePort semanticLifecycle;
    private PushSemanticPrivateArtifactPort semanticArtifacts;
    private PushRetentionProcessor processor;
    private SimpleMeterRegistry meters;

    @BeforeEach
    void setUp() {
        retention = mock(PushRetentionPort.class);
        commands = mock(PushEvaluationCommandPort.class);
        artifacts = mock(PushArtifactStorePort.class);
        semanticLifecycle = mock(PushSemanticArtifactLifecyclePort.class);
        semanticArtifacts = mock(PushSemanticPrivateArtifactPort.class);
        when(semanticLifecycle.claimOrphanScan(
                PushRetentionProcessor.RETENTION_ACTOR,
                Duration.ofMinutes(5)
        )).thenReturn(Mono.empty());
        meters = new SimpleMeterRegistry();
        PushMetricCardinalityGuard guard =
                new PushMetricCardinalityGuard();
        meters.config().meterFilter(guard);
        processor = new PushRetentionProcessor(
                retention,
                commands,
                artifacts,
                semanticLifecycle,
                semanticArtifacts,
                Clock.fixed(NOW, ZoneOffset.UTC),
                new PushQualityOperationalMetrics(
                        meters,
                        guard,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                ),
                PushQualitySafeTelemetry.noop()
        );
    }

    @Test
    void abandonedDraftUsesLifecycleCommandBeforeDeletingArtifacts() {
        ClaimedWork work = work(
                WorkType.DRAFT_SOURCE,
                WorkPhase.DISCOVERED,
                RUN_ID,
                null,
                0
        );
        ResourceCoordinates coordinates = coordinates(
                work,
                "pushquality://projects/" + PROJECT_ID + "/runs/"
                        + RUN_ID + "/source",
                "AVAILABLE",
                "UPLOADED",
                "AVAILABLE"
        );
        when(retention.loadResourceCoordinates(work))
                .thenReturn(Mono.just(coordinates));
        when(commands.expireDraft(any(ExpireDraft.class)))
                .thenReturn(Mono.just(new CommandResult(
                        PROJECT_ID,
                        RUN_ID,
                        CommandType.DRAFT_EXPIRE,
                        RunStatus.CANCELLED,
                        null,
                        null,
                        "DRAFT_EXPIRED",
                        NOW,
                        Disposition.APPLIED
                )));
        when(retention.expireClaimedResource(work, NOW))
                .thenReturn(Mono.just(true));
        when(artifacts.deleteSourceArtifact(
                any(),
                any(),
                any()
        )).thenReturn(Mono.empty());
        when(artifacts.deleteNormalizedArtifactPage(
                any(),
                eq(500),
                any()
        )).thenReturn(Mono.just(new ArtifactCleanupPage(0, true)));
        when(retention.checkpoint(
                work,
                WorkPhase.ARTIFACT_DELETED,
                0,
                NOW,
                Duration.ofMinutes(2)
        )).thenReturn(Mono.just(true));
        when(artifacts.deleteEmptyRunDirectories(any(), any()))
                .thenReturn(Mono.just(true));
        when(retention.finalizeClaimedDeletion(work, NOW))
                .thenReturn(Mono.just(true));

        StepVerifier.create(processor.process(
                        work,
                        500,
                        Duration.ofMinutes(2)
                ))
                .expectNext(true)
                .verifyComplete();

        InOrder order = inOrder(commands, retention, artifacts);
        order.verify(commands).expireDraft(any(ExpireDraft.class));
        order.verify(retention).expireClaimedResource(work, NOW);
        order.verify(artifacts).deleteSourceArtifact(
                any(),
                eq(SourceArtifactKind.COMMITTED_SOURCE),
                any()
        );
        order.verify(artifacts).deleteSourceArtifact(
                any(),
                eq(SourceArtifactKind.UPLOAD_PARTIAL),
                any()
        );
        order.verify(retention).finalizeClaimedDeletion(work, NOW);
        verify(commands).expireDraft(any(ExpireDraft.class));
        assertThat(meters.get(
                        "push_evaluation_abandoned_uploads_total"
                )
                .tag("reason", "DRAFT_EXPIRED")
                .counter()
                .count()).isEqualTo(1);
        assertThat(meters.get("push_evaluation_runs_total")
                .tag("status", "CANCELLED")
                .counter()
                .count()).isEqualTo(1);
    }

    @Test
    void semanticArtifactExpiresBeforePhysicalDeleteAndFinalization() {
        UUID artifactId = UUID.randomUUID();
        ClaimedWork work = work(
                WorkType.SEMANTIC_BATCH_INPUT,
                WorkPhase.DISCOVERED,
                artifactId,
                null,
                0
        );
        SemanticArtifactPathCoordinate coordinate =
                new SemanticArtifactPathCoordinate(
                        PROJECT_ID,
                        RUN_ID,
                        SemanticArtifactKind.BATCH_INPUT,
                        artifactId
                );
        RetentionCleanupTarget target = new RetentionCleanupTarget(
                coordinate,
                NOW
        );
        when(semanticLifecycle.expireClaimed(work))
                .thenReturn(Mono.just(target));
        when(semanticArtifacts.deleteRetained(eq(coordinate), any()))
                .thenReturn(Mono.empty());
        when(retention.checkpoint(
                work,
                WorkPhase.ARTIFACT_DELETED,
                0,
                NOW,
                Duration.ofMinutes(1)
        )).thenReturn(Mono.just(true));
        when(semanticLifecycle.finalizeClaimed(work))
                .thenReturn(Mono.just(true));
        when(retention.complete(work, NOW)).thenReturn(Mono.just(true));

        assertThat(processor.process(
                work,
                50,
                Duration.ofMinutes(1)
        ).block()).isTrue();

        InOrder order = inOrder(
                semanticLifecycle,
                semanticArtifacts,
                retention
        );
        order.verify(semanticLifecycle).expireClaimed(work);
        order.verify(semanticArtifacts).deleteRetained(
                eq(coordinate),
                any()
        );
        order.verify(retention).checkpoint(
                work,
                WorkPhase.ARTIFACT_DELETED,
                0,
                NOW,
                Duration.ofMinutes(1)
        );
        order.verify(semanticLifecycle).finalizeClaimed(work);
        order.verify(retention).complete(work, NOW);
    }

    @Test
    void semanticNamespaceOrphanRequiresDatabaseFenceBeforeDelete() {
        when(retention.claimOrphanScan(
                PushRetentionProcessor.RETENTION_ACTOR,
                Duration.ofMinutes(5)
        )).thenReturn(Mono.empty());
        var scanClaim = new PushSemanticArtifactLifecyclePort.OrphanScanClaim(
                PushRetentionProcessor.RETENTION_ACTOR,
                UUID.randomUUID(),
                NOW.plus(Duration.ofMinutes(5)),
                NOW,
                null
        );
        when(semanticLifecycle.claimOrphanScan(
                PushRetentionProcessor.RETENTION_ACTOR,
                Duration.ofMinutes(5)
        )).thenReturn(Mono.just(scanClaim));
        SemanticArtifactPathCoordinate coordinate =
                new SemanticArtifactPathCoordinate(
                        PROJECT_ID,
                        RUN_ID,
                        SemanticArtifactKind.STAGE_RESULT,
                        UUID.randomUUID()
                );
        SemanticArtifactOrphanCandidate candidate =
                new SemanticArtifactOrphanCandidate(
                        coordinate,
                        NOW.minus(Duration.ofDays(2))
                );
        when(semanticArtifacts.findOrphanCandidates(any()))
                .thenReturn(Mono.just(List.of(candidate)));
        ArtifactDeleteClaim deleteClaim = new ArtifactDeleteClaim(
                coordinate,
                UUID.randomUUID(),
                NOW
        );
        when(semanticLifecycle.fenceOrphan(scanClaim, candidate))
                .thenReturn(Mono.just(deleteClaim));
        when(semanticArtifacts.deleteRetained(eq(coordinate), any()))
                .thenReturn(Mono.empty());
        when(semanticLifecycle.completeDeleteClaim(deleteClaim))
                .thenReturn(Mono.just(true));
        when(semanticLifecycle.checkpointOrphanScan(
                scanClaim,
                candidate.cursor()
        )).thenReturn(Mono.just(true));

        assertThat(processor.scavengeOrphans(
                Duration.ofHours(24),
                50,
                50
        ).block()).isOne();

        InOrder order = inOrder(semanticLifecycle, semanticArtifacts);
        order.verify(semanticLifecycle).fenceOrphan(scanClaim, candidate);
        order.verify(semanticArtifacts).deleteRetained(
                eq(coordinate),
                any()
        );
        order.verify(semanticLifecycle).completeDeleteClaim(deleteClaim);
    }

    @Test
    void cleanupOfAlreadyCancelledDraftDoesNotCountAnotherAbandonment() {
        ClaimedWork work = work(
                WorkType.DRAFT_SOURCE,
                WorkPhase.RESOURCE_DELETED,
                RUN_ID,
                null,
                0
        );
        when(retention.loadResourceCoordinates(work))
                .thenReturn(Mono.just(coordinates(
                        work,
                        null,
                        "EXPIRED",
                        "CANCELLED",
                        "EXPIRED"
                )));
        when(retention.complete(work, NOW)).thenReturn(Mono.just(true));

        StepVerifier.create(processor.process(
                        work,
                        500,
                        Duration.ofMinutes(2)
                ))
                .expectNext(true)
                .verifyComplete();

        assertThat(meters.find(
                        "push_evaluation_abandoned_uploads_total"
                )
                .meters()).isEmpty();
        assertThat(meters.find("push_evaluation_runs_total")
                .meters()).isEmpty();
    }

    @Test
    void terminalSourceContinuesFromCursorAndRenewsBetweenPages() {
        ClaimedWork work = work(
                WorkType.TERMINAL_SOURCE,
                WorkPhase.SOURCE_EXPIRED,
                RUN_ID,
                null,
                17
        );
        when(retention.loadResourceCoordinates(work))
                .thenReturn(Mono.just(coordinates(
                        work,
                        "pushquality://source",
                        "EXPIRED",
                        "COMPLETED",
                        "EXPIRED"
                )));
        when(artifacts.deleteSourceArtifact(any(), any(), any()))
                .thenReturn(Mono.empty());
        when(artifacts.deleteNormalizedArtifactPage(
                any(),
                eq(500),
                any()
        )).thenReturn(
                Mono.just(new ArtifactCleanupPage(500, false)),
                Mono.just(new ArtifactCleanupPage(1, true))
        );
        when(retention.checkpoint(
                work,
                WorkPhase.SOURCE_EXPIRED,
                517,
                NOW,
                Duration.ofMinutes(2)
        )).thenReturn(Mono.just(true));
        when(retention.checkpoint(
                work,
                WorkPhase.ARTIFACT_DELETED,
                518,
                NOW,
                Duration.ofMinutes(2)
        )).thenReturn(Mono.just(true));
        when(artifacts.deleteEmptyRunDirectories(any(), any()))
                .thenReturn(Mono.just(false));
        when(retention.finalizeClaimedDeletion(work, NOW))
                .thenReturn(Mono.just(true));

        assertThat(processor.process(
                work,
                500,
                Duration.ofMinutes(2)
        ).block()).isTrue();

        verify(retention, never()).expireClaimedResource(any(), any());
        verify(retention).checkpoint(
                work,
                WorkPhase.SOURCE_EXPIRED,
                517,
                NOW,
                Duration.ofMinutes(2)
        );
        verify(retention).checkpoint(
                work,
                WorkPhase.ARTIFACT_DELETED,
                518,
                NOW,
                Duration.ofMinutes(2)
        );
    }

    @Test
    void exportIsLogicallyExpiredBeforeItsExactArtifactIsDeleted() {
        UUID exportId =
                UUID.fromString("61000000-0000-0000-0000-000000000005");
        UUID artifactId =
                UUID.fromString("61000000-0000-0000-0000-000000000006");
        ClaimedWork work = work(
                WorkType.EXPORT_ARTIFACT,
                WorkPhase.DISCOVERED,
                exportId,
                exportId,
                0
        );
        String locator = "pushquality://projects/" + PROJECT_ID
                + "/runs/" + RUN_ID + "/exports/" + artifactId;
        when(retention.loadResourceCoordinates(work))
                .thenReturn(Mono.just(coordinates(
                        work,
                        locator,
                        "COMPLETED",
                        "COMPLETED",
                        "AVAILABLE"
                )));
        when(retention.expireClaimedResource(work, NOW))
                .thenReturn(Mono.just(true));
        when(artifacts.deleteExport(PROJECT_ID, RUN_ID, artifactId))
                .thenReturn(Mono.empty());
        when(retention.checkpoint(
                work,
                WorkPhase.ARTIFACT_DELETED,
                0,
                NOW,
                Duration.ofMinutes(2)
        )).thenReturn(Mono.just(true));
        when(retention.finalizeClaimedDeletion(work, NOW))
                .thenReturn(Mono.just(true));

        assertThat(processor.process(
                work,
                500,
                Duration.ofMinutes(2)
        ).block()).isTrue();

        InOrder order = inOrder(retention, artifacts);
        order.verify(retention).expireClaimedResource(work, NOW);
        order.verify(artifacts).deleteExport(
                PROJECT_ID,
                RUN_ID,
                artifactId
        );
        order.verify(retention).checkpoint(
                work,
                WorkPhase.ARTIFACT_DELETED,
                0,
                NOW,
                Duration.ofMinutes(2)
        );
        order.verify(retention).finalizeClaimedDeletion(work, NOW);
    }

    @Test
    void invalidExportLocatorFailsClosedBeforeFilesystemAccess() {
        UUID exportId =
                UUID.fromString("61000000-0000-0000-0000-000000000005");
        ClaimedWork work = work(
                WorkType.EXPORT_ARTIFACT,
                WorkPhase.SOURCE_EXPIRED,
                exportId,
                exportId,
                0
        );
        when(retention.loadResourceCoordinates(work))
                .thenReturn(Mono.just(coordinates(
                        work,
                        "pushquality://projects/" + PROJECT_ID
                                + "/runs/" + RUN_ID
                                + "/exports/not-a-uuid",
                        "EXPIRED",
                        "COMPLETED",
                        "AVAILABLE"
                )));

        StepVerifier.create(processor.process(
                        work,
                        500,
                        Duration.ofMinutes(2)
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error)
                            .isInstanceOf(PushRetentionFailure.class);
                    assertThat(((PushRetentionFailure) error).failureCode())
                            .isEqualTo("EXPORT_ARTIFACT_LOCATOR_INVALID");
                })
                .verify();

        verify(artifacts, never()).deleteExport(any(), any(), any());
    }

    @Test
    void orphanDiscoveryNeverDeletesLiveRunOrActiveLease() {
        ArtifactRunCoordinate liveRun =
                new ArtifactRunCoordinate(PROJECT_ID, RUN_ID);
        ArtifactRunCoordinate orphanRun = new ArtifactRunCoordinate(
                PROJECT_ID,
                UUID.fromString(
                        "61000000-0000-0000-0000-000000000007"
                )
        );
        StagedLeaseCoordinate activeLease = new StagedLeaseCoordinate(
                liveRun,
                UUID.fromString(
                        "61000000-0000-0000-0000-000000000008"
                )
        );
        StagedLeaseCoordinate abandonedLease = new StagedLeaseCoordinate(
                liveRun,
                UUID.fromString(
                        "61000000-0000-0000-0000-000000000009"
                )
        );
        OrphanScanClaim scanClaim = orphanClaim(null);
        when(retention.claimOrphanScan(
                PushRetentionProcessor.RETENTION_ACTOR,
                Duration.ofMinutes(5)
        )).thenReturn(Mono.just(scanClaim));
        when(retention.databaseTime()).thenReturn(Mono.just(NOW));
        when(artifacts.findOrphanCandidates(any(ArtifactOrphanCutoff.class)))
                .thenReturn(Mono.just(List.of(
                        new SourceArtifactCandidate(
                                liveRun,
                                SourceArtifactKind.COMMITTED_SOURCE,
                                NOW.minus(Duration.ofDays(2))
                        ),
                        new SourceArtifactCandidate(
                                orphanRun,
                                SourceArtifactKind.UPLOAD_PARTIAL,
                                NOW.minus(Duration.ofDays(2))
                        ),
                        new StagedLeaseArtifactCandidate(
                                activeLease,
                                NOW.minus(Duration.ofDays(2))
                        ),
                        new StagedLeaseArtifactCandidate(
                                abandonedLease,
                                NOW.minus(Duration.ofDays(2))
                        )
                )));
        when(retention.runExists(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(true));
        when(retention.runExists(PROJECT_ID, orphanRun.runId()))
                .thenReturn(Mono.just(false));
        when(retention.isStagingLeaseActive(
                PROJECT_ID,
                RUN_ID,
                activeLease.leaseToken()
        )).thenReturn(Mono.just(true));
        when(retention.isStagingLeaseActive(
                PROJECT_ID,
                RUN_ID,
                abandonedLease.leaseToken()
        )).thenReturn(Mono.just(false));
        when(artifacts.deleteSourceArtifact(
                eq(orphanRun),
                eq(SourceArtifactKind.UPLOAD_PARTIAL),
                any(DatabaseCleanupConfirmation.class)
        )).thenReturn(Mono.empty());
        when(artifacts.deleteNormalizedArtifactPage(
                eq(orphanRun),
                eq(500),
                any(DatabaseCleanupConfirmation.class)
        )).thenReturn(Mono.just(new ArtifactCleanupPage(1, true)));
        when(artifacts.deleteEmptyRunDirectories(
                eq(orphanRun),
                any(DatabaseCleanupConfirmation.class)
        )).thenReturn(Mono.just(true));
        when(artifacts.deleteRunStaging(
                eq(abandonedLease),
                eq(500),
                any(DatabaseCleanupConfirmation.class)
        )).thenReturn(Mono.just(new ArtifactCleanupPage(1, true)));
        when(artifacts.deleteEmptyRunDirectories(
                eq(liveRun),
                any(DatabaseCleanupConfirmation.class)
        )).thenReturn(Mono.just(false));
        when(retention.checkpointOrphanScan(
                eq(scanClaim),
                any(ArtifactOrphanCursor.class)
        )).thenReturn(Mono.just(true));

        assertThat(processor.scavengeOrphans(
                Duration.ofHours(24),
                500,
                500
        ).block()).isEqualTo(2);

        verify(artifacts, never()).deleteSourceArtifact(
                eq(liveRun),
                eq(SourceArtifactKind.COMMITTED_SOURCE),
                any()
        );
        verify(artifacts, never()).deleteRunStaging(
                eq(activeLease),
                any(Integer.class),
                any()
        );
        verify(artifacts).deleteRunStaging(
                eq(abandonedLease),
                eq(500),
                any()
        );
        verify(artifacts).deleteNormalizedArtifactPage(
                eq(orphanRun),
                eq(500),
                any()
        );
    }

    @Test
    void durableCursorEventuallyReachesOrphanAfterMoreThanFiveHundredLiveRuns()
            throws Exception {
        UUID projectId = UUID.fromString(
                "10000000-0000-0000-0000-000000000001"
        );
        List<UUID> validRunIds = new ArrayList<>(501);
        List<Path> validSources = new ArrayList<>(501);
        Instant stale = NOW.minus(Duration.ofDays(2));
        for (int index = 1; index <= 501; index++) {
            UUID runId = UUID.fromString(
                    "00000000-0000-0000-0000-%012d".formatted(index)
            );
            validRunIds.add(runId);
            Path source = tempDir.resolve(projectId.toString())
                    .resolve(runId.toString())
                    .resolve("source.pqga");
            Files.createDirectories(source.getParent());
            Files.write(source, new byte[]{1});
            Files.setLastModifiedTime(source, FileTime.from(stale));
            validSources.add(source);
        }
        UUID orphanRunId = UUID.fromString(
                "ffffffff-ffff-ffff-ffff-ffffffffffff"
        );
        Path orphanSource = tempDir.resolve(projectId.toString())
                .resolve(orphanRunId.toString())
                .resolve("source.pqga");
        Files.createDirectories(orphanSource.getParent());
        Files.write(orphanSource, new byte[]{2});
        Files.setLastModifiedTime(orphanSource, FileTime.from(stale));

        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 7);
        var realArtifacts =
                new EncryptedFilesystemPushQualityArtifactStore(
                        new PushQualityStorageProperties(
                                tempDir.toString(),
                                Base64.getEncoder().encodeToString(key)
                        )
                );
        var cursorAfterFirstPage = new ArtifactOrphanCursor(
                projectId + "/" + validRunIds.get(499) + "/0"
        );
        var finalCursor = new ArtifactOrphanCursor(
                projectId + "/" + orphanRunId + "/0"
        );
        OrphanScanClaim firstClaim = orphanClaim(null);
        OrphanScanClaim secondClaim = orphanClaim(cursorAfterFirstPage);
        when(retention.claimOrphanScan(
                PushRetentionProcessor.RETENTION_ACTOR,
                Duration.ofMinutes(5)
        )).thenReturn(
                Mono.just(firstClaim),
                Mono.just(secondClaim)
        );
        when(retention.runExists(eq(projectId), any(UUID.class)))
                .thenAnswer(invocation -> Mono.just(
                        !orphanRunId.equals(invocation.getArgument(1))
                ));
        when(retention.databaseTime()).thenReturn(Mono.just(NOW));
        when(retention.checkpointOrphanScan(
                eq(firstClaim),
                eq(cursorAfterFirstPage)
        )).thenReturn(Mono.just(true));
        when(retention.checkpointOrphanScan(
                eq(secondClaim),
                eq(finalCursor)
        )).thenReturn(Mono.just(true));
        var fairProcessor = new PushRetentionProcessor(
                retention,
                commands,
                realArtifacts,
                semanticLifecycle,
                semanticArtifacts,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        assertThat(fairProcessor.scavengeOrphans(
                Duration.ofHours(24),
                500,
                500
        ).block()).isZero();
        assertThat(validSources).allMatch(Files::exists);
        assertThat(orphanSource).isRegularFile();
        verify(retention, times(500)).runExists(
                eq(projectId),
                any(UUID.class)
        );

        assertThat(fairProcessor.scavengeOrphans(
                Duration.ofHours(24),
                500,
                500
        ).block()).isOne();
        assertThat(validSources).allMatch(Files::exists);
        assertThat(orphanSource).doesNotExist();
        verify(retention, times(502)).runExists(
                eq(projectId),
                any(UUID.class)
        );
        verify(retention).checkpointOrphanScan(
                firstClaim,
                cursorAfterFirstPage
        );
        verify(retention).checkpointOrphanScan(secondClaim, finalCursor);
    }

    private static OrphanScanClaim orphanClaim(
            ArtifactOrphanCursor cursor
    ) {
        return new OrphanScanClaim(
                PushRetentionProcessor.RETENTION_ACTOR,
                UUID.randomUUID(),
                NOW.plus(Duration.ofMinutes(5)),
                NOW,
                cursor
        );
    }

    private static ClaimedWork work(
            WorkType type,
            WorkPhase phase,
            UUID resourceId,
            UUID exportId,
            long cursor
    ) {
        return new ClaimedWork(
                WORK_ID,
                POLICY_VERSION,
                type,
                PROJECT_ID,
                resourceId,
                RUN_ID,
                exportId,
                phase,
                cursor,
                1,
                "retention-test",
                LEASE_TOKEN,
                NOW.plusSeconds(120)
        );
    }

    private static ResourceCoordinates coordinates(
            ClaimedWork work,
            String locator,
            String resourceStatus,
            String runStatus,
            String sourceState
    ) {
        return new ResourceCoordinates(
                work.projectId(),
                work.resourceId(),
                work.runId(),
                work.exportId(),
                work.workType(),
                locator,
                resourceStatus,
                runStatus,
                sourceState,
                null,
                NOW.minusSeconds(1),
                NOW
        );
    }
}
