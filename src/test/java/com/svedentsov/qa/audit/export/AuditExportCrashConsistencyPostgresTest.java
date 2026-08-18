package com.svedentsov.qa.audit.export;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.application.AuditEventWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.application.DefaultAuditEventWriter;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditEventStore;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditExportCrashConsistencyPostgresTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");
    private static final AuditAuthorizedScope SCOPE = AuditAuthorizedScope.instanceAdmin(
            "admin-id", List.of("AUDIT_EXPORT", "AUDIT_VIEW")
    );

    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_export_consistency")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;
    private static PostgresAuditExportJobRepository jobs;
    private static AuditExportUnitOfWork unitOfWork;
    private static AuditExportAuditTrail healthyTrail;
    private static AuditExportAuditTrail failingTrail;
    private static AuditExportProperties properties;

    @BeforeAll
    static void setUp() throws Exception {
        postgres.start();
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_query NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention_operator NOLOGIN");
            statement.execute("""
                    CREATE TABLE async_tasks (
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        session_id UUID,
                        status VARCHAR(50) NOT NULL,
                        error_message TEXT,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            createSchedulerSourceTables(statement);
        }
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .baselineVersion("410")
                .target("430")
                .load();
        flyway.baseline();
        flyway.migrate();

        String r2dbcUrl = "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                postgres.getUsername(), postgres.getPassword(), postgres.getHost(),
                postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), postgres.getDatabaseName()
        );
        ConnectionFactory connectionFactory = ConnectionFactories.get(r2dbcUrl);
        database = DatabaseClient.create(connectionFactory);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        jobs = new PostgresAuditExportJobRepository(database, mapper);
        unitOfWork = new AuditExportUnitOfWork(new R2dbcTransactionManager(connectionFactory));

        AuditEventFactory eventFactory = new AuditEventFactory(mapper, "test");
        PostgresAuditEventStore eventStore = new PostgresAuditEventStore(database, mapper, eventFactory);
        AuditTrustedContextResolver contexts = mock(AuditTrustedContextResolver.class);
        when(contexts.currentIdentity(any(), any(), any(), any())).thenReturn(Mono.just(humanContext()));
        healthyTrail = new AuditExportAuditTrail(new DefaultAuditEventWriter(eventFactory, eventStore), contexts);
        AuditEventWriter failingWriter = (draft, context) -> Mono.error(
                new IllegalStateException("canonical audit unavailable")
        );
        failingTrail = new AuditExportAuditTrail(failingWriter, contexts);
        properties = new AuditExportProperties(
                true, Path.of("build/audit-export-consistency"), new byte[32],
                100, 100_000, 100, Duration.ofMinutes(15), Duration.ofMinutes(2)
        );
    }

    @AfterAll
    static void tearDown() {
        postgres.stop();
    }

    @Test
    void createRollsBackJobWhenRequestedSelfEventCannotBeAppended() {
        long jobsBefore = count("SELECT count(*) FROM audit_export_jobs");
        long eventsBefore = count("SELECT count(*) FROM audit_events");
        AuditExportService service = service(failingTrail, mock(AuditExportArtifactStore.class), NOW);

        StepVerifier.create(service.create(request(), SCOPE))
                .expectErrorMessage("canonical audit unavailable")
                .verify();

        assertThat(count("SELECT count(*) FROM audit_export_jobs")).isEqualTo(jobsBefore);
        assertThat(count("SELECT count(*) FROM audit_events")).isEqualTo(eventsBefore);
    }

    @Test
    void staleLeaseOwnerCannotCommitAReplacementWorkersTerminalState() {
        Instant now = NOW.plusSeconds(40);
        AuditExportApiDtos.Created created = service(
                healthyTrail, mock(AuditExportArtifactStore.class), now
        ).create(request(), SCOPE).block();
        assertThat(created).isNotNull();
        assertThat(jobs.claimNext("fresh-owner", now, properties.lease()).block()).isNotNull();

        assertThat(jobs.complete(
                created.jobId(), "stale-owner", 1, 8,
                created.jobId() + ".audx", "f".repeat(64), now.plusSeconds(1)
        ).block()).isFalse();
        assertThat(jobs.fail(
                created.jobId(), "stale-owner", "STALE", now.plusSeconds(1)
        ).block()).isFalse();
        AuditExportJob stillOwned = jobs.findOwned(created.jobId(), SCOPE.subjectId()).block();
        assertThat(stillOwned).isNotNull();
        assertThat(stillOwned.status()).isEqualTo(AuditExportStatus.PROCESSING);

        assertThat(jobs.cancel(created.jobId(), SCOPE.subjectId(), now.plusSeconds(2)).block()).isNotNull();
    }

    @Test
    void completionAuditFailureRollsBackAndLeaseRetryCreatesOneTerminalEvent() {
        AuditExportApiDtos.Created created = service(
                healthyTrail, mock(AuditExportArtifactStore.class), NOW
        ).create(request(), SCOPE).block();
        assertThat(created).isNotNull();
        AuditExportArtifactStore artifacts = mock(AuditExportArtifactStore.class);
        AuditExportSerializer serializer = mock(AuditExportSerializer.class);
        AuditExportArtifactStore.StoredArtifact stored = new AuditExportArtifactStore.StoredArtifact(
                created.jobId() + ".audx", "d".repeat(64), 3, 300
        );
        when(artifacts.write(any(), any())).thenReturn(Mono.just(stored));

        AuditExportProcessor failing = processor(failingTrail, artifacts, serializer, NOW);
        StepVerifier.create(failing.processNext("worker-one"))
                .expectErrorMessage("canonical audit unavailable")
                .verify();

        AuditExportJob afterRollback = jobs.findOwned(created.jobId(), SCOPE.subjectId()).block();
        assertThat(afterRollback).isNotNull();
        assertThat(afterRollback.status()).isEqualTo(AuditExportStatus.PROCESSING);
        assertThat(eventCount(created.jobId(), 1)).isZero();

        AuditExportProcessor retry = processor(
                healthyTrail, artifacts, serializer, NOW.plus(Duration.ofMinutes(3))
        );
        assertThat(retry.processNext("worker-two").block()).isTrue();

        AuditExportJob completed = jobs.findOwned(created.jobId(), SCOPE.subjectId()).block();
        assertThat(completed).isNotNull();
        assertThat(completed.status()).isEqualTo(AuditExportStatus.COMPLETED);
        assertThat(eventCount(created.jobId(), 0)).isOne();
        assertThat(eventCount(created.jobId(), 1)).isOne();
        assertThat(eventTypeCount(created.jobId(), "audit.export.completed")).isOne();
        assertThat(eventTypeCount(created.jobId(), "audit.export.failed")).isZero();
        verify(artifacts, times(2)).write(any(), any());
    }

    @Test
    void failedGenerationCommitsFailedStateAndSelfEventBeforeCleanupReceipt() {
        AuditExportApiDtos.Created created = service(
                healthyTrail, mock(AuditExportArtifactStore.class), NOW.plusSeconds(10)
        ).create(request(), SCOPE).block();
        assertThat(created).isNotNull();
        AuditExportArtifactStore artifacts = mock(AuditExportArtifactStore.class);
        when(artifacts.write(any(), any())).thenReturn(Mono.error(new IllegalStateException("disk")));
        when(artifacts.delete(any(), any())).thenReturn(Mono.empty());

        AuditExportProcessor processor = processor(
                healthyTrail, artifacts, mock(AuditExportSerializer.class), NOW.plusSeconds(10)
        );
        assertThat(processor.processNext("worker-fail").block()).isFalse();

        AuditExportJob failed = jobs.findOwned(created.jobId(), SCOPE.subjectId()).block();
        assertThat(failed).isNotNull();
        assertThat(failed.status()).isEqualTo(AuditExportStatus.FAILED);
        assertThat(eventTypeCount(created.jobId(), "audit.export.failed")).isOne();
        assertThat(count("SELECT count(*) FROM audit_export_jobs WHERE job_id = '" + created.jobId()
                + "' AND artifact_cleanup_pending = FALSE AND artifact_cleaned_at IS NOT NULL")).isOne();
    }

    @Test
    void downloadedEventFailureDoesNotConsumeTokenAndHealthyRetryHasOneWinner() {
        AuditExportArtifactStore artifacts = mock(AuditExportArtifactStore.class);
        AuditExportSerializer serializer = mock(AuditExportSerializer.class);
        AuditExportApiDtos.Created created = service(healthyTrail, artifacts, NOW.plusSeconds(20))
                .create(request(), SCOPE).block();
        assertThat(created).isNotNull();
        AuditExportArtifactStore.StoredArtifact stored = new AuditExportArtifactStore.StoredArtifact(
                created.jobId() + ".audx", "e".repeat(64), 1, 8
        );
        when(artifacts.write(any(), any())).thenReturn(Mono.just(stored));
        assertThat(processor(healthyTrail, artifacts, serializer, NOW.plusSeconds(20))
                .processNext("worker-download").block()).isTrue();

        byte[] bytes = "artifact".getBytes(StandardCharsets.UTF_8);
        when(artifacts.read(created.jobId(), stored.artifactRef())).thenReturn(Mono.just(bytes));
        AuditExportService failingDownload = service(failingTrail, artifacts, NOW.plusSeconds(30));
        StepVerifier.create(failingDownload.download(created.jobId(), created.downloadToken(), SCOPE))
                .expectErrorMessage("canonical audit unavailable")
                .verify();

        AuditExportJob stillCompleted = jobs.findOwned(created.jobId(), SCOPE.subjectId()).block();
        assertThat(stillCompleted).isNotNull();
        assertThat(stillCompleted.status()).isEqualTo(AuditExportStatus.COMPLETED);
        assertThat(stillCompleted.downloadCount()).isZero();
        assertThat(eventCount(created.jobId(), 2)).isZero();
        verify(artifacts, never()).delete(any(), any());

        when(artifacts.delete(any(), any())).thenReturn(Mono.empty());
        AuditExportService healthyDownload = service(healthyTrail, artifacts, NOW.plusSeconds(31));
        AuditExportService.Download download = healthyDownload.download(
                created.jobId(), created.downloadToken(), SCOPE
        ).block();
        assertThat(download).isNotNull();
        assertThat(download.bytes()).isEqualTo(bytes);
        assertThat(eventTypeCount(created.jobId(), "audit.export.downloaded")).isOne();
        AuditExportJob downloaded = jobs.findOwned(created.jobId(), SCOPE.subjectId()).block();
        assertThat(downloaded).isNotNull();
        assertThat(downloaded.status()).isEqualTo(AuditExportStatus.DOWNLOADED);
        assertThat(downloaded.downloadCount()).isOne();
    }

    private static AuditExportService service(
            AuditExportAuditTrail trail,
            AuditExportArtifactStore artifacts,
            Instant now
    ) {
        AuditExportRowSource rows = mock(AuditExportRowSource.class);
        when(rows.count(any(), any())).thenReturn(Mono.just(1L));
        SecureRandom random = new SecureRandom() {
            @Override
            public void nextBytes(byte[] bytes) {
                Arrays.fill(bytes, (byte) 7);
            }
        };
        return new AuditExportService(
                properties, jobs, rows, artifacts, trail,
                new AuditExportMetrics(new SimpleMeterRegistry()), unitOfWork,
                Clock.fixed(now, ZoneOffset.UTC), random
        );
    }

    private static AuditExportProcessor processor(
            AuditExportAuditTrail trail,
            AuditExportArtifactStore artifacts,
            AuditExportSerializer serializer,
            Instant now
    ) {
        return new AuditExportProcessor(
                properties, jobs, mock(AuditExportRowSource.class), artifacts, serializer, trail,
                new AuditExportMetrics(new SimpleMeterRegistry()), unitOfWork,
                Clock.fixed(now, ZoneOffset.UTC)
        );
    }

    private static AuditExportApiDtos.CreateRequest request() {
        return new AuditExportApiDtos.CreateRequest(AuditExportFormat.JSON, "UTC", null);
    }

    private static TrustedAuditContext humanContext() {
        AuditPrincipal human = new AuditPrincipal(AuditActorType.HUMAN, SCOPE.subjectId(), "admin");
        return new TrustedAuditContext(
                human, human, null, null, "authenticated", null, null, null,
                AuditResourceScope.instance(), AuditCorrelation.empty()
        );
    }

    private static long eventCount(java.util.UUID jobId, int sequence) {
        return count("SELECT count(*) FROM audit_events WHERE source_system = 'audit-export'"
                + " AND source_record_type = 'export_job' AND source_record_id = '" + jobId + "'"
                + " AND source_sequence = " + sequence);
    }

    private static long eventTypeCount(java.util.UUID jobId, String eventType) {
        return count("SELECT count(*) FROM audit_events WHERE source_record_id = '" + jobId
                + "' AND event_type = '" + eventType + "'");
    }

    private static long count(String sql) {
        Long value = database.sql(sql)
                .map((row, metadata) -> row.get(0, Number.class).longValue())
                .one()
                .block();
        return value == null ? 0L : value;
    }
}
