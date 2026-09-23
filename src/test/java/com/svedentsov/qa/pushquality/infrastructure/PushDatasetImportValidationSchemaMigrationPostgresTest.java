package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.dataset.application.*;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.NewImportJob;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.StagedRow;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.ValidationStatus;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationPort.CreateDatasetCommand;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushDatasetImportStagingRepository;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushDatasetRevisionAllocator;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushDatasetTemporalMutationRepository;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Applies V908 through the production Flyway lineage in an isolated PostgreSQL database.
 */
@Tag("push-quality-postgres")
class PushDatasetImportValidationSchemaMigrationPostgresTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres")
    )
        .withDatabaseName("dataset_import_validation_v908")
        .withUsername("qa")
        .withPassword("qa");
    private static final ObjectMapper MAPPER = new ObjectMapper()
        .findAndRegisterModules();
    private static final Instant COMMIT_TIME =
        Instant.parse("2026-09-23T07:30:00Z");
    private static final int MANY_VALID_STAGING_ROWS = 1_001;
    private static ConnectionFactory connections;
    private static DatabaseClient database;
    private static PostgresPushDatasetImportStagingRepository staging;
    private static PostgresPushQualityDatasetArtifactStore artifacts;
    private static PostgresPushDatasetTemporalMutationRepository mutations;
    private static PostgresPushDatasetRevisionAllocator revisions;

    @BeforeAll
    static void migrateThroughV908() throws Exception {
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
            .target("908")
            .outOfOrder(true)
            .validateOnMigrate(false)
            .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        connections = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":"
                + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        database = DatabaseClient.create(connections);
        staging = new PostgresPushDatasetImportStagingRepository(database, MAPPER);
        artifacts = new PostgresPushQualityDatasetArtifactStore(database);
        mutations = new PostgresPushDatasetTemporalMutationRepository(
            database,
            MAPPER
        );
        revisions = new PostgresPushDatasetRevisionAllocator(database);
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void fullMigrationCreatesBoundedPostgresqlOnlyFailureReportStorage()
        throws Exception {
        try (Connection connection = jdbc()) {
            assertThat(count(connection, """
                SELECT count(*)
                  FROM flyway_schema_history
                 WHERE version = '907' AND success
                """)).isOne();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM flyway_schema_history
                 WHERE version = '908' AND success
                """)).isOne();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.tables
                 WHERE table_schema = 'public'
                   AND table_name = 'push_quality_dataset_import_failure_reports'
                """)).isOne();
            assertThat(count(connection, """
                SELECT count(*)
                  FROM information_schema.columns
                 WHERE table_schema = 'public'
                   AND table_name = 'push_quality_dataset_import_rows'
                   AND column_name IN (
                       'item_key', 'failure_path', 'input_sha256', 'oracle_sha256'
                   )
                """)).isEqualTo(4L);
            assertThat(count(connection, """
                SELECT count(*)
                  FROM pg_constraint
                 WHERE conname IN (
                    'ck_push_quality_dataset_import_row_shape_v907',
                    'ck_push_quality_dataset_import_row_v907',
                    'ck_push_quality_dataset_import_failure_report_shape_v907',
                    'ck_push_quality_dataset_import_row_commit_shape_v908',
                    'ck_push_quality_dataset_import_job_commit_shape_v908'
                 )
                """)).isEqualTo(5L);
        }
    }

    @Test
    void stagingAndProtectedReportStayInPostgresqlWithoutWritingDatasetItems()
        throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID datasetVersionId = UUID.randomUUID();
        UUID importJobId = UUID.randomUUID();
        Instant createdAt = Instant.now();
        Instant expiresAt = createdAt.plus(Duration.ofHours(23));
        VersionedSubjectSchema subject =
            new PushMessageEvaluatorDatasetSubjectAdapter().subjectSchema();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES ('%s', 'Import staging integration', 'test')
                """.formatted(projectId));
            statement.execute("""
                INSERT INTO push_quality_datasets(
                    id, project_id, name, description, purpose, status, revision,
                    dataset_key, current_revision, lock_version,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    '%s', '%s', 'Import staging', '', 'REGRESSION', 'ACTIVE', 1,
                    'import-staging-%s', 1, 0,
                    'test', now(), 'test', now()
                )
                """.formatted(datasetId, projectId, datasetId));
            statement.execute("""
                INSERT INTO push_quality_dataset_versions(
                    id, project_id, dataset_id, revision, valid_from_revision,
                    name, description, purpose, status, subject_type,
                    adapter_version,
                    input_schema_id, input_schema_version, input_schema_fingerprint,
                    expected_output_schema_id, expected_output_schema_version,
                    expected_output_schema_fingerprint,
                    oracle_schema_id, oracle_schema_version, oracle_schema_fingerprint,
                    metric_set_id, metric_set_version, metric_set_fingerprint,
                    review_policy, coverage_policy, metadata,
                    change_type, change_summary, created_by, created_at
                ) VALUES (
                    '%s', '%s', '%s', 1, 1,
                    'Import staging', '', 'REGRESSION', 'ACTIVE', '%s',
                    %d,
                    '%s', %d, '%s',
                    '%s', %d, '%s',
                    '%s', %d, '%s',
                    '%s', %d, '%s',
                    '{}'::jsonb, '{}'::jsonb, '{}'::jsonb,
                    'CREATE', '', 'test', now()
                )
                """.formatted(
                datasetVersionId,
                projectId,
                datasetId,
                subject.subjectType(),
                subject.adapterVersion(),
                subject.inputSchema().schemaId(),
                subject.inputSchema().version(),
                subject.inputSchema().fingerprint(),
                subject.expectedOutputSchema().schemaId(),
                subject.expectedOutputSchema().version(),
                subject.expectedOutputSchema().fingerprint(),
                subject.oracleSchema().schemaId(),
                subject.oracleSchema().version(),
                subject.oracleSchema().fingerprint(),
                subject.metricSet().schemaId(),
                subject.metricSet().version(),
                subject.metricSet().fingerprint()
            ));
        }
        PushDatasetImportStagingPort.DatasetContext context = staging
            .findDatasetContext(projectId, datasetId)
            .block(Duration.ofSeconds(15));
        assertThat(context).isNotNull();
        assertThat(context.currentRevision()).isEqualTo(1);
        assertThat(context.subjectType()).isEqualTo(subject.subjectType());
        PushDatasetImportStagingPort.ImportJob stagedByService =
            stageOneValidCsvRow(projectId, datasetId);
        assertThat(stagedByService.status()).isEqualTo("READY_TO_COMMIT");
        assertThat(stagedByService.stagedRowCount()).isEqualTo(1);
        assertThat(stagedByService.validRowCount()).isEqualTo(1);
        assertThat(stagedByService.invalidRowCount()).isZero();

        NewImportJob job = new NewImportJob(
            projectId,
            datasetId,
            importJobId,
            1,
            hash('a'),
            2,
            "push-dataset-csv-v1",
            hash('b'),
            hash('c'),
            "test",
            createdAt,
            expiresAt
        );
        staging.createOrReplay(job).block(Duration.ofSeconds(15));
        byte[] source = {1, 2};
        byte[] report = {3, 4};
        artifacts.storeDatasetImportStagingSource(
            projectId,
            datasetId,
            importJobId,
            source,
            expiresAt
        ).block(Duration.ofSeconds(15));
        staging.stage(validRow(projectId, datasetId, importJobId, 1, "duplicate"))
            .block(Duration.ofSeconds(15));
        staging.stage(validRow(projectId, datasetId, importJobId, 2, "DUPLICATE"))
            .block(Duration.ofSeconds(15));

        staging.invalidateDuplicateItemKeys(projectId, datasetId, importJobId)
            .block(Duration.ofSeconds(15));
        PushDatasetImportStagingPort.ImportJob terminal = staging.finishValidation(
            projectId,
            datasetId,
            importJobId,
            Instant.now()
        ).block(Duration.ofSeconds(15));
        assertThat(terminal).isNotNull();
        assertThat(terminal.status()).isEqualTo("FAILED");
        assertThat(terminal.stagedRowCount()).isEqualTo(2);
        assertThat(terminal.validRowCount()).isZero();
        assertThat(terminal.invalidRowCount()).isEqualTo(2);

        artifacts.storeDatasetImportFailureReport(
            projectId,
            datasetId,
            importJobId,
            report,
            expiresAt
        ).block(Duration.ofSeconds(15));
        assertThat(artifacts.readDatasetImportStagingSource(
            projectId,
            datasetId,
            importJobId
        ).block(Duration.ofSeconds(15))).isEqualTo(source);
        assertThat(artifacts.readDatasetImportFailureReport(
            projectId,
            datasetId,
            importJobId
        ).block(Duration.ofSeconds(15))).isEqualTo(report);
        assertThat(staging.findJob(projectId, datasetId, importJobId)
            .block(Duration.ofSeconds(15))
            .failureReportSha256()).matches("[0-9a-f]{64}");
        assertThat(staging.listFailures(
            projectId,
            datasetId,
            importJobId,
            0,
            100
        ).collectList().block(Duration.ofSeconds(15)))
            .allSatisfy(failure -> {
                assertThat(failure.failureCode())
                    .isEqualTo("PUSH_DATASET_IMPORT_ITEM_KEY_DUPLICATE");
                assertThat(failure.failurePath()).isEqualTo("itemKey");
            });
        assertThat(count("""
            SELECT count(*)
              FROM push_quality_dataset_items
             WHERE project_id = '%s'
               AND dataset_id = '%s'
            """.formatted(projectId, datasetId))).isZero();
    }

    @Test
    void atomicCommitRollsBackInterruptedMaterializationAndReplaysTerminalReceipt() {
        CommitDataset fixture = createCommitDataset();
        PushDatasetImportStagingPort.ImportJob ready = stageReadyJob(fixture, 2);

        StepVerifier.create(commitService(
            new CrashAfterFirstAppend(mutations)
        ).commit(
            fixture.projectId(),
            fixture.datasetId(),
            ready.importJobId(),
            "\"push-dataset-1\""
        )).expectError().verify();

        assertThat(currentRevision(fixture)).isEqualTo(1);
        assertThat(itemCount(fixture)).isZero();
        assertThat(importRowCount(fixture, ready.importJobId(), "VALID"))
            .isEqualTo(2);
        assertThat(staging.findJob(
            fixture.projectId(),
            fixture.datasetId(),
            ready.importJobId()
        ).block(Duration.ofSeconds(15))).satisfies(job -> {
            assertThat(job.status()).isEqualTo("READY_TO_COMMIT");
            assertThat(job.committedRevision()).isNull();
        });

        PushDatasetImportCommitService commits = commitService(mutations);
        PushDatasetImportStagingPort.ImportJob completed = commits.commit(
            fixture.projectId(),
            fixture.datasetId(),
            ready.importJobId(),
            "\"push-dataset-1\""
        ).block(Duration.ofSeconds(15));

        assertThat(completed).isNotNull();
        assertThat(completed.status()).isEqualTo("COMPLETED");
        assertThat(completed.committedRevision()).isEqualTo(2);
        assertThat(currentRevision(fixture)).isEqualTo(2);
        assertThat(itemCount(fixture)).isEqualTo(2);
        assertThat(importRowCount(fixture, ready.importJobId(), "COMMITTED"))
            .isEqualTo(2);

        PushDatasetImportStagingPort.ImportJob replayed = commits.commit(
            fixture.projectId(),
            fixture.datasetId(),
            ready.importJobId(),
            "\"push-dataset-1\""
        ).block(Duration.ofSeconds(15));

        assertThat(replayed).isNotNull();
        assertThat(replayed.importJobId()).isEqualTo(ready.importJobId());
        assertThat(replayed.status()).isEqualTo("COMPLETED");
        assertThat(replayed.committedRevision()).isEqualTo(2);
        assertThat(currentRevision(fixture)).isEqualTo(2);
        assertThat(itemCount(fixture)).isEqualTo(2);
    }

    @Test
    void invalidFinalStagingRowLeavesRevisionAndItemsUnchanged() {
        CommitDataset fixture = createCommitDataset();
        UUID importJobId = UUID.randomUUID();
        NewImportJob job = importJob(
            fixture,
            importJobId,
            hash('a'),
            hash('b'),
            hash('c')
        );
        staging.createOrReplay(job).block(Duration.ofSeconds(15));
        for (int row = 1; row <= MANY_VALID_STAGING_ROWS; row++) {
            staging.stage(validRow(
                fixture.projectId(),
                fixture.datasetId(),
                importJobId,
                row,
                "validated-item-" + row
            )).block(Duration.ofSeconds(15));
        }
        staging.stage(invalidRow(
            fixture.projectId(),
            fixture.datasetId(),
            importJobId,
            MANY_VALID_STAGING_ROWS + 1
        )).block(Duration.ofSeconds(15));
        PushDatasetImportStagingPort.ImportJob failed = staging.finishValidation(
            fixture.projectId(),
            fixture.datasetId(),
            importJobId,
            COMMIT_TIME
        ).block(Duration.ofSeconds(15));

        assertThat(failed).isNotNull();
        assertThat(failed.status()).isEqualTo("FAILED");
        assertThat(failed.validRowCount()).isEqualTo(MANY_VALID_STAGING_ROWS);
        assertThat(failed.invalidRowCount()).isEqualTo(1);
        PushDatasetImportStagingPort.ImportJob terminal = commitService(mutations)
            .commit(
                fixture.projectId(),
                fixture.datasetId(),
                importJobId,
                "\"push-dataset-1\""
            )
            .block(Duration.ofSeconds(15));

        assertThat(terminal).isNotNull();
        assertThat(terminal.status()).isEqualTo("FAILED");
        assertThat(currentRevision(fixture)).isEqualTo(1);
        assertThat(itemCount(fixture)).isZero();
    }

    @Test
    void importIdempotencyReplaysExactRequestAndFlagsChangedRequestAcrossDatasets() {
        CommitDataset firstDataset = createCommitDataset();
        UUID firstImportJobId = UUID.randomUUID();
        NewImportJob initial = importJob(
            firstDataset,
            firstImportJobId,
            hash('a'),
            hash('b'),
            hash('c')
        );
        PushDatasetImportStagingPort.CreateOrReplay created = staging
            .createOrReplay(initial)
            .block(Duration.ofSeconds(15));
        PushDatasetImportStagingPort.CreateOrReplay replayed = staging
            .createOrReplay(importJob(
                firstDataset,
                UUID.randomUUID(),
                hash('a'),
                hash('b'),
                hash('c')
            ))
            .block(Duration.ofSeconds(15));

        assertThat(created).isNotNull();
        assertThat(created.newlyCreated()).isTrue();
        assertThat(replayed).isNotNull();
        assertThat(replayed.newlyCreated()).isFalse();
        assertThat(replayed.requestMatches()).isTrue();
        assertThat(replayed.job().importJobId()).isEqualTo(firstImportJobId);

        CommitDataset secondDataset = createCommitDataset(firstDataset.projectId());
        PushDatasetImportStagingPort.CreateOrReplay conflict = staging
            .createOrReplay(importJob(
                secondDataset,
                UUID.randomUUID(),
                hash('d'),
                hash('e'),
                hash('c')
            ))
            .block(Duration.ofSeconds(15));

        assertThat(conflict).isNotNull();
        assertThat(conflict.newlyCreated()).isFalse();
        assertThat(conflict.requestMatches()).isFalse();
        assertThat(conflict.job().importJobId()).isEqualTo(firstImportJobId);
        assertThat(conflict.job().datasetId()).isEqualTo(firstDataset.datasetId());
    }

    private static CommitDataset createCommitDataset() {
        UUID projectId = UUID.randomUUID();
        database.sql("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES (:projectId, :name, 'commit-tester')
                """)
            .bind("projectId", projectId)
            .bind("name", "Atomic import " + projectId)
            .fetch()
            .rowsUpdated()
            .block(Duration.ofSeconds(15));
        return createCommitDataset(projectId);
    }

    private static CommitDataset createCommitDataset(UUID projectId) {
        UUID datasetId = UUID.randomUUID();
        mutations.create(new CreateDatasetCommand(
            projectId,
            datasetId,
            UUID.randomUUID(),
            "atomic-import-" + datasetId,
            "Atomic import " + datasetId,
            "",
            DatasetPurpose.REGRESSION,
            new PushMessageEvaluatorDatasetSubjectAdapter().subjectSchema(),
            null,
            null,
            "commit-tester",
            COMMIT_TIME.minusSeconds(1)
        )).block(Duration.ofSeconds(15));
        return new CommitDataset(projectId, datasetId);
    }

    private static PushDatasetImportStagingPort.ImportJob stageReadyJob(
        CommitDataset fixture,
        int validRows
    ) {
        UUID importJobId = UUID.randomUUID();
        staging.createOrReplay(importJob(
            fixture,
            importJobId,
            hash('a'),
            hash('b'),
            hash('c')
        )).block(Duration.ofSeconds(15));
        for (int row = 1; row <= validRows; row++) {
            staging.stage(validRow(
                fixture.projectId(),
                fixture.datasetId(),
                importJobId,
                row,
                "atomic-item-" + row
            )).block(Duration.ofSeconds(15));
        }
        return staging.finishValidation(
            fixture.projectId(),
            fixture.datasetId(),
            importJobId,
            COMMIT_TIME.minusSeconds(1)
        ).block(Duration.ofSeconds(15));
    }

    private static NewImportJob importJob(
        CommitDataset fixture,
        UUID importJobId,
        String sourceSha256,
        String requestFingerprint,
        String idempotencyKeyHash
    ) {
        return new NewImportJob(
            fixture.projectId(),
            fixture.datasetId(),
            importJobId,
            1,
            sourceSha256,
            1,
            "push-dataset-csv-v1",
            requestFingerprint,
            idempotencyKeyHash,
            "commit-tester",
            COMMIT_TIME.minus(Duration.ofMinutes(1)),
            COMMIT_TIME.plus(Duration.ofHours(23))
        );
    }

    private static PushDatasetImportCommitService commitService(
        PushDatasetTemporalMutationPort mutationPort
    ) {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        PushDatasetAuditPort audit = mock(PushDatasetAuditPort.class);
        when(projects.requireProjectAccess(any())).thenReturn(Mono.just(
            new com.svedentsov.qa.pushquality.application.port.identity.PushActor("commit-tester", java.util.Optional.ofNullable("commit-tester"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.SERVER_INTERNAL)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(audit.write(any())).thenReturn(Mono.empty());
        return new PushDatasetImportCommitService(
            projects,
            permissions,
            staging,
            mutationPort,
            revisions,
            audit,
            Clock.fixed(COMMIT_TIME, java.time.ZoneOffset.UTC),
            new R2dbcTransactionManager(connections)
        );
    }

    private static long currentRevision(CommitDataset fixture) {
        Long revision = database.sql("""
                SELECT current_revision
                  FROM push_quality_datasets
                 WHERE project_id = :projectId
                   AND id = :datasetId
                """)
            .bind("projectId", fixture.projectId())
            .bind("datasetId", fixture.datasetId())
            .map((row, ignored) -> row.get("current_revision", Long.class))
            .one()
            .block(Duration.ofSeconds(15));
        assertThat(revision).isNotNull();
        return revision;
    }

    private static long itemCount(CommitDataset fixture) {
        Long count = database.sql("""
                SELECT count(*) AS item_count
                  FROM push_quality_dataset_items
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                """)
            .bind("projectId", fixture.projectId())
            .bind("datasetId", fixture.datasetId())
            .map((row, ignored) -> row.get("item_count", Long.class))
            .one()
            .block(Duration.ofSeconds(15));
        assertThat(count).isNotNull();
        return count;
    }

    private static long importRowCount(
        CommitDataset fixture,
        UUID importJobId,
        String status
    ) {
        Long count = database.sql("""
                SELECT count(*) AS row_count
                  FROM push_quality_dataset_import_rows
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND import_job_id = :importJobId
                   AND validation_status = :status
                """)
            .bind("projectId", fixture.projectId())
            .bind("datasetId", fixture.datasetId())
            .bind("importJobId", importJobId)
            .bind("status", status)
            .map((row, ignored) -> row.get("row_count", Long.class))
            .one()
            .block(Duration.ofSeconds(15));
        assertThat(count).isNotNull();
        return count;
    }

    private static StagedRow invalidRow(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        int rowNumber
    ) {
        return new StagedRow(
            projectId,
            datasetId,
            importJobId,
            rowNumber,
            MAPPER.createArrayNode().add("invalid-" + rowNumber),
            hash('d'),
            null,
            null,
            null,
            null,
            null,
            ValidationStatus.INVALID,
            "PUSH_DATASET_IMPORT_ROW_VALIDATION_FAILED",
            "input",
            COMMIT_TIME
        );
    }

    private record CommitDataset(UUID projectId, UUID datasetId) {
    }

    private static final class CrashAfterFirstAppend
        implements PushDatasetTemporalMutationPort {

        private final PushDatasetTemporalMutationPort delegate;
        private final AtomicBoolean crashed = new AtomicBoolean();

        private CrashAfterFirstAppend(PushDatasetTemporalMutationPort delegate) {
            this.delegate = delegate;
        }

        @Override
        public Mono<CurrentDataset> create(CreateDatasetCommand command) {
            return delegate.create(command);
        }

        @Override
        public Mono<CurrentDataset> lockCurrent(UUID projectId, UUID datasetId) {
            return delegate.lockCurrent(projectId, datasetId);
        }

        @Override
        public Mono<CurrentItem> lockCurrentItem(
            UUID projectId,
            UUID datasetId,
            UUID itemId,
            long currentRevision
        ) {
            return delegate.lockCurrentItem(
                projectId,
                datasetId,
                itemId,
                currentRevision
            );
        }

        @Override
        public Flux<CurrentItem> listCurrentItems(
            UUID projectId,
            UUID datasetId,
            long currentRevision
        ) {
            return delegate.listCurrentItems(projectId, datasetId, currentRevision);
        }

        @Override
        public Flux<UUID> listUnresolvedDuplicateItemIds(
            UUID projectId,
            UUID datasetId,
            long currentRevision
        ) {
            return delegate.listUnresolvedDuplicateItemIds(
                projectId,
                datasetId,
                currentRevision
            );
        }

        @Override
        public Mono<Void> appendDescriptor(DescriptorRevisionCommand command) {
            return delegate.appendDescriptor(command);
        }

        @Override
        public Mono<Void> appendItem(CreateItemCommand command) {
            return delegate.appendItem(command)
                .then(crashed.compareAndSet(false, true)
                    ? Mono.error(new IllegalStateException(
                    "PUSH_DATASET_IMPORT_SIMULATED_CRASH"
                ))
                    : Mono.empty());
        }

        @Override
        public Mono<Void> appendItemRevision(ItemRevisionCommand command) {
            return delegate.appendItemRevision(command);
        }

        @Override
        public Mono<DependencySummary> dependencies(
            UUID projectId,
            UUID datasetId
        ) {
            return delegate.dependencies(projectId, datasetId);
        }
    }

    private static StagedRow validRow(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        int rowNumber,
        String itemKey
    ) {
        ArrayNode rawRecord = MAPPER.createArrayNode().add("row-" + rowNumber);
        ObjectNode input = MAPPER.createObjectNode()
            .put("title", "title")
            .put("body", "body");
        ObjectNode oracle = MAPPER.createObjectNode();
        oracle.put("overallVerdict", "PASS");
        oracle.putArray("evaluatorExpectations");
        return new StagedRow(
            projectId,
            datasetId,
            importJobId,
            rowNumber,
            rawRecord,
            hash('d'),
            itemKey,
            input,
            oracle,
            hash('e'),
            hash('f'),
            ValidationStatus.VALID,
            null,
            null,
            Instant.now()
        );
    }

    private static PushDatasetImportStagingPort.ImportJob stageOneValidCsvRow(
        UUID projectId,
        UUID datasetId
    ) {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new com.svedentsov.qa.pushquality.application.port.identity.PushActor("test", java.util.Optional.ofNullable("test"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.SERVER_INTERNAL)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        VersionedDatasetSubjectAdapterRegistry subjects =
            new VersionedDatasetSubjectAdapterRegistry(List.of(
                new PushMessageEvaluatorDatasetSubjectAdapter()
            ));
        PushDatasetItemCanonicalizationService canonicalizer =
            new PushDatasetItemCanonicalizationService(
                subjects,
                ignored -> Mono.just(true),
                MAPPER
            );
        PushDatasetImportService service = new PushDatasetImportService(
            projects,
            permissions,
            staging,
            artifacts,
            new ApacheCommonsPushCsvParser(),
            new PushDatasetCsvV1Mapper(MAPPER, canonicalizer),
            MAPPER,
            java.time.Clock.systemUTC()
        );
        byte[] source = (
            "itemKey,title,body,oracle\n"
                + "service-row,title,body,"
                + "\"{\"\"overallVerdict\"\":\"\"PASS\"\","
                + "\"\"evaluatorExpectations\"\":[]}\"\n"
        ).getBytes(StandardCharsets.UTF_8);
        return service.stage(
            projectId,
            datasetId,
            "\"push-dataset-1\"",
            "service-stage-key",
            Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(source))
        ).block(Duration.ofSeconds(15));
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
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static long count(String sql) throws SQLException {
        try (Connection connection = jdbc()) {
            return count(connection, sql);
        }
    }

    private static String hash(char value) {
        return String.valueOf(value).repeat(64);
    }
}
