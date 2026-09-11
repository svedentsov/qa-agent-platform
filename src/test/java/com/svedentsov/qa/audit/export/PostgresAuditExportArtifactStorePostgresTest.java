package com.svedentsov.qa.audit.export;

import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Payload is generated in RAM and persisted only in an isolated PostgreSQL database. */
@Testcontainers(disabledWithoutDocker = true)
class PostgresAuditExportArtifactStorePostgresTest {
    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName
        .parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))
        .withCommand("postgres", "-c", "log_min_messages=panic", "-c", "log_min_error_statement=panic")
        .waitingFor(org.testcontainers.containers.wait.strategy.Wait.forListeningPort());
    static DatabaseClient database;
    static final Duration WAIT = Duration.ofSeconds(20);

    @BeforeAll
    static void schema() throws Exception {
        org.awaitility.Awaitility.await().atMost(WAIT).ignoreExceptions().until(() -> {
            try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                 var statement = connection.createStatement()) {
                return statement.execute("SELECT 1");
            }
        });
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement();
             var schema = PostgresAuditExportArtifactStorePostgresTest.class.getResourceAsStream(
                 "/db/migration/V827__Store_system_audit_exports_in_postgresql.sql")) {
            statement.execute("""
                CREATE TABLE audit_export_jobs(job_id UUID PRIMARY KEY, status VARCHAR(32),
                    lease_until TIMESTAMPTZ, artifact_ref VARCHAR(200), artifact_cleaned_at TIMESTAMPTZ)
                """);
            statement.execute(new String(schema.readAllBytes(), StandardCharsets.UTF_8));
        }
        database = DatabaseClient.create(ConnectionFactories.get("r2dbc:postgresql://" + postgres.getUsername()
            + ":" + postgres.getPassword() + "@" + postgres.getHost() + ":" + postgres.getMappedPort(5432)
            + "/" + postgres.getDatabaseName()));
    }

    @Test
    void plaintextSurvivesReaderRestartAndDeletionIsScoped() throws Exception {
        UUID job = job(true);
        byte[] payload = inMemoryPayload();
        var store = store(4096);
        var saved = store.write(job, writer(payload)).block(WAIT);
        assertThat(saved.digest()).isEqualTo(hash(payload));
        String dbHash = database.sql("SELECT encode(sha256(payload), 'hex') AS digest FROM audit_export_artifacts WHERE job_id=:id")
            .bind("id", job).map((row, metadata) -> row.get("digest", String.class)).one().block(WAIT);
        assertThat(dbHash).isEqualTo(hash(payload));
        assertThat(hash(store(4096).read(job, saved.artifactRef()).block(WAIT))).isEqualTo(hash(payload));
        assertThatThrownBy(() -> store.read(UUID.randomUUID(), saved.artifactRef()).block(WAIT))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.delete(job, "../other").block(WAIT))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(count(job)).isEqualTo(1);
        store.delete(job, saved.artifactRef()).block(WAIT);
        assertThat(count(job)).isZero();
        assertThatThrownBy(() -> store.read(job, saved.artifactRef()).block(WAIT))
            .hasMessage("AUDIT_EXPORT_DATABASE_ARTIFACT_MISSING");
    }

    @Test
    void concurrentReplayIsIdempotentButDifferentContentCannotOverwrite() throws Exception {
        UUID job = job(true);
        byte[] payload = inMemoryPayload();
        var store = store(4096);
        var pair = Mono.zip(store.write(job, writer(payload)), store.write(job, writer(payload))).block(WAIT);
        assertThat(pair.getT1()).isEqualTo(pair.getT2());
        assertThat(count(job)).isEqualTo(1);
        assertThatThrownBy(() -> store.write(job, writer(new byte[]{1, 2, 3})).block(WAIT))
            .hasMessage("AUDIT_EXPORT_ARTIFACT_CONFLICT_OR_JOB_INACTIVE");
        assertThat(hash(store.read(job, pair.getT1().artifactRef()).block(WAIT))).isEqualTo(hash(payload));
    }

    @Test
    void failedWritersLimitsAndExpiredJobsNeverCommitPartialPayload() {
        UUID job = job(true);
        var store = store(1024);
        assertThatThrownBy(() -> store.write(job, output -> {
            output.write(inMemoryPayload());
            throw new IllegalStateException("WRITER_FAILED");
        }).block(WAIT)).hasMessage("WRITER_FAILED");
        assertThatThrownBy(() -> store.write(job, writer(new byte[1025])).block(WAIT))
            .isInstanceOf(AuditExportException.class);
        assertThatThrownBy(() -> store.write(job, output -> new AuditExportArtifactStore.ContentSummary(1, 123)).block(WAIT))
            .hasMessage("AUDIT_EXPORT_ARTIFACT_SUMMARY_MISMATCH");
        assertThat(count(job)).isZero();
        UUID expired = job(false);
        assertThatThrownBy(() -> store.write(expired, writer(inMemoryPayload())).block(WAIT))
            .hasMessage("AUDIT_EXPORT_ARTIFACT_CONFLICT_OR_JOB_INACTIVE");
        assertThat(count(expired)).isZero();
        assertThat(store.cleanupPartialsBefore(Instant.now()).block(WAIT)).isZero();
    }

    private UUID job(boolean active) {
        UUID id = UUID.randomUUID();
        database.sql("INSERT INTO audit_export_jobs(job_id,status,lease_until) VALUES (:id,'RUNNING',:lease)")
            .bind("id", id).bind("lease", Instant.now().plusSeconds(active ? 300 : -300))
            .fetch().rowsUpdated().block(WAIT);
        return id;
    }

    private long count(UUID job) {
        return database.sql("SELECT count(*) AS n FROM audit_export_artifacts WHERE job_id=:id")
            .bind("id", job).map((row, metadata) -> row.get("n", Long.class)).one().block(WAIT);
    }

    private PostgresAuditExportArtifactStore store(long maxBytes) {
        return new PostgresAuditExportArtifactStore(new AuditExportProperties(true, 100, maxBytes, 100,
            Duration.ofMinutes(15), Duration.ofMinutes(2)), database);
    }

    private static byte[] inMemoryPayload() { return (UUID.randomUUID() + "\n").getBytes(StandardCharsets.UTF_8); }
    private static AuditExportArtifactStore.ArtifactWriter writer(byte[] payload) {
        return output -> { output.write(payload); return new AuditExportArtifactStore.ContentSummary(1, payload.length); };
    }
    private static String hash(byte[] value) throws Exception {
        return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value));
    }
}
