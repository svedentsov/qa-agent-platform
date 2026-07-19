package com.svedentsov.qa.audit.export;

import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditExportProcessorTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");

    @Test
    void completedAndFailedWorkersCreateBoundedSelfAuditTrailAndCleanFailureState() {
        AuditExportProperties properties = properties();
        AuditExportJobRepository jobs = mock(AuditExportJobRepository.class);
        AuditExportRowSource rows = mock(AuditExportRowSource.class);
        AuditExportArtifactStore artifacts = mock(AuditExportArtifactStore.class);
        AuditExportSerializer serializer = mock(AuditExportSerializer.class);
        AuditExportAuditTrail trail = mock(AuditExportAuditTrail.class);
        AuditExportMetrics metrics = new AuditExportMetrics(new SimpleMeterRegistry());
        AuditExportProcessor processor = new AuditExportProcessor(
                properties, jobs, rows, artifacts, serializer, trail, metrics
        );
        AuditExportJob job = job();
        var stored = new AuditExportArtifactStore.StoredArtifact(
                job.jobId() + ".audx", "a".repeat(64), 3, 300
        );

        when(jobs.claimNext(any(), any(), any())).thenReturn(Mono.just(job));
        when(artifacts.write(any(), any())).thenReturn(Mono.just(stored));
        when(jobs.complete(any(), any(), anyInt(), anyLong(), any(), any(), any()))
                .thenReturn(Mono.just(true));
        when(trail.completed(any(), anyInt(), any())).thenReturn(Mono.empty());
        assertThat(processor.processNext("worker").block()).isTrue();
        verify(trail).completed(eq(job), eq(3), org.mockito.ArgumentMatchers.any());

        when(jobs.claimNext(any(), any(), any())).thenReturn(Mono.just(job));
        when(artifacts.write(any(), any())).thenReturn(Mono.error(new IllegalStateException("disk")));
        when(jobs.fail(any(), any(), any(), any())).thenReturn(Mono.just(true));
        when(trail.failed(any(), any(), any())).thenReturn(Mono.empty());
        when(artifacts.delete(any(), any())).thenReturn(Mono.empty());
        when(jobs.markArtifactCleaned(any(), any())).thenReturn(Mono.just(true));
        assertThat(processor.processNext("worker").block()).isFalse();
        verify(jobs).fail(eq(job.jobId()), eq("worker"), eq("ARTIFACT_GENERATION_FAILED"),
                org.mockito.ArgumentMatchers.any());
        verify(trail).failed(eq(job), eq("ARTIFACT_GENERATION_FAILED"),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void expirySchedulerDeletesCompletedAndStalePartialArtifacts() {
        AuditExportJobRepository jobs = mock(AuditExportJobRepository.class);
        AuditExportArtifactStore artifacts = mock(AuditExportArtifactStore.class);
        AuditExportMetrics metrics = new AuditExportMetrics(new SimpleMeterRegistry());
        AuditExportJob job = jobWithArtifact();
        when(jobs.backlog(any())).thenReturn(Mono.just(new AuditExportBacklogSnapshot(0, 0, 0)));
        when(jobs.expireDue(any(), anyInt())).thenReturn(Mono.just(List.of(job)));
        when(jobs.artifactsAwaitingCleanup(anyInt())).thenReturn(Mono.just(List.of(job)));
        when(artifacts.delete(any(), any())).thenReturn(Mono.empty());
        when(jobs.markArtifactCleaned(any(), any())).thenReturn(Mono.just(true));
        when(artifacts.cleanupPartialsBefore(any())).thenReturn(Mono.just(1L));
        when(jobs.purgeTerminalBefore(any(), anyInt())).thenReturn(Mono.just(1L));

        new AuditExportExpiryScheduler(jobs, artifacts, metrics, properties()).cleanup().block();

        verify(artifacts).delete(job.jobId(), job.artifactRef());
        verify(jobs).markArtifactCleaned(eq(job.jobId()), any());
        verify(jobs).backlog(any());
        verify(artifacts).cleanupPartialsBefore(any());
        verify(jobs).purgeTerminalBefore(any(), eq(100));
    }

    private static AuditExportProperties properties() {
        return new AuditExportProperties(true, Path.of("build/export-processor"), new byte[32],
                100, 100_000, 100, Duration.ofMinutes(15), Duration.ofMinutes(2));
    }

    private static AuditExportJob job() {
        AuditAuthorizedScope scope = AuditAuthorizedScope.instanceAdmin("admin-id", List.of("AUDIT_EXPORT"));
        AuditQueryFilter filter = AuditQueryFilter.parse(Map.of(
                "from", List.of(NOW.minusSeconds(60).toString()),
                "to", List.of(NOW.plusSeconds(1).toString())
        ), NOW);
        UUID id = UUID.randomUUID();
        return new AuditExportJob(id, "admin-id", scope, "a".repeat(64), filter, "b".repeat(64), NOW,
                AuditExportFormat.JSON, "UTC", AuditExportStatus.PROCESSING, 0, 0, null, null,
                "c".repeat(64), 0, null, NOW, NOW, null, NOW.plusSeconds(900));
    }

    private static AuditExportJob jobWithArtifact() {
        AuditExportJob job = job();
        return new AuditExportJob(job.jobId(), job.requesterId(), job.authorizedScope(), job.scopeHash(),
                job.filter(), job.filterHash(), job.snapshotAt(), job.format(), job.timezone(),
                AuditExportStatus.COMPLETED, 1, 10, job.jobId() + ".audx", "d".repeat(64),
                job.downloadTokenHash(), 0, null, job.createdAt(), job.startedAt(), NOW, job.expiresAt());
    }
}
