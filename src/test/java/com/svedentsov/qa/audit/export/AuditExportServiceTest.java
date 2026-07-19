package com.svedentsov.qa.audit.export;

import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditExportServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");
    private static final AuditAuthorizedScope SCOPE = AuditAuthorizedScope.instanceAdmin(
            "admin-id", List.of("AUDIT_EXPORT", "AUDIT_VIEW")
    );

    @Test
    void createFreezesServerFilterScopeSnapshotAndPersistsOnlyTokenDigest() {
        Fixture fixture = fixture(true);
        ArrayList<String> categories = new ArrayList<>(List.of("SECURITY_ACCESS"));
        AuditExportApiDtos.Filters filters = filters(categories);
        when(fixture.rows.count(any(), any())).thenReturn(Mono.just(1L));
        when(fixture.jobs.create(any())).thenReturn(Mono.empty());
        when(fixture.trail.requested(any(), any())).thenReturn(Mono.empty());

        AuditExportApiDtos.Created created = fixture.service.create(
                new AuditExportApiDtos.CreateRequest(AuditExportFormat.CSV, "Europe/Moscow", filters), SCOPE
        ).block();
        categories.add("CONTROL_PLANE");

        ArgumentCaptor<AuditExportJob> persisted = ArgumentCaptor.forClass(AuditExportJob.class);
        verify(fixture.jobs).create(persisted.capture());
        AuditExportJob job = persisted.getValue();
        assertThat(job.filter().categories()).containsExactly("SECURITY_ACCESS");
        assertThat(job.authorizedScope()).isEqualTo(SCOPE);
        assertThat(job.snapshotAt()).isEqualTo(NOW);
        assertThat(job.scopeHash()).isEqualTo(AuditExportService.digest(SCOPE.canonical()));
        assertThat(job.downloadTokenHash()).isEqualTo(AuditExportService.digest(created.downloadToken()));
        assertThat(job.downloadTokenHash()).doesNotContain(created.downloadToken());
        assertThat(job.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
    }

    @Test
    void featureFlagDefaultsToFailClosedBeforeRepositoryAccess() {
        Fixture fixture = fixture(false);

        assertThatThrownBy(() -> fixture.service.create(
                new AuditExportApiDtos.CreateRequest(AuditExportFormat.JSON, "UTC", null), SCOPE
        ).block()).isInstanceOf(AuditExportException.class);

        verify(fixture.rows, never()).count(any(), any());
        verify(fixture.jobs, never()).create(any());
    }

    @Test
    void concurrentSingleUseDownloadHasExactlyOneWinnerAndOneExpiredResult() {
        Fixture fixture = fixture(true);
        String token = "download-token-" + "x".repeat(32);
        AuditExportJob completed = completedJob(token, SCOPE);
        AtomicBoolean claimed = new AtomicBoolean();
        when(fixture.jobs.findOwned(completed.jobId(), SCOPE.subjectId())).thenReturn(Mono.just(completed));
        when(fixture.artifacts.read(completed.jobId(), completed.artifactRef()))
                .thenReturn(Mono.just("artifact".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        when(fixture.jobs.claimDownload(any(), any(), any(), any())).thenAnswer(ignored ->
                claimed.compareAndSet(false, true) ? Mono.just(completed) : Mono.empty());
        when(fixture.trail.downloaded(any(), any())).thenReturn(Mono.empty());
        when(fixture.artifacts.delete(any(), any())).thenReturn(Mono.empty());
        when(fixture.jobs.markArtifactCleaned(any(), any())).thenReturn(Mono.just(true));

        List<reactor.core.publisher.Signal<AuditExportService.Download>> results = Flux.merge(
                fixture.service.download(completed.jobId(), token, SCOPE).materialize(),
                fixture.service.download(completed.jobId(), token, SCOPE).materialize()
        ).collectList().block();

        assertThat(results).isNotNull();
        assertThat(results.stream().filter(reactor.core.publisher.Signal::isOnNext)).hasSize(1);
        assertThat(results.stream().filter(reactor.core.publisher.Signal::isOnError)).hasSize(1);
        verify(fixture.trail).downloaded(any(), any());
    }

    @Test
    void atomicDownloadReturnsBytesWithoutWaitingForFilesystemCleanup() {
        Fixture fixture = fixture(true);
        String token = "download-token-" + "y".repeat(32);
        AuditExportJob completed = completedJob(token, SCOPE);
        byte[] expected = "artifact".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        when(fixture.jobs.findOwned(completed.jobId(), SCOPE.subjectId())).thenReturn(Mono.just(completed));
        when(fixture.artifacts.read(completed.jobId(), completed.artifactRef())).thenReturn(Mono.just(expected));
        when(fixture.jobs.claimDownload(any(), any(), any(), any())).thenReturn(Mono.just(completed));
        when(fixture.trail.downloaded(any(), any())).thenReturn(Mono.empty());

        AuditExportService.Download download = fixture.service.download(completed.jobId(), token, SCOPE).block();

        assertThat(download).isNotNull();
        assertThat(download.bytes()).isEqualTo(expected);
        verify(fixture.artifacts, never()).delete(any(), any());
        verify(fixture.jobs, never()).markArtifactCleaned(any(), any());
    }

    @Test
    void ownershipMismatchIsHiddenBeforeArtifactOrTokenProcessing() {
        Fixture fixture = fixture(true);
        AuditAuthorizedScope other = AuditAuthorizedScope.instanceAdmin("other-admin", List.of("AUDIT_EXPORT"));
        when(fixture.jobs.findOwned(any(), any())).thenReturn(Mono.empty());

        assertThatThrownBy(() -> fixture.service.download(
                UUID.randomUUID(), "download-token-" + "x".repeat(32), other
        ).block()).isInstanceOf(AuditExportException.class)
                .extracting(error -> ((AuditExportException) error).code())
                .isEqualTo("AUDIT_EXPORT_NOT_FOUND");
        verify(fixture.artifacts, never()).read(any(), any());
    }

    @Test
    void cancellationDeletesAnyPublishedOrPartialArtifactReference() {
        Fixture fixture = fixture(true);
        AuditExportJob completed = completedJob("download-token-" + "x".repeat(32), SCOPE);
        AuditExportJob cancelled = new AuditExportJob(
                completed.jobId(), completed.requesterId(), completed.authorizedScope(), completed.scopeHash(),
                completed.filter(), completed.filterHash(), completed.snapshotAt(), completed.format(),
                completed.timezone(), AuditExportStatus.CANCELLED, completed.rowCount(), completed.byteCount(),
                completed.artifactRef(), completed.artifactDigest(), completed.downloadTokenHash(), 0, null,
                completed.createdAt(), completed.startedAt(), null, completed.expiresAt()
        );
        when(fixture.jobs.cancel(any(), any(), any())).thenReturn(Mono.just(cancelled));
        when(fixture.artifacts.delete(any(), any())).thenReturn(Mono.empty());
        when(fixture.jobs.markArtifactCleaned(any(), any())).thenReturn(Mono.just(true));

        assertThat(fixture.service.cancel(cancelled.jobId(), SCOPE).block().status())
                .isEqualTo(AuditExportStatus.CANCELLED);
        verify(fixture.artifacts).delete(cancelled.jobId(), cancelled.artifactRef());
    }

    private static Fixture fixture(boolean enabled) {
        AuditExportJobRepository jobs = mock(AuditExportJobRepository.class);
        AuditExportRowSource rows = mock(AuditExportRowSource.class);
        AuditExportArtifactStore artifacts = mock(AuditExportArtifactStore.class);
        AuditExportAuditTrail trail = mock(AuditExportAuditTrail.class);
        AuditExportMetrics metrics = mock(AuditExportMetrics.class);
        byte[] key = enabled ? new byte[32] : new byte[0];
        AuditExportProperties properties = new AuditExportProperties(
                enabled, Path.of("build/test-audit-export"), key, 100, 100_000, 100,
                Duration.ofMinutes(15), Duration.ofMinutes(2)
        );
        SecureRandom random = new SecureRandom() {
            @Override
            public void nextBytes(byte[] bytes) {
                Arrays.fill(bytes, (byte) 9);
            }
        };
        AuditExportService service = new AuditExportService(
                properties, jobs, rows, artifacts, trail, metrics,
                Clock.fixed(NOW, ZoneOffset.UTC), random
        );
        return new Fixture(service, jobs, rows, artifacts, trail, metrics);
    }

    private static AuditExportApiDtos.Filters filters(List<String> categories) {
        return new AuditExportApiDtos.Filters(
                NOW.minusSeconds(3600), NOW.plusSeconds(1), categories,
                List.of("auth.login.failed"), List.of("FAILURE"), List.of("WARNING"),
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null
        );
    }

    private static AuditExportJob completedJob(String token, AuditAuthorizedScope scope) {
        var filter = com.svedentsov.qa.audit.query.AuditQueryFilter.parse(java.util.Map.of(
                "from", List.of(NOW.minusSeconds(3600).toString()),
                "to", List.of(NOW.plusSeconds(1).toString())
        ), NOW);
        return new AuditExportJob(
                UUID.randomUUID(), scope.subjectId(), scope, AuditExportService.digest(scope.canonical()),
                filter, AuditExportService.digest(filter.canonical()), NOW, AuditExportFormat.JSON, "UTC",
                AuditExportStatus.COMPLETED, 1, 8, nullSafeArtifact(), "a".repeat(64),
                AuditExportService.digest(token), 0, null, NOW, NOW, NOW, NOW.plusSeconds(900)
        );
    }

    private static String nullSafeArtifact() {
        return "10000000-0000-0000-0000-000000000001.audx";
    }

    private record Fixture(
            AuditExportService service,
            AuditExportJobRepository jobs,
            AuditExportRowSource rows,
            AuditExportArtifactStore artifacts,
            AuditExportAuditTrail trail,
            AuditExportMetrics metrics
    ) {
    }
}
