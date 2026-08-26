package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactOrphanCursor;
import com.svedentsov.qa.pushquality.application.PushRetentionPort.OrphanScanClaim;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ClaimedWork;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.SyncResult;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkPhase;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushRetentionRepositoryPostgresTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "53000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "53000000-0000-0000-0000-000000000002"
    );
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_agent_platform_push_retention")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushRetentionRepository repository;

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("""
                    CREATE TABLE test_case_projects (
                        id UUID PRIMARY KEY,
                        name VARCHAR(255) NOT NULL,
                        created_by VARCHAR(255) NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO test_case_projects(id, name, created_by)
                    VALUES ('%s', 'Push retention test', 'retention-owner')
                    """.formatted(PROJECT_ID));
            PushQualityMigrationTestSupport
                    .createChatSourceBindingBaseline(statement);
        }
        Flyway flyway = Flyway.configure()
                .dataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                )
                .locations("classpath:db/migration")
                .baselineVersion("466")
                .load();
        flyway.baseline();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);

        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        repository = new PostgresPushRetentionRepository(
                DatabaseClient.create(connectionFactory),
                new R2dbcTransactionManager(connectionFactory)
        );
    }

    @BeforeEach
    void resetDatabase() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            PushQualityMigrationTestSupport
                    .truncateFixtureGraphWithV753LineageReset(
                            statement,
                            "TRUNCATE TABLE push_evaluation_profiles CASCADE"
                    );
        }
        execute("""
                UPDATE push_retention_orphan_scan
                   SET cursor_key = NULL,
                       lease_owner = NULL,
                       lease_token = NULL,
                       lease_expires_at = NULL,
                       updated_at = clock_timestamp()
                """);
        execute("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '%s', '%s', 'default', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}',
                    '{}', repeat('a', 64), 'retention-owner'
                )
                """.formatted(PROFILE_ID, PROJECT_ID));
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void exactDeadlineAndCallerSkewUseOnlyDatabaseTime() throws SQLException {
        UUID dueRun = seedDraft("clock_timestamp()");
        seedDraft("clock_timestamp() + interval '5 minutes'");

        SyncResult synced = repository.syncDueWork(
                Instant.parse("1900-01-01T00:00:00Z"),
                10
        ).block();
        assertThat(synced).isNotNull();
        assertThat(synced.draftSources()).isOne();
        assertThat(synced.total()).isOne();

        ClaimedWork claimed = repository.claimNext(
                "retention-a",
                Instant.parse("2099-01-01T00:00:00Z"),
                Duration.ofSeconds(30)
        ).block();
        Instant databaseObservedAfterClaim =
                repository.databaseTime().block();

        assertThat(claimed).isNotNull();
        assertThat(databaseObservedAfterClaim).isNotNull();
        assertThat(claimed.runId()).isEqualTo(dueRun);
        assertThat(Duration.between(
                databaseObservedAfterClaim,
                claimed.leaseExpiresAt()
        ).toMillis()).isBetween(15_000L, 30_000L);
    }

    @Test
    void twoClaimersFenceEachOtherAndExpiredLeaseCanBeReclaimedExactly()
            throws SQLException {
        UUID runId = seedDraft("clock_timestamp()");
        assertThat(repository.syncDueWork(Instant.EPOCH, 1).block().total()).isOne();
        var readySnapshot = repository.queueSnapshot().block();
        assertThat(readySnapshot).isNotNull();
        assertThat(readySnapshot.depth()).isOne();
        assertThat(readySnapshot.oldestReadyAge())
                .isGreaterThanOrEqualTo(Duration.ZERO);

        var claims = Mono.zip(
                repository.claimBatch(
                        "retention-a",
                        Instant.parse("2099-01-01T00:00:00Z"),
                        Duration.ofSeconds(30),
                        1
                ),
                repository.claimBatch(
                        "retention-b",
                        Instant.parse("1900-01-01T00:00:00Z"),
                        Duration.ofSeconds(30),
                        1
                )
        ).block();
        assertThat(claims).isNotNull();
        List<ClaimedWork> combined = java.util.stream.Stream.concat(
                claims.getT1().stream(),
                claims.getT2().stream()
        ).toList();
        assertThat(combined).hasSize(1);
        ClaimedWork stale = combined.getFirst();
        assertThat(repository.queueSnapshot().block().depth()).isZero();
        Instant initialLeaseExpiry = retentionLeaseExpiry(stale.id());
        assertThat(repository.renewLease(
                stale,
                Instant.EPOCH,
                Duration.ofSeconds(5)
        ).block()).isTrue();
        assertThat(retentionLeaseExpiry(stale.id()))
                .isAfterOrEqualTo(initialLeaseExpiry);

        execute("""
                UPDATE push_retention_work
                   SET lease_expires_at = clock_timestamp()
                 WHERE id = '%s'
                """.formatted(stale.id()));
        assertThat(repository.queueSnapshot().block().depth()).isOne();
        assertThat(repository.checkpoint(
                stale,
                WorkPhase.SOURCE_EXPIRED,
                0,
                Instant.parse("2099-01-01T00:00:00Z"),
                Duration.ofSeconds(30)
        ).block()).isFalse();

        ClaimedWork reclaimed = repository.claimNext(
                "retention-c",
                Instant.EPOCH,
                Duration.ofSeconds(30)
        ).block();
        assertThat(reclaimed).isNotNull();
        assertThat(reclaimed.attemptCount()).isEqualTo(2);
        assertThat(reclaimed.leaseToken()).isNotEqualTo(stale.leaseToken());
        assertThat(repository.queueSnapshot().block().depth()).isZero();

        execute("""
                UPDATE push_evaluation_runs
                   SET status = 'CANCELLED',
                       source_state = 'EXPIRED',
                       completed_at = clock_timestamp(),
                       failure_code = 'DRAFT_EXPIRED',
                       updated_at = clock_timestamp(),
                       version = version + 1
                 WHERE id = '%s'
                """.formatted(runId));

        assertThat(repository.expireClaimedRunSource(
                reclaimed,
                Instant.parse("1900-01-01T00:00:00Z")
        ).block()).isTrue();
        assertThat(repository.checkpoint(
                reclaimed,
                WorkPhase.ARTIFACT_DELETED,
                0,
                Instant.parse("2099-01-01T00:00:00Z"),
                Duration.ofSeconds(30)
        ).block()).isTrue();
        assertThat(repository.finalizeClaimedDeletion(
                reclaimed,
                Instant.EPOCH
        ).block()).isTrue();
        assertThat(repository.finalizeClaimedDeletion(
                reclaimed,
                Instant.parse("2099-01-01T00:00:00Z")
        ).block()).isTrue();
        assertThat(text("""
                SELECT source_state
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isEqualTo("DELETED");
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_retention_work
                 WHERE id = '%s'
                   AND status = 'COMPLETED'
                   AND phase = 'RESOURCE_DELETED'
                   AND completion_token = '%s'
                   AND lease_token IS NULL
                   AND lease_owner IS NULL
                   AND lease_expires_at IS NULL
                """.formatted(reclaimed.id(), reclaimed.leaseToken()))).isOne();
    }

    @Test
    void orphanScanContinuationIsDurableAndFencedAcrossWorkers()
            throws SQLException {
        OrphanScanClaim first = repository.claimOrphanScan(
                "orphan-worker-a",
                Duration.ofSeconds(30)
        ).block();
        assertThat(first).isNotNull();
        assertThat(first.afterExclusive()).isNull();

        assertThat(repository.claimOrphanScan(
                "orphan-worker-b",
                Duration.ofSeconds(30)
        ).block()).isNull();

        ArtifactOrphanCursor next = new ArtifactOrphanCursor(
                PROJECT_ID + "/53000000-0000-0000-0000-000000000003/0"
        );
        assertThat(repository.checkpointOrphanScan(first, next).block())
                .isTrue();
        assertThat(text("""
                SELECT cursor_key
                  FROM push_retention_orphan_scan
                 WHERE scan_key = 'push-filesystem-orphans-v1'
                """)).isEqualTo(next.value());

        OrphanScanClaim resumed = repository.claimOrphanScan(
                "orphan-worker-b",
                Duration.ofSeconds(30)
        ).block();
        assertThat(resumed).isNotNull();
        assertThat(resumed.afterExclusive()).isEqualTo(next);
        assertThat(repository.checkpointOrphanScan(first, null).block())
                .isFalse();
        assertThat(repository.releaseOrphanScan(resumed).block()).isTrue();
        assertThatThrownBy(() -> execute("""
                UPDATE push_retention_orphan_scan
                   SET cursor_key = repeat('x', 75)
                 WHERE scan_key = 'push-filesystem-orphans-v1'
                """))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(
                        "chk_push_retention_orphan_scan_cursor"
                );
    }

    @Test
    void syncAndClaimAreBoundedToFiveHundred() throws SQLException {
        execute("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri, source_sha256,
                    source_state, retention_deadline, retention_policy_version,
                    draft_expires_at, preflight_status, status, run_type,
                    created_at, uploaded_at, updated_at
                )
                SELECT gen_random_uuid(), '%s', 'retention-owner',
                       'pushquality://source/' || series::text, repeat('b', 64),
                       'AVAILABLE', clock_timestamp() - interval '1 minute',
                       'push-retention-v1', clock_timestamp() - interval '1 minute',
                       'READY', 'UPLOADED', 'INITIAL',
                       clock_timestamp() - interval '1 day',
                       clock_timestamp() - interval '1 day',
                       clock_timestamp() - interval '1 day'
                  FROM generate_series(1, 501) AS series
                """.formatted(PROJECT_ID));

        assertThat(repository.syncDueWork(Instant.EPOCH, 500).block().total())
                .isEqualTo(500);
        assertThat(repository.claimBatch(
                "retention-batch",
                Instant.parse("2099-01-01T00:00:00Z"),
                Duration.ofSeconds(30),
                500
        ).block()).hasSize(500);
        assertThat(repository.syncDueWork(Instant.EPOCH, 1).block().total())
                .isOne();
        assertThat(scalar("SELECT count(*) FROM push_retention_work"))
                .isEqualTo(501L);
    }

    @Test
    void mixedSaturationMakesProgressForEveryArtifactTypeWithinGlobalLimit()
            throws SQLException {
        execute("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri, source_sha256,
                    source_state, retention_deadline, retention_policy_version,
                    draft_expires_at, preflight_status, status, run_type,
                    created_at, uploaded_at, updated_at
                )
                SELECT gen_random_uuid(), '%s', 'retention-owner',
                       'pushquality://saturated-source/' || series::text,
                       repeat('b', 64), 'AVAILABLE',
                       clock_timestamp() - interval '2 days',
                       'push-retention-v1',
                       clock_timestamp() - interval '2 days',
                       'READY', 'UPLOADED', 'INITIAL',
                       clock_timestamp() - interval '3 days',
                       clock_timestamp() - interval '3 days',
                       clock_timestamp() - interval '3 days'
                  FROM generate_series(1, 600) AS series
                """.formatted(PROJECT_ID));

        UUID terminalRunId = UUID.randomUUID();
        seedTerminalRun(
                terminalRunId,
                "AVAILABLE",
                true,
                "clock_timestamp() - interval '1 hour'"
        );
        seedDueExport(terminalRunId);

        assertThat(scalar("""
                SELECT count(*)
                  FROM push_evaluation_runs
                 WHERE started_at IS NULL
                   AND draft_expires_at <= clock_timestamp()
                """)).isEqualTo(600L);

        SyncResult synced = repository.syncDueWork(Instant.EPOCH, 500).block();

        assertThat(synced).isNotNull();
        assertThat(synced.total()).isEqualTo(500);
        assertThat(synced.draftSources()).isGreaterThan(0);
        assertThat(synced.terminalSources()).isOne();
        assertThat(synced.exportArtifacts()).isOne();
        assertThat(scalar("SELECT count(*) FROM push_retention_work"))
                .isEqualTo(500L);
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_retention_work
                 WHERE work_type = 'DRAFT_SOURCE'
                """)).isGreaterThan(0L);
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_retention_work
                 WHERE work_type = 'TERMINAL_SOURCE'
                """)).isOne();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_retention_work
                 WHERE work_type = 'EXPORT_ARTIFACT'
                """)).isOne();
    }

    @Test
    void rotatingDatabaseTicketPreventsStarvationWithBatchSizeOne()
            throws SQLException {
        seedDraft("clock_timestamp() - interval '1 hour'");
        UUID terminalRunId = UUID.randomUUID();
        seedTerminalRun(
                terminalRunId,
                "AVAILABLE",
                true,
                "clock_timestamp() - interval '1 hour'"
        );
        seedDueExport(terminalRunId);

        int drafts = 0;
        int terminalSources = 0;
        int exportArtifacts = 0;
        for (int cycle = 0; cycle < 3; cycle++) {
            SyncResult synced = repository.syncDueWork(
                    Instant.EPOCH,
                    1
            ).block();
            assertThat(synced).isNotNull();
            assertThat(synced.total()).isOne();
            drafts += synced.draftSources();
            terminalSources += synced.terminalSources();
            exportArtifacts += synced.exportArtifacts();
        }

        assertThat(drafts).isOne();
        assertThat(terminalSources).isOne();
        assertThat(exportArtifacts).isOne();
        assertThat(scalar("SELECT count(*) FROM push_retention_work"))
                .isEqualTo(3L);
    }

    @Test
    void rotatingDatabaseTicketPreventsStarvationWithBatchSizeTwo()
            throws SQLException {
        for (int index = 0; index < 2; index++) {
            seedDraft("clock_timestamp() - interval '1 hour'");
            UUID terminalRunId = UUID.randomUUID();
            seedTerminalRun(
                    terminalRunId,
                    "AVAILABLE",
                    true,
                    "clock_timestamp() - interval '1 hour'"
            );
            seedDueExport(terminalRunId);
        }

        int drafts = 0;
        int terminalSources = 0;
        int exportArtifacts = 0;
        // Five artifact classes now share the durable fairness ticket. Three
        // size-two cycles are the tight bound that can visit every class.
        for (int cycle = 0; cycle < 3; cycle++) {
            SyncResult synced = repository.syncDueWork(
                    Instant.EPOCH,
                    2
            ).block();
            assertThat(synced).isNotNull();
            assertThat(synced.total()).isEqualTo(2);
            drafts += synced.draftSources();
            terminalSources += synced.terminalSources();
            exportArtifacts += synced.exportArtifacts();
        }

        assertThat(drafts).isGreaterThan(0);
        assertThat(terminalSources).isGreaterThan(0);
        assertThat(exportArtifacts).isGreaterThan(0);
        assertThat(scalar("SELECT count(*) FROM push_retention_work"))
                .isEqualTo(6L);
    }

    @Test
    void terminalAndExportDeadlinesAreInclusiveOnlyAtDatabaseBoundary()
            throws SQLException {
        UUID dueTerminalRunId = UUID.randomUUID();
        seedTerminalRun(
                dueTerminalRunId,
                "AVAILABLE",
                true,
                "clock_timestamp()"
        );
        UUID futureTerminalRunId = UUID.randomUUID();
        seedTerminalRun(
                futureTerminalRunId,
                "AVAILABLE",
                true,
                "clock_timestamp() + interval '5 minutes'"
        );

        UUID exportRunId = UUID.randomUUID();
        seedTerminalRun(
                exportRunId,
                "DELETED",
                false,
                "clock_timestamp()"
        );
        UUID dueExportId = seedExport(exportRunId, "clock_timestamp()");
        UUID futureExportId = seedExport(
                exportRunId,
                "clock_timestamp() + interval '5 minutes'"
        );

        SyncResult synced = repository.syncDueWork(
                Instant.parse("2099-01-01T00:00:00Z"),
                10
        ).block();

        assertThat(synced).isNotNull();
        assertThat(synced.terminalSources()).isOne();
        assertThat(synced.exportArtifacts()).isOne();
        assertThat(synced.total()).isEqualTo(2);
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_retention_work
                 WHERE work_type = 'TERMINAL_SOURCE'
                   AND resource_id = '%s'
                """.formatted(dueTerminalRunId))).isOne();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_retention_work
                 WHERE work_type = 'TERMINAL_SOURCE'
                   AND resource_id = '%s'
                """.formatted(futureTerminalRunId))).isZero();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_retention_work
                 WHERE work_type = 'EXPORT_ARTIFACT'
                   AND resource_id = '%s'
                """.formatted(dueExportId))).isOne();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_retention_work
                 WHERE work_type = 'EXPORT_ARTIFACT'
                   AND resource_id = '%s'
                """.formatted(futureExportId))).isZero();
    }

    @Test
    void terminalSourceExpiryScrubsPreviewAndExpiresDerivedVisibility()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        UUID originRowId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID evaluationId = UUID.randomUUID();
        UUID preEvaluationOriginRowId = UUID.randomUUID();
        UUID preEvaluationRowId = UUID.randomUUID();
        UUID preEvaluationRevisionId = UUID.randomUUID();
        seedTerminalRun(
                runId,
                "AVAILABLE",
                true,
                "clock_timestamp() - interval '1 second'"
        );
        execute("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    encrypted_artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', repeat('c', 64),
                    'pushquality://content/%s', 'AVAILABLE',
                    'retention-owner', clock_timestamp() - interval '1 day',
                    clock_timestamp() + interval '7 days'
                )
                """.formatted(
                revisionId,
                PROJECT_ID,
                originRowId,
                revisionId
        ));
        execute("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    encrypted_artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', repeat('f', 64),
                    'pushquality://content/%s', 'AVAILABLE',
                    'retention-owner', clock_timestamp() - interval '1 day',
                    clock_timestamp() + interval '7 days'
                )
                """.formatted(
                preEvaluationRevisionId,
                PROJECT_ID,
                preEvaluationOriginRowId,
                preEvaluationRevisionId
        ));
        execute("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, source_state,
                    content_visibility, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 1, '%s',
                    repeat('d', 64), repeat('c', 64), 'AVAILABLE',
                    'AVAILABLE', clock_timestamp() - interval '1 day',
                    clock_timestamp() - interval '1 day'
                )
                """.formatted(rowId, PROJECT_ID, runId, originRowId));
        execute("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, source_state,
                    content_visibility, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 2, '%s',
                    repeat('1', 64), repeat('f', 64), 'AVAILABLE',
                    'AVAILABLE', clock_timestamp() - interval '1 day',
                    clock_timestamp() - interval '1 day'
                )
                """.formatted(
                preEvaluationRowId,
                PROJECT_ID,
                runId,
                preEvaluationOriginRowId
        ));
        execute("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, system_verdict,
                    quality_score, semantic_state, profile_version,
                    rule_version,
                    semantic_cache_policy, cache_status, attempt_count,
                    version, idempotency_key_hash, created_by,
                    created_at, started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                    1, 'BATCH_INITIAL', 'COMPLETED', true, 'PASS',
                    90, 'NOT_REQUESTED', 1, 'push-rules-v1',
                    'BYPASS', 'BYPASSED', 1, 1, repeat('e', 64),
                    'retention-owner', clock_timestamp() - interval '1 day',
                    clock_timestamp() - interval '1 day',
                    clock_timestamp() - interval '1 day'
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                runId,
                runId,
                rowId,
                originRowId,
                revisionId
        ));
        execute("""
                UPDATE push_evaluation_rows
                   SET initial_row_evaluation_id = '%s',
                       latest_row_evaluation_id = '%s'
                 WHERE id = '%s'
                """.formatted(evaluationId, evaluationId, rowId));

        assertThat(repository.syncDueWork(Instant.EPOCH, 10).block().total())
                .isOne();
        ClaimedWork work = repository.claimNext(
                "retention-terminal",
                Instant.EPOCH,
                Duration.ofSeconds(30)
        ).block();
        assertThat(work).isNotNull();
        assertThat(repository.expireClaimedResource(
                work,
                Instant.parse("2099-01-01T00:00:00Z")
        ).block()).isTrue();

        assertThat(text("""
                SELECT source_state || ':' ||
                       (preflight_summary_json ? 'previewRows')::text
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isEqualTo("EXPIRED:false");
        assertThat(text("""
                SELECT source_state || ':' || content_visibility
                  FROM push_evaluation_rows
                 WHERE id = '%s'
                """.formatted(rowId))).isEqualTo("EXPIRED:EXPIRED");
        assertThat(text("""
                SELECT content_visibility
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(revisionId))).isEqualTo("EXPIRED");
        assertThat(text("""
                SELECT content_visibility
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(preEvaluationRevisionId)))
                .as("ingested revision without row evaluation must expire")
                .isEqualTo("EXPIRED");

        assertThatThrownBy(() -> repository.finalizeClaimedDeletion(
                work,
                Instant.EPOCH
        ).block()).isInstanceOf(IllegalStateException.class);
        assertThat(repository.checkpoint(
                work,
                WorkPhase.ARTIFACT_DELETED,
                1,
                Instant.EPOCH,
                Duration.ofSeconds(30)
        ).block()).isTrue();
        assertThat(repository.finalizeClaimedDeletion(
                work,
                Instant.EPOCH
        ).block()).isTrue();
        assertThat(text("""
                SELECT source_state || ':' ||
                       (source_artifact_uri IS NULL)::text
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isEqualTo("DELETED:true");
        assertThat(text("""
                SELECT source_state || ':' || content_visibility
                  FROM push_evaluation_rows
                 WHERE id = '%s'
                """.formatted(rowId))).isEqualTo("DELETED:DELETED");
        assertThat(text("""
                SELECT content_visibility
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(revisionId))).isEqualTo("DELETED");
        assertThat(text("""
                SELECT content_visibility
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(preEvaluationRevisionId)))
                .as("ingested revision without row evaluation must be deleted")
                .isEqualTo("DELETED");
    }

    @Test
    void terminalSourceExpiryPurgesSemanticDerivedDataAndKeepsAggregate()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        UUID clusterId = UUID.randomUUID();
        seedTerminalRun(
                runId,
                "AVAILABLE",
                true,
                "clock_timestamp() - interval '1 second'"
        );
        seedSemanticClustering(
                runId,
                rowId,
                clusterId,
                "source_expires_at"
        );

        assertThatThrownBy(() -> execute("""
                DELETE FROM push_semantic_content_embeddings
                 WHERE run_id = '%s'
                """.formatted(runId)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(
                        "semantic source-derived data require "
                                + "fenced retention purge"
                );

        assertThat(repository.syncDueWork(Instant.EPOCH, 10).block().total())
                .isOne();
        ClaimedWork work = repository.claimNext(
                "retention-semantic",
                Instant.EPOCH,
                Duration.ofSeconds(30)
        ).block();

        assertThat(work).isNotNull();
        assertThat(repository.expireClaimedResource(
                work,
                Instant.EPOCH
        ).block()).isTrue();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_semantic_cluster_memberships
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_semantic_content_embeddings
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_semantic_clustering_runs
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE id = '%s'
                   AND cluster_id IS NULL
                   AND NOT (
                       display_metrics_json ?| ARRAY[
                           'semanticClusterId',
                           'semanticClusterSize',
                           'semanticUniqueContentCount',
                           'semanticNearDuplicate',
                           'semanticClusterAnalysisVersion'
                       ]
                   )
                   AND display_metrics_json ->> 'titleGraphemes' = '12'
                """.formatted(rowId))).isOne();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_evaluation_clusters
                 WHERE id = '%s'
                """.formatted(clusterId)))
                .as("aggregate cluster facts follow metadata retention")
                .isOne();
    }

    @Test
    void semanticDeadlineDivergenceRollsBackSourceExpiry()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        UUID clusterId = UUID.randomUUID();
        seedTerminalRun(
                runId,
                "AVAILABLE",
                true,
                "clock_timestamp() - interval '1 second'"
        );
        seedSemanticClustering(
                runId,
                rowId,
                clusterId,
                "source_expires_at + interval '1 day'"
        );

        assertThat(repository.syncDueWork(Instant.EPOCH, 10).block().total())
                .isOne();
        ClaimedWork work = repository.claimNext(
                "retention-semantic-mismatch",
                Instant.EPOCH,
                Duration.ofSeconds(30)
        ).block();

        assertThat(work).isNotNull();
        assertThatThrownBy(() -> repository.expireClaimedResource(
                work,
                Instant.EPOCH
        ).block()).hasMessageContaining(
                "semantic clustering retention scope or deadline diverges"
        );
        assertThat(text("""
                SELECT source_state
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isEqualTo("AVAILABLE");
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_semantic_cluster_memberships
                 WHERE run_id = '%s'
                """.formatted(runId))).isOne();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_semantic_content_embeddings
                 WHERE run_id = '%s'
                """.formatted(runId))).isOne();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_semantic_clustering_runs
                 WHERE run_id = '%s'
                """.formatted(runId))).isOne();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE id = '%s'
                   AND cluster_id = '%s'
                """.formatted(rowId, clusterId))).isOne();
    }

    @Test
    void exportArtifactExpiryClearsOnlyLocatorAndKeepsFingerprint()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        UUID exportId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        seedTerminalRun(
                runId,
                "DELETED",
                false,
                "clock_timestamp() - interval '1 second'"
        );
        execute("""
                INSERT INTO push_evaluation_exports (
                    id, project_id, run_id, requested_by, export_type,
                    status, selection_fingerprint, report_fingerprint,
                    artifact_locator, artifact_sha256, artifact_bytes,
                    row_count, download_token_hash, idempotency_key_hash,
                    created_at, completed_at, expires_at, next_attempt_at,
                    updated_at, retention_policy_version,
                    metadata_expires_at
                ) VALUES (
                    '%s', '%s', '%s', 'retention-owner', 'CORRECTED_CSV',
                    'COMPLETED', repeat('1', 64), repeat('2', 64),
                    'pushquality://projects/%s/runs/%s/exports/%s',
                    repeat('3', 64), 128, 1, repeat('4', 64),
                    repeat('5', 64), clock_timestamp() - interval '2 days',
                    clock_timestamp() - interval '1 day',
                    clock_timestamp() - interval '1 second',
                    clock_timestamp() - interval '2 days',
                    clock_timestamp() - interval '1 day',
                    'push-retention-v1',
                    clock_timestamp() + interval '364 days'
                )
                """.formatted(
                exportId,
                PROJECT_ID,
                runId,
                PROJECT_ID,
                runId,
                artifactId
        ));

        assertThat(repository.syncDueWork(Instant.EPOCH, 10).block().total())
                .isOne();
        ClaimedWork work = repository.claimNext(
                "retention-export",
                Instant.EPOCH,
                Duration.ofSeconds(30)
        ).block();
        assertThat(work).isNotNull();
        assertThat(work.exportId()).isEqualTo(exportId);
        assertThat(repository.expireClaimedResource(
                work,
                Instant.EPOCH
        ).block()).isTrue();
        assertThat(text("""
                SELECT status || ':' ||
                       (artifact_locator IS NOT NULL)::text
                  FROM push_evaluation_exports
                 WHERE id = '%s'
                """.formatted(exportId))).isEqualTo("EXPIRED:true");

        assertThat(repository.checkpoint(
                work,
                WorkPhase.ARTIFACT_DELETED,
                0,
                Instant.EPOCH,
                Duration.ofSeconds(30)
        ).block()).isTrue();
        assertThat(repository.finalizeClaimedDeletion(
                work,
                Instant.EPOCH
        ).block()).isTrue();
        assertThat(text("""
                SELECT status || ':' ||
                       (artifact_locator IS NULL)::text || ':' ||
                       report_fingerprint
                  FROM push_evaluation_exports
                 WHERE id = '%s'
                """.formatted(exportId))).isEqualTo(
                "EXPIRED:true:" + "2".repeat(64)
        );
    }

    private static UUID seedDraft(String deadlineExpression) throws SQLException {
        UUID runId = UUID.randomUUID();
        execute("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri, source_sha256,
                    source_state, retention_deadline, retention_policy_version,
                    draft_expires_at, preflight_status, status, run_type,
                    created_at, uploaded_at, updated_at
                ) VALUES (
                    '%s', '%s', 'retention-owner', 'pushquality://source/%s',
                    repeat('b', 64), 'AVAILABLE', %s, 'push-retention-v1',
                    %s, 'READY', 'UPLOADED', 'INITIAL',
                    clock_timestamp() - interval '1 day',
                    clock_timestamp() - interval '1 day',
                    clock_timestamp() - interval '1 day'
                )
                """.formatted(
                runId,
                PROJECT_ID,
                runId,
                deadlineExpression,
                deadlineExpression
        ));
        return runId;
    }

    private static void seedTerminalRun(
            UUID runId,
            String sourceState,
            boolean sourceLocator,
            String sourceDeadlineExpression
    ) throws SQLException {
        String locator = sourceLocator
                ? "'pushquality://source/" + runId + "'"
                : "NULL";
        execute("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri,
                    source_sha256, source_state, retention_deadline,
                    retention_policy_version, source_expires_at,
                    metadata_expires_at, preflight_status,
                    preflight_summary_json, column_mapping_json,
                    profile_id, profile_version, status, progress,
                    total_rows, processed_rows, total_score, verdict,
                    decision_version, created_at, uploaded_at, started_at,
                    updated_at, completed_at, run_type,
                    input_snapshot_hash, config_fingerprint
                ) VALUES (
                    '%s', '%s', 'retention-owner', %s,
                    repeat('b', 64), '%s', %s,
                    'push-retention-v1', %s,
                    clock_timestamp() + interval '365 days', 'READY',
                    '{"status":"READY","previewRows":[{"title":"secret"}]}',
                    '{
                      "schemaVersion":"push-candidate-row-v2",
                      "requiredHeaders":["push_title","push_text"],
                      "ignoredHeaders":[],
                      "columnMapping":{
                        "id":"id",
                        "insightTitle":"insight_title",
                        "insightDescription":"insight_description",
                        "pushTitle":"push_title",
                        "pushText":"push_text"
                      }
                    }',
                    '%s', 1, 'COMPLETED', 1, 1, 1, 90, 'PASS', 1,
                    clock_timestamp() - interval '2 days',
                    clock_timestamp() - interval '2 days',
                    clock_timestamp() - interval '1 day',
                    clock_timestamp() - interval '1 day',
                    clock_timestamp() - interval '1 day', 'INITIAL',
                    repeat('6', 64), repeat('7', 64)
                )
                """.formatted(
                runId,
                PROJECT_ID,
                locator,
                sourceState,
                sourceDeadlineExpression,
                sourceDeadlineExpression,
                PROFILE_ID
        ));
    }

    private static UUID seedDueExport(UUID runId) throws SQLException {
        return seedExport(
                runId,
                "clock_timestamp() - interval '1 hour'"
        );
    }

    private static void seedSemanticClustering(
            UUID runId,
            UUID rowId,
            UUID clusterId,
            String retentionDeadlineExpression
    ) throws SQLException {
        UUID originRowId = UUID.randomUUID();
        execute("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, source_state,
                    content_visibility, display_metrics_json,
                    created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 1, '%s',
                    repeat('d', 64), repeat('c', 64), 'AVAILABLE',
                    'AVAILABLE',
                    jsonb_build_object(
                        'titleGraphemes', 12,
                        'semanticClusterId', '%s',
                        'semanticClusterSize', 1,
                        'semanticUniqueContentCount', 1,
                        'semanticNearDuplicate', false,
                        'semanticClusterAnalysisVersion', 'union-find-v1'
                    ),
                    clock_timestamp() - interval '1 day',
                    clock_timestamp() - interval '1 day'
                )
                """.formatted(
                rowId,
                PROJECT_ID,
                runId,
                originRowId,
                clusterId
        ));
        execute("""
                INSERT INTO push_semantic_clustering_runs (
                    run_id, project_id, config_fingerprint, status,
                    profile_version, algorithm_version,
                    candidate_index_version, embedding_version,
                    embedding_model_digest, normalization_version,
                    threshold_version,
                    cosine_threshold, max_candidates_per_content,
                    input_fingerprint, total_rows, eligible_rows,
                    embedded_rows, clustered_rows, unique_content_count,
                    semantic_cluster_count, near_duplicate_row_count,
                    effective_variant_count, reason_counts_json,
                    completed_at, retention_deadline
                )
                SELECT '%s', '%s', repeat('7', 64), 'COMPLETED',
                       'semantic-cluster-profile-v1', 'union-find-v1',
                       'pgvector-hnsw-cosine-v1',
                       'mxbai-embed-large:1.0.0', repeat('8', 64),
                       'push-title-body-nfc-l2-v1',
                       'push-near-duplicate-ru-v1',
                       0.90000000, 32, repeat('6', 64), 1, 1, 1, 1,
                       1, 1, 0, 1.0, '{}'::jsonb, clock_timestamp(),
                       %s
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(
                runId,
                PROJECT_ID,
                retentionDeadlineExpression,
                runId
        ));
        execute("""
                INSERT INTO push_semantic_content_embeddings (
                    project_id, run_id, config_fingerprint, content_hash,
                    embedding_version, embedding_model_digest,
                    normalization_version, dimensions, retention_deadline,
                    embedding
                )
                SELECT '%s', '%s', repeat('7', 64), repeat('c', 64),
                       'mxbai-embed-large:1.0.0', repeat('8', 64),
                       'push-title-body-nfc-l2-v1', 1024, %s,
                       ARRAY(
                           SELECT 0::real
                             FROM generate_series(1, 1024)
                       )
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(
                PROJECT_ID,
                runId,
                retentionDeadlineExpression,
                runId
        ));
        execute("""
                INSERT INTO push_evaluation_clusters (
                    id, project_id, run_id, algorithm_version,
                    embedding_version, threshold_version,
                    config_fingerprint, cluster_size,
                    candidate_index_version, cosine_threshold,
                    unique_content_count, semantic_near_duplicate,
                    members_fingerprint
                ) VALUES (
                    '%s', '%s', '%s', 'union-find-v1',
                    'mxbai-embed-large:1.0.0',
                    'push-near-duplicate-ru-v1', repeat('7', 64), 1,
                    'pgvector-hnsw-cosine-v1', 0.90000000, 1, false,
                    repeat('a', 64)
                )
                """.formatted(clusterId, PROJECT_ID, runId));
        execute("""
                UPDATE push_evaluation_rows
                   SET cluster_id = '%s'
                 WHERE id = '%s'
                """.formatted(clusterId, rowId));
        execute("""
                INSERT INTO push_semantic_cluster_memberships (
                    project_id, run_id, cluster_id, row_id,
                    content_hash, semantic_near_duplicate
                ) VALUES (
                    '%s', '%s', '%s', '%s', repeat('c', 64), false
                )
                """.formatted(
                PROJECT_ID,
                runId,
                clusterId,
                rowId
        ));
    }

    private static UUID seedExport(
            UUID runId,
            String expiryExpression
    ) throws SQLException {
        UUID exportId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        String idempotencyKeyHash =
                exportId.toString().replace("-", "").repeat(2);
        execute("""
                INSERT INTO push_evaluation_exports (
                    id, project_id, run_id, requested_by, export_type,
                    status, selection_fingerprint, report_fingerprint,
                    artifact_locator, artifact_sha256, artifact_bytes,
                    row_count, download_token_hash, idempotency_key_hash,
                    created_at, completed_at, expires_at, next_attempt_at,
                    updated_at, retention_policy_version,
                    metadata_expires_at
                ) VALUES (
                    '%s', '%s', '%s', 'retention-owner', 'CORRECTED_CSV',
                    'COMPLETED', repeat('1', 64), repeat('2', 64),
                    'pushquality://projects/%s/runs/%s/exports/%s',
                    repeat('3', 64), 128, 1, repeat('4', 64),
                    '%s', clock_timestamp() - interval '2 days',
                    clock_timestamp() - interval '1 day',
                    %s,
                    clock_timestamp() - interval '2 days',
                    clock_timestamp() - interval '1 day',
                    'push-retention-v1',
                    clock_timestamp() + interval '364 days'
                )
                """.formatted(
                exportId,
                PROJECT_ID,
                runId,
                PROJECT_ID,
                runId,
                artifactId,
                idempotencyKeyHash,
                expiryExpression
        ));
        return exportId;
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static long scalar(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static Instant retentionLeaseExpiry(UUID workId)
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT lease_expires_at
                       FROM push_retention_work
                      WHERE id = '%s'
                     """.formatted(workId))) {
            assertThat(result.next()).isTrue();
            return result.getTimestamp(1).toInstant();
        }
    }

    private static String text(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }
}
