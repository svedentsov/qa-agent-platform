package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportSourceUnavailableException;
import com.svedentsov.qa.pushquality.application.PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ClaimedExport;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.CorrectedSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportJob;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportStatus;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.PushEvaluationFilter;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;
import com.svedentsov.qa.pushquality.domain.PushReportFingerprint;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.spi.Row;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.sha256;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("push-quality-postgres")
class PostgresPushExportRepositoryPostgresTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "51000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "51000000-0000-0000-0000-000000000002"
    );
    private static final Instant ACTIVE_RUN_BASE =
            Instant.now().minus(Duration.ofDays(1));

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_agent_platform_push_export")
                    .withUsername("qa")
                    .withPassword("qa");

    private static final String DIRECT_ROW_QUERY = """
            SELECT r.id, r.origin_row_id, r.initial_row_evaluation_id,
                   r.row_number, r.user_id_hmac, r.content_hash,
                   r.system_verdict, r.effective_verdict, r.quality_score,
                   r.max_severity, r.cluster_id, r.requires_human_review,
                   e.profile_version, e.rule_version,
                   e.model_capability_profile_version, e.model_fingerprint,
                   e.recommendation_policy_version,
                   r.display_metrics_json -> 'evaluatorResults'
                       AS evaluator_results,
                   COALESCE((
                       SELECT jsonb_agg(x.rule_code ORDER BY x.rule_code)
                         FROM (
                             SELECT DISTINCT f.rule_code
                               FROM push_evaluation_findings f
                              WHERE f.row_evaluation_id = e.id
                         ) x
                   ), '[]'::jsonb) AS issue_codes,
                   COALESCE((
                       SELECT jsonb_agg(f.evidence ORDER BY f.rule_code, f.id)
                         FROM push_evaluation_findings f
                        WHERE f.row_evaluation_id = e.id
                   ), '[]'::jsonb) AS evidence,
                   COALESCE((
                       SELECT jsonb_agg(x.action_code ORDER BY x.action_code)
                         FROM (
                             SELECT DISTINCT
                                    f.remediation_action_code AS action_code
                               FROM push_evaluation_findings f
                              WHERE f.row_evaluation_id = e.id
                                AND f.remediation_action_code IS NOT NULL
                         ) x
                   ), '[]'::jsonb) AS recommendation_codes,
                   e.improvement_plan_json ->> 'summary'
                       AS recommendation_summary,
                   COALESCE((
                       SELECT jsonb_agg(
                           jsonb_strip_nulls(jsonb_build_object(
                               'findingId', f.id,
                               'ruleCode', f.rule_code,
                               'status', f.remediation_status,
                               'reasonCode', f.remediation_reason_code,
                               'actionCode', f.remediation_action_code,
                               'targetFields', f.remediation_target_fields,
                               'guidance', f.remediation_guidance,
                               'constraints',
                                   f.remediation_constraints_json,
                               'requiresExternalFact',
                                   f.requires_external_fact,
                               'source', f.remediation_source,
                               'validationStatus',
                                   f.remediation_validation_status,
                               'definitionVersion',
                                   f.remediation_definition_version
                           ))
                           ORDER BY f.rule_code, f.id
                       )
                         FROM push_evaluation_findings f
                        WHERE f.row_evaluation_id = e.id
                   ), '[]'::jsonb) AS remediations
              FROM push_evaluation_rows r
              JOIN push_evaluation_runs run
                ON run.id = r.run_id
               AND run.project_id = r.project_id
               AND run.status = 'COMPLETED'
               AND run.source_state = 'AVAILABLE'
               AND run.source_expires_at > statement_timestamp()
              JOIN push_row_evaluations e
                ON e.id = r.initial_row_evaluation_id
               AND e.project_id = r.project_id
             WHERE r.project_id = :projectId
               AND r.run_id = :runId
             ORDER BY r.row_number
            """;
    private static final Method EXPORT_ROW_MAPPER = exportRowMapper();

    private static PostgresPushExportRepository repository;
    private static PostgresPushMetricQueryRepository metricRepository;
    private static DatabaseClient database;
    private static PushQualityAuditPort audit;
    private static PushQualityAuditReceiptBoundary auditReceipts;

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            PushQualityMigrationTestSupport
                    .createChatSourceBindingBaseline(statement);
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
                    VALUES ('%s', 'Push export test', 'owner-1')
                    """.formatted(PROJECT_ID));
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

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profiles (
                        id, project_id, name, version, status,
                        profile_schema_version, platform_profile, brand_policy,
                        rules_json, thresholds_json, model_capability_profile,
                        config_fingerprint, created_by
                    ) VALUES (
                        '%s', '%s', 'default', 1, 'PUBLISHED',
                        'push-evaluation-profile-v1', '{}', '{}', '{}', '{}',
                        '{}', repeat('a', 64), 'owner-1'
                    )
                    """.formatted(PROFILE_ID, PROJECT_ID));
        }

        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        audit = mock(PushQualityAuditPort.class);
        auditReceipts = mock(PushQualityAuditReceiptBoundary.class);
        when(auditReceipts.registerInCurrentTransaction(
                any(),
                any(),
                any()
        )).thenReturn(reactor.core.publisher.Mono.empty());
        when(audit.exportRequested(any())).thenReturn(reactor.core.publisher.Mono.empty());
        when(audit.exportCompleted(any())).thenReturn(reactor.core.publisher.Mono.empty());
        database = DatabaseClient.create(connectionFactory);
        R2dbcTransactionManager transactions =
                new R2dbcTransactionManager(connectionFactory);
        ObjectMapper objectMapper =
                new ObjectMapper().findAndRegisterModules();
        metricRepository = new PostgresPushMetricQueryRepository(
                database,
                transactions,
                objectMapper
        );
        repository = new PostgresPushExportRepository(
                database,
                transactions,
                objectMapper,
                audit,
                auditReceipts,
                metricRepository
        );
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void explicitSelectionIdempotencyFencingImmutabilityAndExpiryAreDurable()
            throws SQLException {
        Instant runCreatedAt = ACTIVE_RUN_BASE;
        Seed seed = seedCompletedRun(runCreatedAt);
        ExportRunContext context = repository.findCompletedRun(seed.runId()).block();

        assertThat(context).isNotNull();
        assertThat(context.projectId()).isEqualTo(PROJECT_ID);
        assertThat(context.runId()).isEqualTo(seed.runId());
        assertThat(context.decisionVersion()).isEqualTo(1);
        assertThat(context.totalRows()).isEqualTo(1);
        var exportRows = repository.loadRowPage(
                PROJECT_ID,
                seed.runId(),
                0,
                250
        ).block();
        assertThat(exportRows)
                .hasSize(1)
                .first()
                .extracting(
                        com.svedentsov.qa.pushquality.domain
                                .PushExportContracts.ExportRow::rowId
                )
                .isEqualTo(seed.rowId());
        assertThat(exportRows.getFirst().recommendationCodes())
                .containsExactly("FIX_LANGUAGE_OR_GRAMMAR");
        assertThat(exportRows.getFirst().recommendationSummary())
                .isEqualTo(
                        "Сначала: Исправьте локальную языковую "
                                + "или грамматическую проблему."
                );
        assertThat(repository.loadRowPage(
                PROJECT_ID,
                seed.runId(),
                1,
                250
        ).block()).isEmpty();

        ExportSelection explicitSelection = new ExportSelection(
                seed.rowId(),
                seed.editedEvaluationId()
        );
        List<CorrectedSelection> validated = repository
                .validateCorrectedSelections(
                        context,
                        List.of(explicitSelection)
                )
                .block();

        assertThat(validated).hasSize(1);
        assertThat(validated.getFirst().rowId()).isEqualTo(seed.rowId());
        assertThat(validated.getFirst().originRowId())
                .isEqualTo(seed.originRowId());
        assertThat(validated.getFirst().rowEvaluationId())
                .isEqualTo(seed.editedEvaluationId());
        assertThat(validated.getFirst().contentRevisionId())
                .isEqualTo(seed.editedContentRevisionId());
        assertThat(validated.getFirst().artifactId())
                .isEqualTo(seed.editedContentRevisionId());

        assertThatThrownBy(() -> repository.validateCorrectedSelections(
                        context,
                        List.of(new ExportSelection(
                                seed.rowId(),
                                seed.initialEvaluationId()
                        ))
                ).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("completed EDITED_CONTENT");

        Instant requestedAt = runCreatedAt.plusSeconds(60);
        UUID exportId = UUID.randomUUID();
        ExportJob draft = draft(
                exportId,
                seed.runId(),
                "b".repeat(64),
                "c".repeat(64),
                "d".repeat(64),
                requestedAt
        );

        clearInvocations(audit, auditReceipts);
        Instant createLowerBound = repository.databaseTime().block();
        ExportJob created = repository.createOrReplay(
                draft,
                validated,
                11L
        ).block();
        Instant createUpperBound = repository.databaseTime().block();
        assertThat(created).isNotNull();
        assertThat(created.id()).isEqualTo(exportId);
        assertThat(created.status()).isEqualTo(ExportStatus.QUEUED);
        assertThat(created.createdAt()).isBetween(
                createLowerBound,
                createUpperBound
        );
        assertThat(created.createdAt()).isNotEqualTo(requestedAt);
        assertThat(repository.loadSelections(exportId).block())
                .containsExactly(explicitSelection);
        assertThat(selectionCount(exportId)).isEqualTo(1);
        assertThat(exportOperationGeneration(exportId)).isEqualTo(11L);

        ExportJob replayDraft = draft(
                UUID.randomUUID(),
                seed.runId(),
                draft.selectionFingerprint(),
                draft.downloadTokenHash(),
                draft.idempotencyKeyHash(),
                requestedAt.plusSeconds(1)
        );
        ExportJob replayed = repository.createOrReplay(
                replayDraft,
                validated,
                11L
        ).block();
        assertThat(replayed).isNotNull();
        assertThat(replayed.id()).isEqualTo(exportId);
        assertThat(selectionCount(exportId)).isEqualTo(1);
        verify(audit, times(1)).exportRequested(any());
        verify(auditReceipts, times(1)).registerInCurrentTransaction(
                eq(PushQualityAuditReceiptBoundary.Event.EXPORT_REQUESTED),
                eq(exportId),
                eq(created.createdAt())
        );
        assertThatThrownBy(() -> repository.createOrReplay(
                        replayDraft,
                        validated,
                        12L
                ).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("another export operation");

        ExportJob conflictingDraft = draft(
                UUID.randomUUID(),
                seed.runId(),
                "e".repeat(64),
                draft.downloadTokenHash(),
                draft.idempotencyKeyHash(),
                requestedAt.plusSeconds(2)
        );
        assertThatThrownBy(() -> repository.createOrReplay(
                        conflictingDraft,
                        validated,
                        11L
                ).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Idempotency-Key");
        assertThat(selectionCount(exportId)).isEqualTo(1);
        var readySnapshot = repository.queueSnapshot().block();
        assertThat(readySnapshot).isNotNull();
        assertThat(readySnapshot.depth()).isOne();
        assertThat(readySnapshot.oldestReadyAge())
                .isGreaterThanOrEqualTo(Duration.ZERO);

        ClaimedExport firstClaim = repository.claimNext(
                "export-worker-a",
                requestedAt,
                Duration.ofMinutes(1)
        ).block();
        assertThat(firstClaim).isNotNull();
        assertThat(firstClaim.job().id()).isEqualTo(exportId);
        assertThat(firstClaim.job().attemptCount()).isEqualTo(1);
        assertThat(firstClaim.abandonedArtifactId()).isNull();
        assertThat(repository.queueSnapshot().block().depth()).isZero();

        Instant initialLeaseExpiry = exportLeaseExpiry(exportId);
        assertThat(repository.renewLease(
                firstClaim,
                requestedAt.plusSeconds(30),
                Duration.ofSeconds(1)
        ).block()).isTrue();
        assertThat(exportLeaseExpiry(exportId))
                .isAfterOrEqualTo(initialLeaseExpiry);
        assertThat(repository.claimNext(
                "export-worker-b",
                requestedAt.plusSeconds(61),
                Duration.ofMinutes(1)
        ).block()).isNull();
        expireLease(exportId);
        assertThat(repository.queueSnapshot().block().depth()).isOne();

        StoredArtifact expiredLeaseArtifact = new StoredArtifact(
                "pushquality://projects/" + PROJECT_ID + "/runs/"
                        + seed.runId() + "/exports/" + firstClaim.leaseToken(),
                "0".repeat(64),
                64
        );
        Instant renewedLeaseExpiry = requestedAt.plusSeconds(90);
        assertThat(repository.complete(
                firstClaim,
                expiredLeaseArtifact,
                "0".repeat(64),
                1,
                Map.of(),
                renewedLeaseExpiry,
                renewedLeaseExpiry.plus(Duration.ofHours(24))
        ).block()).isFalse();
        assertThat(repository.retry(
                firstClaim,
                "TRANSIENT_STORAGE_FAILURE",
                renewedLeaseExpiry.plusSeconds(30),
                renewedLeaseExpiry
        ).block()).isFalse();
        assertThat(repository.fail(
                firstClaim,
                "ARTIFACT_GENERATION_FAILED",
                renewedLeaseExpiry
        ).block()).isFalse();
        verify(audit, times(0)).exportCompleted(any());

        ClaimedExport replacementClaim = repository.claimNext(
                "export-worker-b",
                requestedAt.plusSeconds(91),
                Duration.ofMinutes(1)
        ).block();
        assertThat(replacementClaim).isNotNull();
        assertThat(replacementClaim.job().id()).isEqualTo(exportId);
        assertThat(replacementClaim.job().attemptCount()).isEqualTo(2);
        assertThat(replacementClaim.leaseToken())
                .isNotEqualTo(firstClaim.leaseToken());
        assertThat(replacementClaim.abandonedArtifactId())
                .isEqualTo(firstClaim.leaseToken());
        assertThat(repository.queueSnapshot().block().depth()).isZero();

        StoredArtifact staleArtifact = new StoredArtifact(
                "pushquality://projects/" + PROJECT_ID + "/runs/"
                        + seed.runId() + "/exports/" + firstClaim.leaseToken(),
                "f".repeat(64),
                128
        );
        assertThat(repository.complete(
                firstClaim,
                staleArtifact,
                "1".repeat(64),
                1,
                Map.of("schemaVersion", "push-export-manifest-v1"),
                requestedAt.plusSeconds(92),
                requestedAt.plus(Duration.ofHours(24))
        ).block()).isFalse();
        verify(audit, times(0)).exportCompleted(any());

        StoredArtifact committedArtifact = new StoredArtifact(
                "pushquality://projects/" + PROJECT_ID + "/runs/"
                        + seed.runId() + "/exports/"
                        + replacementClaim.leaseToken(),
                "2".repeat(64),
                256
        );
        Instant completedAt = requestedAt.plusSeconds(93);
        Instant expiresAt = completedAt.plus(Duration.ofHours(24));
        Instant completionLowerBound = repository.databaseTime().block();
        assertThat(repository.complete(
                replacementClaim,
                committedArtifact,
                "3".repeat(64),
                1,
                Map.of(
                        "schemaVersion", "push-export-manifest-v1",
                        "decisionVersion", 1
                ),
                completedAt,
                expiresAt
        ).block()).isTrue();
        Instant completionUpperBound = repository.databaseTime().block();
        verify(audit, times(1)).exportCompleted(any());

        ExportJob completed = repository.findById(exportId).block();
        assertThat(completed).isNotNull();
        assertThat(completed.status()).isEqualTo(ExportStatus.COMPLETED);
        assertThat(completed.reportFingerprint()).isEqualTo("3".repeat(64));
        assertThat(completed.artifactSha256()).isEqualTo("2".repeat(64));
        assertThat(completed.artifactBytes()).isEqualTo(256);
        assertThat(completed.rowCount()).isEqualTo(1);
        assertThat(completed.manifestMetadata())
                .containsEntry("schemaVersion", "push-export-manifest-v1")
                .containsEntry("decisionVersion", 1);
        assertThat(completed.attemptCount()).isEqualTo(2);
        assertThat(completed.completedAt()).isBetween(
                completionLowerBound,
                completionUpperBound
        );
        assertThat(completed.expiresAt())
                .isEqualTo(completed.completedAt().plus(Duration.ofHours(24)));

        assertThatThrownBy(() -> mutateCompletedArtifactHash(exportId))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("completed push evaluation export is immutable");
        assertThat(repository.findExpiredCompleted(
                Instant.parse("2099-01-01T00:00:00Z"),
                10
        ).block()).isEmpty();
        assertThat(repository.markExpired(
                exportId,
                Instant.parse("2099-01-01T00:00:00Z")
        ).block()).isFalse();
    }

    @Test
    void filteredExportRowsUseTheSharedIndexedSnapshotSelection()
            throws SQLException {
        Seed seed = seedCompletedRun(
                ACTIVE_RUN_BASE.plus(Duration.ofMinutes(30))
        );
        var source = metricRepository.loadSource(
                PROJECT_ID,
                seed.runId()
        ).block();
        assertThat(source).isNotNull();
        PushEvaluationFilter passing = new PushEvaluationFilter(
                List.of("PASS"),
                List.of("PASS"),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );
        SnapshotSelection selection = new SnapshotSelection(
                PROJECT_ID,
                seed.runId(),
                source.decisionVersion(),
                source.reviewCutoff(),
                source.dataWatermark(),
                source.configFingerprint(),
                passing,
                passing.fingerprint(),
                sha256("filtered-export-token"),
                1,
                true
        );

        var rows = repository.loadRowPage(selection, 0, 250).block();

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().rowId()).isEqualTo(seed.rowId());
        assertThat(rows.getFirst().systemVerdict()).isEqualTo("PASS");
        assertThat(rows.getFirst().effectiveVerdict()).isEqualTo("PASS");

        PushEvaluationFilter blocked = new PushEvaluationFilter(
                List.of("BLOCK"),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );
        SnapshotSelection emptySelection = new SnapshotSelection(
                PROJECT_ID,
                seed.runId(),
                source.decisionVersion(),
                source.reviewCutoff(),
                source.dataWatermark(),
                source.configFingerprint(),
                blocked,
                blocked.fingerprint(),
                sha256("empty-filtered-export-token"),
                0,
                true
        );
        assertThat(repository.loadRowPage(
                emptySelection,
                0,
                250
        ).block()).isEmpty();
    }

    @Test
    void canonicalProjectionMatchesDirectRowsAggregatesAndReportFingerprint()
            throws SQLException {
        Seed seed = seedCompletedRun(
                ACTIVE_RUN_BASE.plus(Duration.ofMinutes(40))
        );
        ExportRunContext context = repository.findCompletedRun(
                seed.runId()
        ).block();
        assertThat(context).isNotNull();

        List<ExportRow> directRows = database.sql(DIRECT_ROW_QUERY)
                .bind("projectId", PROJECT_ID)
                .bind("runId", seed.runId())
                .map((row, metadata) -> mapDirectRow(row))
                .all()
                .collectList()
                .block();
        List<ExportRow> canonicalRows = repository.loadRowPage(
                PROJECT_ID,
                seed.runId(),
                0,
                250
        ).block();

        assertThat(canonicalRows)
                .extracting(ExportRow::rowId)
                .containsExactlyElementsOf(
                        directRows.stream().map(ExportRow::rowId).toList()
                );
        assertThat(aggregate(canonicalRows)).isEqualTo(aggregate(directRows));
        assertThat(canonicalRows).containsExactlyElementsOf(directRows);

        String selectionFingerprint =
                PushReportFingerprint.selectionFingerprint(
                        PROJECT_ID,
                        seed.runId(),
                        List.of()
                );
        String directFingerprint = PushReportFingerprint.reportFingerprint(
                ExportType.ANNOTATED_CSV,
                context,
                directRows,
                List.of(),
                selectionFingerprint
        );
        String canonicalFingerprint = PushReportFingerprint.reportFingerprint(
                ExportType.ANNOTATED_CSV,
                context,
                canonicalRows,
                List.of(),
                selectionFingerprint
        );
        assertThat(canonicalFingerprint)
                .matches("[0-9a-f]{64}")
                .isEqualTo(directFingerprint);
    }

    @Test
    void tombstoneIsAuditOnlyAcrossMetricTrendAndExportProductReads()
            throws SQLException {
        Instant createdAt = ACTIVE_RUN_BASE.plus(Duration.ofMinutes(45));
        Seed seed = seedCompletedRun(createdAt);

        assertThat(metricRepository.loadSource(
                PROJECT_ID,
                seed.runId()
        ).block()).isNotNull();
        assertThat(metricRepository.loadTrendSources(
                PROJECT_ID,
                null,
                createdAt.minusSeconds(1),
                createdAt.plus(Duration.ofDays(1))
        ).block()).extracting(value -> value.runId())
                .contains(seed.runId());
        assertThat(metricRepository.loadTrendSources(
                PROJECT_ID,
                null,
                createdAt.minusSeconds(1),
                createdAt.plus(Duration.ofDays(1)),
                "V1"
        ).block()).extracting(value -> value.runId())
                .contains(seed.runId());
        assertThatThrownBy(() -> metricRepository.loadTrendSources(
                PROJECT_ID,
                null,
                createdAt.minusSeconds(1),
                createdAt.plus(Duration.ofDays(1)),
                "V3"
        ).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Push audit API version must be V1");
        assertThat(repository.findCompletedRun(seed.runId()).block())
                .isNotNull();
        assertThat(repository.loadRowPage(
                PROJECT_ID,
                seed.runId(),
                0,
                250
        ).block()).extracting(value -> value.rowId())
                .containsExactly(seed.rowId());

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(statement.executeUpdate("""
                    UPDATE push_evaluation_runs
                       SET deleted_at = clock_timestamp(),
                           deleted_by = 'owner-1'
                     WHERE id = '%s'
                    """.formatted(seed.runId()))).isEqualTo(1);
            try (ResultSet rows = statement.executeQuery("""
                    SELECT count(*)
                      FROM push_evaluation_runs
                     WHERE id = '%s'
                       AND deleted_at IS NOT NULL
                    """.formatted(seed.runId()))) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getLong(1)).isOne();
            }
        }

        assertThat(metricRepository.loadSource(
                PROJECT_ID,
                seed.runId()
        ).blockOptional()).isEmpty();
        assertThat(metricRepository.loadTrendSources(
                PROJECT_ID,
                null,
                createdAt.minusSeconds(1),
                createdAt.plus(Duration.ofDays(1))
        ).block()).extracting(value -> value.runId())
                .doesNotContain(seed.runId());
        assertThat(repository.findCompletedRun(
                seed.runId()
        ).blockOptional()).isEmpty();
        assertThat(repository.loadRowPage(
                PROJECT_ID,
                seed.runId(),
                0,
                250
        ).block()).isEmpty();
    }

    @Test
    void canonicalAuditFailureRollsBackExportCreationAndCompletion()
            throws SQLException {
        Instant runCreatedAt = ACTIVE_RUN_BASE.plus(Duration.ofHours(1));
        Seed seed = seedCompletedRun(runCreatedAt);
        ExportRunContext context = repository.findCompletedRun(seed.runId()).block();
        assertThat(context).isNotNull();
        List<CorrectedSelection> selections = repository
                .validateCorrectedSelections(
                        context,
                        List.of(new ExportSelection(
                                seed.rowId(),
                                seed.editedEvaluationId()
                        ))
                )
                .block();
        assertThat(selections).hasSize(1);

        Instant requestedAt = runCreatedAt.plusSeconds(60);
        UUID rolledBackExportId = UUID.randomUUID();
        ExportJob rolledBackDraft = draft(
                rolledBackExportId,
                seed.runId(),
                "a".repeat(64),
                "b".repeat(64),
                "c".repeat(64),
                requestedAt
        );
        when(audit.exportRequested(any())).thenReturn(reactor.core.publisher.Mono.error(
                new IllegalStateException("audit outbox unavailable")
        ));
        try {
            assertThatThrownBy(() -> repository.createOrReplay(
                            rolledBackDraft,
                            selections
                    ).block())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("audit outbox unavailable");
        } finally {
            when(audit.exportRequested(any()))
                    .thenReturn(reactor.core.publisher.Mono.empty());
        }
        assertThat(repository.findById(rolledBackExportId).block()).isNull();
        assertThat(selectionCount(rolledBackExportId)).isZero();

        UUID completionExportId = UUID.randomUUID();
        ExportJob completionDraft = draft(
                completionExportId,
                seed.runId(),
                "d".repeat(64),
                "e".repeat(64),
                "f".repeat(64),
                requestedAt.plusSeconds(1)
        );
        repository.createOrReplay(completionDraft, selections).block();
        ClaimedExport claimed = repository.claimNext(
                "audit-rollback-worker",
                requestedAt.plusSeconds(2),
                Duration.ofMinutes(1)
        ).block();
        assertThat(claimed).isNotNull();
        assertThat(claimed.job().id()).isEqualTo(completionExportId);
        StoredArtifact artifact = new StoredArtifact(
                "pushquality://projects/" + PROJECT_ID + "/runs/"
                        + seed.runId() + "/exports/" + claimed.leaseToken(),
                "1".repeat(64),
                64
        );
        when(audit.exportCompleted(any())).thenReturn(reactor.core.publisher.Mono.error(
                new IllegalStateException("audit outbox unavailable")
        ));
        try {
            assertThatThrownBy(() -> repository.complete(
                            claimed,
                            artifact,
                            "2".repeat(64),
                            1,
                            Map.of(),
                            requestedAt.plusSeconds(3),
                            requestedAt.plus(Duration.ofHours(24))
                    ).block())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("audit outbox unavailable");
        } finally {
            when(audit.exportCompleted(any()))
                    .thenReturn(reactor.core.publisher.Mono.empty());
        }
        ExportJob unchanged = repository.findById(completionExportId).block();
        assertThat(unchanged).isNotNull();
        assertThat(unchanged.status()).isEqualTo(ExportStatus.RUNNING);
        assertThat(unchanged.reportFingerprint()).isNull();
        assertThat(unchanged.artifactLocator()).isNull();
        assertThat(unchanged.leaseToken()).isEqualTo(claimed.leaseToken());
    }

    @Test
    void cleanupLagCannotExposeSourceOrCommitAnExportPastDatabaseDeadline()
            throws SQLException {
        Seed seed = seedCompletedRun(
                ACTIVE_RUN_BASE.plus(Duration.ofMinutes(90))
        );
        ExportRunContext live = repository.findCompletedRun(seed.runId()).block();
        assertThat(live).isNotNull();
        assertThat(live.sourceAvailable()).isTrue();
        ExportSelection selection = new ExportSelection(
                seed.rowId(),
                seed.editedEvaluationId()
        );
        List<CorrectedSelection> validated = repository
                .validateCorrectedSelections(live, List.of(selection))
                .block();
        UUID exportId = UUID.randomUUID();
        ExportJob created = repository.createOrReplay(
                draft(
                        exportId,
                        seed.runId(),
                        "1".repeat(64),
                        "2".repeat(64),
                        "3".repeat(64),
                        Instant.parse("2099-01-01T00:00:00Z")
                ),
                validated
        ).block();
        assertThat(created).isNotNull();
        ClaimedExport claimed = repository.claimNext(
                "deadline-worker",
                Instant.parse("1900-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block();
        assertThat(claimed).isNotNull();
        assertThat(claimed.job().id()).isEqualTo(exportId);

        expireRunSource(seed.runId());

        ExportRunContext expired = repository.findCompletedRun(
                seed.runId()
        ).block();
        assertThat(expired).isNotNull();
        assertThat(expired.sourceAvailable()).isFalse();
        assertThat(repository.findById(exportId).block().status())
                .isEqualTo(ExportStatus.EXPIRED);
        assertThat(repository.loadRowPage(
                PROJECT_ID,
                seed.runId(),
                0,
                250
        ).block()).isEmpty();
        assertThatThrownBy(() -> repository.validateCorrectedSelections(
                        live,
                        List.of(selection)
                ).block())
                .isInstanceOf(ExportSourceUnavailableException.class);
        assertThatThrownBy(() -> repository.createOrReplay(
                        draft(
                                UUID.randomUUID(),
                                seed.runId(),
                                "4".repeat(64),
                                "5".repeat(64),
                                "6".repeat(64),
                                Instant.parse("1900-01-01T00:00:00Z")
                        ),
                        validated
                ).block())
                .isInstanceOf(ExportSourceUnavailableException.class);

        StoredArtifact artifact = new StoredArtifact(
                "pushquality://projects/" + PROJECT_ID + "/runs/"
                        + seed.runId() + "/exports/" + claimed.leaseToken(),
                "7".repeat(64),
                64
        );
        assertThat(repository.complete(
                claimed,
                artifact,
                "8".repeat(64),
                1,
                Map.of(),
                Instant.parse("2099-01-01T00:00:00Z"),
                Instant.parse("2099-01-02T00:00:00Z")
        ).block()).isFalse();
        assertThat(repository.fail(
                claimed,
                "SOURCE_EXPIRED",
                Instant.parse("1900-01-01T00:00:00Z")
        ).block()).isTrue();
    }

    private static ExportJob draft(
            UUID exportId,
            UUID runId,
            String selectionFingerprint,
            String downloadTokenHash,
            String idempotencyKeyHash,
            Instant createdAt
    ) {
        return new ExportJob(
                exportId,
                PROJECT_ID,
                runId,
                "owner-1",
                ExportType.CORRECTED_CSV,
                ExportStatus.QUEUED,
                selectionFingerprint,
                null,
                null,
                null,
                0,
                0,
                downloadTokenHash,
                idempotencyKeyHash,
                null,
                Map.of(),
                0,
                null,
                null,
                null,
                createdAt,
                null,
                null
        );
    }

    private static Seed seedCompletedRun(Instant createdAt) throws SQLException {
        UUID runId = UUID.randomUUID();
        UUID originRowId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        UUID initialContentRevisionId = UUID.randomUUID();
        UUID editedContentRevisionId = UUID.randomUUID();
        UUID initialEvaluationId = UUID.randomUUID();
        UUID editedEvaluationId = UUID.randomUUID();
        UUID findingId = UUID.randomUUID();
        Instant uploadedAt = createdAt.plusSeconds(1);
        Instant startedAt = uploadedAt.plusSeconds(1);
        Instant completedAt = startedAt.plusSeconds(10);

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, source_artifact_uri,
                        source_sha256, source_state, retention_deadline,
                        draft_expires_at, source_expires_at,
                        metadata_expires_at, retention_policy_version,
                        preflight_status, preflight_summary_json,
                        column_mapping_json, profile_id, profile_version,
                        status, progress, total_rows, processed_rows,
                        partial_failure_count, total_score, verdict,
                        decision_version, created_at, uploaded_at, started_at,
                        updated_at, completed_at, run_type, input_snapshot_hash,
                        config_fingerprint, version
                    ) VALUES (
                        '%s', '%s', 'owner-1',
                        'pushquality://projects/%s/runs/%s/source',
                        repeat('4', 64), 'AVAILABLE', '%s',
                        NULL, '%s', '%s', 'push-retention-v1',
                        'READY', '{}',
                        '{"userId":"user_id","title":"title","description":"description"}',
                        '%s', 1, 'COMPLETED', 1, 1, 1, 0, 91, 'PASS', 1,
                        '%s', '%s', '%s', '%s', '%s', 'INITIAL',
                        repeat('5', 64), repeat('6', 64), 1
                    )
                    """.formatted(
                    runId,
                    PROJECT_ID,
                    PROJECT_ID,
                    runId,
                    completedAt.plus(Duration.ofDays(7)),
                    completedAt.plus(Duration.ofDays(7)),
                    completedAt.plus(Duration.ofDays(365)),
                    PROFILE_ID,
                    createdAt,
                    uploadedAt,
                    startedAt,
                    completedAt,
                    completedAt
            ));
            statement.executeUpdate("""
                    INSERT INTO push_content_revisions (
                        id, project_id, origin_row_id, content_hash,
                        encrypted_artifact_locator, content_visibility,
                        created_by, created_at, retention_deadline
                    ) VALUES (
                        '%s', '%s', '%s', repeat('7', 64),
                        'pushquality://projects/%s/runs/%s/content/%s',
                        'AVAILABLE', 'owner-1', '%s', '%s'
                    )
                    """.formatted(
                    initialContentRevisionId,
                    PROJECT_ID,
                    originRowId,
                    PROJECT_ID,
                    runId,
                    initialContentRevisionId,
                    startedAt,
                    completedAt.plus(Duration.ofDays(7))
            ));
            statement.executeUpdate("""
                    INSERT INTO push_content_revisions (
                        id, project_id, origin_row_id,
                        parent_content_revision_id, content_hash,
                        encrypted_artifact_locator, content_visibility,
                        created_by, created_at, retention_deadline
                    ) VALUES (
                        '%s', '%s', '%s', '%s', repeat('8', 64),
                        'pushquality://projects/%s/runs/%s/content/%s',
                        'AVAILABLE', 'owner-1', '%s', '%s'
                    )
                    """.formatted(
                    editedContentRevisionId,
                    PROJECT_ID,
                    originRowId,
                    initialContentRevisionId,
                    PROJECT_ID,
                    runId,
                    editedContentRevisionId,
                    startedAt.plusSeconds(2),
                    completedAt.plus(Duration.ofDays(7))
            ));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_rows (
                        id, project_id, run_id, row_number, origin_row_id,
                        user_id_hmac, content_hash, system_verdict,
                        effective_verdict, quality_score, max_severity,
                        requires_human_review, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', '%s', 1, '%s', repeat('9', 64),
                        repeat('7', 64), 'PASS', 'PASS', 91, 'LOW', false,
                        '%s', '%s'
                    )
                    """.formatted(
                    rowId,
                    PROJECT_ID,
                    runId,
                    originRowId,
                    startedAt,
                    completedAt
            ));
            statement.executeUpdate(rowEvaluationInsert(
                    initialEvaluationId,
                    runId,
                    rowId,
                    originRowId,
                    null,
                    initialContentRevisionId,
                    1,
                    "BATCH_INITIAL",
                    true,
                    findingId,
                    stableTestHash(initialEvaluationId),
                    startedAt,
                    startedAt.plusSeconds(3)
            ));
            statement.executeUpdate(rowEvaluationInsert(
                    editedEvaluationId,
                    runId,
                    rowId,
                    originRowId,
                    initialEvaluationId,
                    editedContentRevisionId,
                    2,
                    "EDITED_CONTENT",
                    false,
                    null,
                    stableTestHash(editedEvaluationId),
                    startedAt.plusSeconds(2),
                    startedAt.plusSeconds(4)
            ));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_findings (
                        id, project_id, run_id, row_id,
                        row_evaluation_id, rule_code, severity,
                        verification_status,
                        evidence, details_json, source, rule_version,
                        remediation_status, remediation_action_code,
                        remediation_target_fields, remediation_guidance,
                        remediation_constraints_json,
                        requires_external_fact, remediation_source,
                        remediation_validation_status,
                        remediation_definition_version, created_at
                    ) VALUES (
                        '%s', '%s', '%s', '%s', '%s',
                        'GRAMMAR', 'LOW', 'NOT_REQUIRED',
                        '[]', '{}', 'DETERMINISTIC',
                        'grammar-v1', 'AVAILABLE',
                        'FIX_LANGUAGE_OR_GRAMMAR', '["title"]',
                        'Исправьте локальную языковую или грамматическую проблему.',
                        '["DO_NOT_AUTO_APPLY"]', FALSE,
                        'RULE_TEMPLATE', 'VALIDATED',
                        'push-remediation-v1', '%s'
                    )
                    """.formatted(
                    findingId,
                    PROJECT_ID,
                    runId,
                    rowId,
                    initialEvaluationId,
                    startedAt.plusSeconds(3)
            ));
            statement.executeUpdate("""
                    UPDATE push_evaluation_rows
                       SET initial_row_evaluation_id = '%s',
                           latest_row_evaluation_id = '%s'
                     WHERE id = '%s'
                    """.formatted(
                    initialEvaluationId,
                    editedEvaluationId,
                    rowId
            ));
        }
        return new Seed(
                runId,
                originRowId,
                rowId,
                initialEvaluationId,
                editedEvaluationId,
                editedContentRevisionId
        );
    }

    private static String rowEvaluationInsert(
            UUID evaluationId,
            UUID runId,
            UUID rowId,
            UUID originRowId,
            UUID parentEvaluationId,
            UUID contentRevisionId,
            int revisionNumber,
            String trigger,
            boolean contributes,
            UUID findingId,
            String idempotencyHash,
            Instant createdAt,
            Instant completedAt
    ) {
        String parent = parentEvaluationId == null
                ? "NULL"
                : "'" + parentEvaluationId + "'";
        String improvementPlan = findingId == null
                ? """
                jsonb_build_object(
                    'status', 'NOT_APPLICABLE',
                    'reasonCode', 'NO_ACTION_REQUIRED',
                    'summary', NULL,
                    'orderedFindingIds', '[]'::jsonb,
                    'generatedRewriteAvailable', FALSE,
                    'definitionVersion', 'push-remediation-v1'
                )
                """
                : """
                jsonb_build_object(
                    'status', 'AVAILABLE',
                    'reasonCode', NULL,
                    'summary',
                    'Сначала: Исправьте локальную языковую или грамматическую проблему.',
                    'orderedFindingIds', jsonb_build_array('%s'),
                    'generatedRewriteAvailable', FALSE,
                    'definitionVersion', 'push-remediation-v1'
                )
                """.formatted(findingId);
        return """
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, parent_row_evaluation_id,
                    content_revision_id, revision_number, trigger, status,
                    contributes_to_batch_verdict, system_verdict,
                    quality_score, max_severity, semantic_state,
                    profile_version, rule_version,
                    model_capability_profile_version, model_fingerprint,
                    recommendation_policy_version, improvement_plan_json,
                    evaluation_fingerprint, semantic_cache_policy,
                    cache_status, attempt_count, version,
                    idempotency_key_hash, command_reason,
                    created_by, created_at,
                    started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', %s, '%s',
                    %d, '%s', 'COMPLETED', %s, 'PASS', 91, 'LOW',
                    'NOT_REQUESTED', 1, 'push-rules-v1',
                    'push-model-capability-v1', repeat('c', 64),
                    'push-remediation-v1', %s, repeat('d', 64),
                    'ALLOW_REUSE', 'MISS', 1, 1, '%s',
                    'EXPORT_TEST_FIXTURE', 'owner-1', '%s', '%s', '%s'
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                runId,
                runId,
                rowId,
                originRowId,
                parent,
                contentRevisionId,
                revisionNumber,
                trigger,
                contributes,
                improvementPlan,
                idempotencyHash,
                createdAt,
                createdAt,
                completedAt
        );
    }

    private static String stableTestHash(UUID value) {
        String compact = value.toString().replace("-", "");
        return compact + compact;
    }

    private static long selectionCount(UUID exportId) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT count(*)
                       FROM push_evaluation_export_selections
                      WHERE export_id = '%s'
                     """.formatted(exportId))) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static long exportOperationGeneration(UUID exportId)
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT operation_generation
                       FROM push_evaluation_exports
                      WHERE id = '%s'
                     """.formatted(exportId))) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static Instant exportLeaseExpiry(UUID exportId)
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT lease_expires_at
                       FROM push_evaluation_exports
                      WHERE id = '%s'
                     """.formatted(exportId))) {
            assertThat(result.next()).isTrue();
            return result.getTimestamp(1).toInstant();
        }
    }

    private static ParityAggregate aggregate(List<ExportRow> rows) {
        Map<String, Long> systemVerdicts = rows.stream().collect(
                Collectors.groupingBy(
                        ExportRow::systemVerdict,
                        Collectors.counting()
                )
        );
        Map<String, Long> effectiveVerdicts = rows.stream().collect(
                Collectors.groupingBy(
                        ExportRow::effectiveVerdict,
                        Collectors.counting()
                )
        );
        BigDecimal scoreTotal = rows.stream()
                .map(ExportRow::qualityScore)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .stripTrailingZeros();
        return new ParityAggregate(
                rows.size(),
                Map.copyOf(systemVerdicts),
                Map.copyOf(effectiveVerdicts),
                scoreTotal
        );
    }

    private static ExportRow mapDirectRow(Row row) {
        try {
            return (ExportRow) EXPORT_ROW_MAPPER.invoke(repository, row);
        } catch (IllegalAccessException exception) {
            throw new IllegalStateException(
                    "Could not access the export row mapper",
                    exception
            );
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException(
                    "Legacy export row mapping failed",
                    cause
            );
        }
    }

    private static Method exportRowMapper() {
        try {
            Method method = PostgresPushExportRepository.class
                    .getDeclaredMethod("mapExportRow", Row.class);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static void expireLease(UUID exportId) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(statement.executeUpdate("""
                    UPDATE push_evaluation_exports
                       SET lease_expires_at = clock_timestamp()
                           - interval '1 second'
                     WHERE id = '%s'
                       AND status = 'RUNNING'
                    """.formatted(exportId))).isEqualTo(1);
        }
    }

    private static void expireRunSource(UUID runId) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(statement.executeUpdate("""
                    WITH deadline AS MATERIALIZED (
                        SELECT clock_timestamp() - interval '1 second'
                                   AS expired_at
                    )
                    UPDATE push_evaluation_runs
                       SET source_expires_at = deadline.expired_at,
                           retention_deadline = deadline.expired_at
                      FROM deadline
                     WHERE id = '%s'
                       AND source_state = 'AVAILABLE'
                    """.formatted(runId))).isEqualTo(1);
        }
    }

    private static void mutateCompletedArtifactHash(UUID exportId)
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    UPDATE push_evaluation_exports
                       SET artifact_sha256 = repeat('f', 64)
                     WHERE id = '%s'
                    """.formatted(exportId));
        }
    }

    private static void mutateExpiredFingerprint(UUID exportId)
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    UPDATE push_evaluation_exports
                       SET report_fingerprint = repeat('9', 64)
                     WHERE id = '%s'
                    """.formatted(exportId));
        }
    }

    private static void deleteExpired(UUID exportId) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    DELETE FROM push_evaluation_exports
                     WHERE id = '%s'
                    """.formatted(exportId));
        }
    }

    private record Seed(
            UUID runId,
            UUID originRowId,
            UUID rowId,
            UUID initialEvaluationId,
            UUID editedEvaluationId,
            UUID editedContentRevisionId
    ) {
    }

    private record ParityAggregate(
            int rowCount,
            Map<String, Long> systemVerdicts,
            Map<String, Long> effectiveVerdicts,
            BigDecimal scoreTotal
    ) {
    }
}
