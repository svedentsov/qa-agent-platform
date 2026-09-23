package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.CreateOrReplay;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportCompletion;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportFormat;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportStatus;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.NewExportJob;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.OracleProfile;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CreateDatasetCommand;
import com.svedentsov.qa.pushquality.dataset.application.PushMessageEvaluatorDatasetSubjectAdapter;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.infrastructure.PostgresPushQualityDatasetArtifactStore;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Applies the production Flyway lineage through V911 and proves that the
 * export job plus its artifact remain project/dataset-scoped PostgreSQL state.
 */
@Tag("push-quality-postgres")
class PushDatasetExportSchemaMigrationPostgresTest {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("dataset_export_v909")
        .withUsername("qa")
        .withPassword("qa");
    private static final ObjectMapper MAPPER = new ObjectMapper()
        .findAndRegisterModules();

    private static DatabaseClient database;
    private static PostgresPushDatasetTemporalMutationRepository datasets;
    private static PostgresPushDatasetExportRepository exports;
    private static PostgresPushQualityDatasetArtifactStore artifacts;

    @BeforeAll
    static void migrateThroughV911() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
            .dataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
            )
            .locations("classpath:db/migration")
            .target("911")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);

        database = DatabaseClient.create(ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        ));
        datasets = new PostgresPushDatasetTemporalMutationRepository(
            database,
            MAPPER
        );
        exports = new PostgresPushDatasetExportRepository(database, MAPPER);
        artifacts = new PostgresPushQualityDatasetArtifactStore(database);
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void fullMigrationCreatesV909ExportVisibilityContract() throws Exception {
        try (Connection connection = jdbc()) {
            assertThat(count(connection, """
                SELECT count(*)
                  FROM flyway_schema_history
                 WHERE version = '909' AND success
                """)).isOne();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.columns
                 WHERE table_schema = 'public'
                   AND table_name = 'push_quality_dataset_export_jobs'
                   AND column_name IN (
                       'export_contract_version',
                       'oracle_profile',
                       'query_spec',
                       'manifest_sha256'
                   )
                """)).isEqualTo(4L);
            assertThat(count(connection, """
                SELECT count(*)
                  FROM pg_constraint
                 WHERE conname =
                    'ck_push_quality_dataset_export_job_contract_v909'
                """)).isOne();
        }
    }

    @Test
    void persistsExactQueryMetadataAndImmutableExportArtifactInPostgresql() {
        Fixture fixture = createFixture();
        Instant createdAt = Instant.now();
        Instant expiresAt = createdAt.plus(Duration.ofHours(23));
        UUID exportJobId = UUID.randomUUID();
        NewExportJob request = request(
            fixture,
            exportJobId,
            createdAt,
            expiresAt
        );

        CreateOrReplay created = exports.createOrReplay(request)
            .block(Duration.ofSeconds(15));
        CreateOrReplay replayed = exports.createOrReplay(request(
            fixture,
            UUID.randomUUID(),
            createdAt.plusSeconds(1),
            expiresAt
        )).block(Duration.ofSeconds(15));

        assertThat(created).isNotNull();
        assertThat(created.newlyCreated()).isTrue();
        assertThat(created.job().status()).isEqualTo(ExportStatus.RUNNING);
        assertThat(created.job().oracleProfile()).isEqualTo(
            OracleProfile.REDACTED
        );
        assertThat(replayed).isNotNull();
        assertThat(replayed.newlyCreated()).isFalse();
        assertThat(replayed.requestMatches()).isTrue();
        assertThat(replayed.job().exportJobId()).isEqualTo(exportJobId);

        byte[] payload = new byte[] { 123, 125 };
        StoredArtifact stored = artifacts.storeDatasetExportArtifact(
            fixture.projectId(),
            fixture.datasetId(),
            exportJobId,
            payload,
            expiresAt
        ).block(Duration.ofSeconds(15));
        PushDatasetExportPort.ExportJob completed = exports.complete(
            fixture.projectId(),
            fixture.datasetId(),
            exportJobId,
            new ExportCompletion(
                0,
                stored.plaintextSha256(),
                stored.plaintextBytes(),
                "d".repeat(64),
                Instant.now()
            )
        ).block(Duration.ofSeconds(15));

        assertThat(completed).isNotNull();
        assertThat(completed.status()).isEqualTo(ExportStatus.COMPLETED);
        assertThat(completed.artifactSha256())
            .isEqualTo(stored.plaintextSha256());
        assertThat(completed.manifestSha256()).isEqualTo("d".repeat(64));
        assertThat(artifacts.readDatasetExportArtifact(
            fixture.projectId(),
            fixture.datasetId(),
            exportJobId
        ).block(Duration.ofSeconds(15))).containsExactly(payload);
    }

    private static Fixture createFixture() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        Instant now = Instant.now();
        database.sql("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES (:projectId, :name, :actor)
                """)
            .bind("projectId", projectId)
            .bind("name", "Dataset export migration")
            .bind("actor", "export-tester")
            .fetch()
            .rowsUpdated()
            .block(Duration.ofSeconds(15));
        datasets.create(new CreateDatasetCommand(
            projectId,
            datasetId,
            UUID.randomUUID(),
            "export-" + datasetId,
            "Dataset export",
            "",
            DatasetPurpose.REGRESSION,
            new PushMessageEvaluatorDatasetSubjectAdapter().subjectSchema(),
            null,
            null,
            "export-tester",
            now
        )).block(Duration.ofSeconds(15));
        return new Fixture(projectId, datasetId);
    }

    private static NewExportJob request(
        Fixture fixture,
        UUID exportJobId,
        Instant createdAt,
        Instant expiresAt
    ) {
        ObjectNode querySpec = MAPPER.createObjectNode();
        querySpec.put("contractVersion", "push-dataset-items-query-v1");
        querySpec.put("resolvedRevision", 1);
        return new NewExportJob(
            fixture.projectId(),
            fixture.datasetId(),
            exportJobId,
            1,
            ExportFormat.JSON,
            OracleProfile.REDACTED,
            "a".repeat(64),
            querySpec,
            "b".repeat(64),
            "c".repeat(64),
            "export-tester",
            ExportStatus.RUNNING,
            createdAt,
            expiresAt,
            null
        );
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private static long count(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    private record Fixture(UUID projectId, UUID datasetId) {
    }
}
