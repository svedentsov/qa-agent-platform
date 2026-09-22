package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory.ReadyManifest;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestPort.PublishedManifest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.AdjudicationState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ItemState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewPolicy;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewState;
import com.svedentsov.qa.pushquality.dataset.application.PushMessageEvaluatorDatasetSubjectAdapter;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushDatasetReadyManifestRepositoryPostgresTest {
    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("dataset_ready_manifest_v902")
        .withUsername("qa")
        .withPassword("qa");
    private static final ObjectMapper MAPPER = new ObjectMapper()
        .findAndRegisterModules();
    private static final VersionedSubjectSchema SCHEMA =
        new PushMessageEvaluatorDatasetSubjectAdapter().subjectSchema();
    private static final PushDatasetReadyManifestFactory FACTORY =
        new PushDatasetReadyManifestFactory(MAPPER);
    private static PostgresPushDatasetReadyManifestRepository repository;

    @BeforeAll
    static void migrateThroughV902() throws Exception {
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
            .target("902")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('%s', 'Ready manifest', 'test')
                """.formatted(PROJECT_ID));
        }
        var factory = ConnectionFactories.get(
            "r2dbc:postgresql://qa:qa@" + POSTGRES.getHost()
                + ":" + POSTGRES.getMappedPort(5432)
                + "/" + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushDatasetReadyManifestRepository(
            DatabaseClient.create(factory),
            MAPPER,
            new R2dbcTransactionManager(factory)
        );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void publishesExactImmutableManifestBeforeAdvancingLatestReadyRevision()
            throws Exception {
        Fixture fixture = seed();
        ReadyManifest manifest = FACTORY.prepare(request(fixture));

        PublishedManifest published = repository.publish(manifest)
            .block(Duration.ofSeconds(10));
        PublishedManifest replay = repository.publish(
            manifest.withManifestId(UUID.randomUUID())
        ).block(Duration.ofSeconds(10));

        assertThat(published).isNotNull();
        assertThat(published.created()).isTrue();
        assertThat(replay.created()).isFalse();
        assertThat(replay.manifest().manifestId()).isEqualTo(manifest.manifestId());
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            assertThat(singleLong(connection, """
                SELECT latest_ready_revision
                  FROM push_quality_datasets
                 WHERE project_id = '%s' AND id = '%s'
                """.formatted(PROJECT_ID, fixture.datasetId()))).isEqualTo(3L);
            assertThat(singleLong(connection, """
                SELECT count(*)
                  FROM push_quality_dataset_ready_manifests
                 WHERE dataset_id = '%s' AND revision = 3
                """.formatted(fixture.datasetId()))).isOne();
            assertThat(singleLong(connection, """
                SELECT count(*)
                  FROM push_quality_dataset_ready_manifest_items
                 WHERE manifest_id = '%s'
                """.formatted(manifest.manifestId()))).isOne();
            assertThatThrownBy(() -> statement.executeUpdate("""
                UPDATE push_quality_dataset_ready_manifests
                   SET published_by = 'different'
                 WHERE id = '%s'
                """.formatted(manifest.manifestId())))
                .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate("""
                UPDATE push_quality_datasets
                   SET latest_ready_revision = 2
                 WHERE id = '%s'
                """.formatted(fixture.datasetId())))
                .isInstanceOf(SQLException.class);
        }
    }

    private static Fixture seed() throws Exception {
        UUID datasetId = UUID.randomUUID();
        UUID descriptorVersionId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID itemVersionId = UUID.randomUUID();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(datasetInsert(datasetId));
            statement.executeUpdate(descriptorInsert(
                descriptorVersionId,
                datasetId
            ));
            statement.executeUpdate(itemInsert(datasetId, itemId));
            statement.executeUpdate(itemVersionInsert(
                datasetId,
                itemId,
                itemVersionId
            ));
        }
        return new Fixture(datasetId, descriptorVersionId, itemId, itemVersionId);
    }

    private static PushDatasetReadyManifestFactory.PublishRequest request(
            Fixture fixture
    ) {
        ItemState item = new ItemState(
            fixture.itemId(),
            fixture.itemVersionId(),
            3,
            ItemLifecycle.ACTIVE,
            LabelStatus.REVIEWED,
            ReviewState.APPROVED,
            AdjudicationState.NOT_REQUIRED,
            "labeler",
            "reviewer",
            null,
            true,
            true,
            true,
            true,
            Set.of("PASS"),
            "a".repeat(64),
            "b".repeat(64),
            "c".repeat(64)
        );
        return new PushDatasetReadyManifestFactory.PublishRequest(
            UUID.randomUUID(),
            PROJECT_ID,
            fixture.datasetId(),
            fixture.descriptorVersionId(),
            3,
            DatasetPurpose.REGRESSION,
            SCHEMA.subjectType(),
            SCHEMA.adapterVersion(),
            SCHEMA.inputSchema(),
            SCHEMA.expectedOutputSchema(),
            SCHEMA.oracleSchema(),
            SCHEMA.metricSet(),
            "review-policy-v1",
            "coverage-policy-v1",
            null,
            Map.of(),
            Map.of(),
            new ReviewPolicy(false, Set.of("PASS"), Map.of()),
            List.of(item),
            "publisher",
            Instant.parse("2026-09-23T00:00:00Z")
        );
    }

    private static String datasetInsert(UUID datasetId) {
        return """
            INSERT INTO push_quality_datasets(
                id, project_id, name, description, purpose, status, revision,
                dataset_key, current_revision, lock_version,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                '%s', '%s', 'Ready %s', '', 'REGRESSION', 'ACTIVE', 1,
                'ready-%s', 3, 0,
                'test', now(), 'test', now()
            )
            """.formatted(datasetId, PROJECT_ID, datasetId, datasetId);
    }

    private static String descriptorInsert(
            UUID descriptorVersionId,
            UUID datasetId
    ) {
        return """
            INSERT INTO push_quality_dataset_versions(
                id, project_id, dataset_id, revision,
                valid_from_revision, valid_to_revision,
                name, description, purpose, status, subject_type, adapter_version,
                input_schema_id, input_schema_version, input_schema_fingerprint,
                expected_output_schema_id, expected_output_schema_version,
                expected_output_schema_fingerprint,
                oracle_schema_id, oracle_schema_version, oracle_schema_fingerprint,
                metric_set_id, metric_set_version, metric_set_fingerprint,
                review_policy, coverage_policy, metadata,
                change_type, change_summary, created_by, created_at
            ) VALUES (
                '%s', '%s', '%s', 1,
                1, NULL,
                'ready descriptor', '', 'REGRESSION', 'DRAFT',
                '%s', %d,
                '%s', %d, '%s',
                '%s', %d, '%s',
                '%s', %d, '%s',
                '%s', %d, '%s',
                '{}'::jsonb, '{}'::jsonb, '{}'::jsonb,
                'CREATE', '', 'test', now()
            )
            """.formatted(
            descriptorVersionId,
            PROJECT_ID,
            datasetId,
            SCHEMA.subjectType(),
            SCHEMA.adapterVersion(),
            SCHEMA.inputSchema().schemaId(),
            SCHEMA.inputSchema().version(),
            SCHEMA.inputSchema().fingerprint(),
            SCHEMA.expectedOutputSchema().schemaId(),
            SCHEMA.expectedOutputSchema().version(),
            SCHEMA.expectedOutputSchema().fingerprint(),
            SCHEMA.oracleSchema().schemaId(),
            SCHEMA.oracleSchema().version(),
            SCHEMA.oracleSchema().fingerprint(),
            SCHEMA.metricSet().schemaId(),
            SCHEMA.metricSet().version(),
            SCHEMA.metricSet().fingerprint()
        );
    }

    private static String itemInsert(UUID datasetId, UUID itemId) {
        return """
            INSERT INTO push_quality_dataset_items(
                id, project_id, dataset_id, item_name, push_title, push_body,
                locale, platform, campaign_type, overall_verdict,
                evaluator_expectations, label_status, lifecycle, revision,
                created_by, created_at, updated_by, updated_at, item_key
            ) VALUES (
                '%s', '%s', '%s', 'ready item', 'title', 'body',
                'ru', 'android', 'schema', 'PASS',
                '{}'::jsonb, 'REVIEWED', 'ACTIVE', 1,
                'test', now(), 'test', now(), 'ready-item'
            )
            """.formatted(itemId, PROJECT_ID, datasetId);
    }

    private static String itemVersionInsert(
            UUID datasetId,
            UUID itemId,
            UUID itemVersionId
    ) {
        return """
            INSERT INTO push_quality_dataset_item_versions(
                id, project_id, dataset_id, item_id, revision,
                valid_from_revision, valid_to_revision,
                input_payload, oracle_payload, metadata,
                label_status, review_state, adjudication_state, lifecycle,
                source_type, input_sha256, oracle_sha256, normalized_search_text,
                change_type, change_summary, created_by, created_at,
                labeled_by, labeled_at, reviewed_by, reviewed_at
            ) VALUES (
                '%s', '%s', '%s', '%s', 3,
                3, NULL,
                jsonb_build_object('title', 'synthetic', 'body', 'synthetic'),
                jsonb_build_object(
                    'overallVerdict', 'PASS',
                    'evaluatorExpectations', '[]'::jsonb
                ),
                '{}'::jsonb,
                'REVIEWED', 'APPROVED', 'NOT_REQUIRED', 'ACTIVE',
                'MANUAL', repeat('a', 64), repeat('b', 64), 'synthetic',
                'CREATE', '', 'test', now(),
                'labeler', now(), 'reviewer', now()
            )
            """.formatted(itemVersionId, PROJECT_ID, datasetId, itemId);
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }

    private static long singleLong(Connection connection, String sql)
            throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private record Fixture(
        UUID datasetId,
        UUID descriptorVersionId,
        UUID itemId,
        UUID itemVersionId
    ) {
    }
}
