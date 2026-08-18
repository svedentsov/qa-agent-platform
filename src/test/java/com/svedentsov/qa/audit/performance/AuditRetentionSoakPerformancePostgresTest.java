package com.svedentsov.qa.audit.performance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.Ports;
import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.application.AuditOperationsMetrics;
import com.svedentsov.qa.audit.application.AuditRetentionDryRunRequest;
import com.svedentsov.qa.audit.application.AuditRetentionEventProjector;
import com.svedentsov.qa.audit.application.AuditRetentionManifest;
import com.svedentsov.qa.audit.application.AuditRetentionPurgeReceipt;
import com.svedentsov.qa.audit.application.AuditRetentionPurgeRequest;
import com.svedentsov.qa.audit.application.AuditRetentionService;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.infrastructure.AuditRetentionRepository;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditEventStore;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditQueryRepository;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.pool.ConnectionPoolConfiguration;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Opt-in, repository-defined synthetic profile for load-profile gaps that are intentionally
 * excluded from the short CI performance gate: bounded retention batches during temporal
 * concurrent co-load from production-path reads/writes over independent event sets, exact
 * high-cardinality filters, and first-pass versus warmed PostgreSQL shared-buffer measurements.
 *
 * <p>This is not an approved stage soak or a production measurement. A controlled container
 * restart before every first-pass query clears PostgreSQL shared buffers, but the Docker host
 * page cache is not controlled. The co-load result is not a lock-contention or same-row
 * contention benchmark.</p>
 */
@EnabledIfSystemProperty(named = "audit.retention.soak.enabled", matches = "true")
class AuditRetentionSoakPerformancePostgresTest {

    private static final String IMAGE = "postgres:16-alpine";
    private static final String RUNTIME_PASSWORD = "audit-retention-soak-runtime";
    private static final String QUERY_PASSWORD = "audit-retention-soak-query";
    private static final String RETENTION_PASSWORD = "audit-retention-soak-operator";
    private static final String ONLINE_SOURCE = "audit_soak_seed";
    private static final String EXPIRED_SOURCE = "audit_soak_retention";
    private static final String LIVE_SOURCE = "audit_soak_live";
    private static final String RETENTION_CLASS = "SYSTEM_OPERATION";
    private static final String OPERATOR_ID = "synthetic-retention-operator";
    private static final int RETENTION_BATCHES = 4;
    private static final long FILTER_ANCHOR = 543_210L;
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final AuditAuthorizedScope SCOPE = AuditAuthorizedScope.instanceAdmin(
            "synthetic-performance-admin", List.of("AUDIT_VIEW")
    );
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(IMAGE)
            .withDatabaseName("qa_agent_platform_audit_retention_soak")
            .withUsername("qa")
            .withPassword("qa");

    private static Profile profile;
    private static ConnectionPool runtimePool;
    private static ConnectionPool queryPool;
    private static ConnectionPool retentionPool;
    private static AuditEventFactory eventFactory;
    private static PostgresAuditEventStore eventStore;
    private static PostgresAuditQueryRepository queryRepository;
    private static AuditRetentionService retentionService;
    private static PendingEvidence pendingEvidence;
    private static volatile int currentMappedPostgresPort;

    @BeforeAll
    static void setUpDatabase() throws Exception {
        profile = Profile.fromSystemProperties();
        POSTGRES.start();
        refreshMappedPostgresPortAfterStart();
        try (Connection connection = ownerConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime LOGIN PASSWORD '" + RUNTIME_PASSWORD + "'");
            statement.execute("CREATE ROLE qa_audit_query LOGIN PASSWORD '" + QUERY_PASSWORD + "'");
            statement.execute("CREATE ROLE qa_audit_retention NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention_operator LOGIN PASSWORD '"
                    + RETENTION_PASSWORD + "'");
            statement.execute("GRANT CONNECT ON DATABASE " + POSTGRES.getDatabaseName()
                    + " TO qa_runtime, qa_audit_query, qa_audit_retention_operator");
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
                .dataSource(jdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .baselineVersion("410")
                .target("430")
                .load();
        flyway.baseline();
        flyway.migrate();
        flyway.validate();
    }

    @AfterAll
    static void tearDown() throws Exception {
        try {
            disposeProductionPaths();
        } finally {
            try {
                POSTGRES.stop();
            } finally {
                currentMappedPostgresPort = 0;
            }
        }
        PendingEvidence publication = pendingEvidence;
        pendingEvidence = null;
        if (publication != null) {
            publishEvidenceAtomically(publication.directory(), publication.evidence());
        }
    }

    @Test
    void retainsBoundedBatchesDuringHighCardinalityTemporalCoload() throws Exception {
        Path reportDirectory = prepareEvidenceDirectory();
        String buildId = requiredBuildId();
        Instant startedAt = Instant.now();
        long seedStarted = System.nanoTime();
        seedDataset();
        double seedSeconds = elapsedMillis(seedStarted) / 1_000.0d;
        assertThat(count("SELECT count(*) FROM audit_events WHERE source_system = '" + ONLINE_SOURCE + "'"))
                .isEqualTo(profile.datasetRows());
        assertThat(count("SELECT count(*) FROM audit_events WHERE source_system = '" + EXPIRED_SOURCE + "'"))
                .isEqualTo(profile.expiredRows());
        assertThat(count("SELECT count(*) FROM audit_events "
                + "WHERE occurred_at > observed_at OR observed_at > recorded_at")).isZero();

        Instant snapshotAt = Instant.now();
        List<QueryCase> queryCases = queryCases(snapshotAt);
        initializeProductionPaths();
        Map<String, QueryCacheMeasurement> cacheMeasurements = measureFirstPassAndWarmQueries(queryCases);
        Map<String, JsonNode> plans = explainAndSanitizePlans(queryCases, snapshotAt);

        WorkloadResult workloadResult = runSustainedWorkload(queryCases);
        WorkloadMeasurements workload = workloadResult.measurements();
        long persistedWrites = count("SELECT count(*) FROM audit_events WHERE source_system = '" + LIVE_SOURCE + "'");
        long expiredRemaining = count("SELECT count(*) FROM audit_events WHERE source_system = '"
                + EXPIRED_SOURCE + "'");
        long receipts = count("SELECT count(*) FROM audit_retention_purge_runs");
        long completionEvents = count("SELECT count(*) FROM audit_events "
                + "WHERE event_type = 'audit.retention.completed'");
        CompletionPayloadFacts completionPayloadFacts = inspectCompletionPayloads();

        SerializedEvidence serializedEvidence = serializeEvidence(
                buildId, startedAt, seedSeconds, cacheMeasurements, plans, workload,
                persistedWrites, expiredRemaining, receipts, completionEvents,
                completionPayloadFacts
        );

        assertEvidenceContainsNoFilterValues(serializedEvidence, queryCases);
        workloadResult.throwIfFailed();
        cacheMeasurements.forEach((name, measurement) -> {
            assertThat(measurement.firstPassMillis())
                    .as("first-pass %s query after PostgreSQL shared-buffer reset", name)
                    .isLessThanOrEqualTo(profile.firstPassQueryBudgetMillis());
            assertThat(measurement.warmP95Millis())
                    .as("warm production-path %s query p95", name)
                    .isLessThanOrEqualTo(profile.warmQueryBudgetMillis());
        });
        assertThat(workload.durationSeconds())
                .as("bounded sustained synthetic soak duration")
                .isGreaterThanOrEqualTo(profile.soakDuration().toMillis() / 1_000.0d)
                .isLessThanOrEqualTo(profile.soakDuration().plusSeconds(30).toMillis() / 1_000.0d);
        assertBudget("critical append", workload.appendP95Millis(), profile.appendBudgetMillis());
        assertBudget("high-cardinality read", workload.readP95Millis(), profile.warmQueryBudgetMillis());
        assertBudget("retention dry-run max-of-4 configured batches", workload.retentionDryRunMaxOf4Millis(),
                profile.retentionDryRunBudgetMillis());
        assertBudget("retention purge max-of-4 configured batches", workload.retentionPurgeMaxOf4Millis(),
                profile.retentionPurgeBudgetMillis());
        assertThat(workload.appendSamples()).isPositive();
        assertThat(workload.readSamples()).isPositive();
        assertThat(workload.retentionDryRunSamples()).isEqualTo(profile.retentionBatches());
        assertThat(workload.retentionPurgeSamples()).isEqualTo(profile.retentionBatches());
        assertThat(workload.workerFailures()).isEmpty();
        assertThat(workload.retentionBatches()).isEqualTo(profile.retentionBatches());
        assertThat(workload.deletedRows()).isEqualTo(profile.expectedDeletedRows());
        assertThat(workload.temporalColoadAppendSamples()).isPositive();
        assertThat(workload.temporalColoadReadSamples()).isPositive();
        assertThat(persistedWrites).isEqualTo(workload.successfulWrites());
        assertThat(expiredRemaining).isEqualTo(profile.expiredRows() - profile.expectedDeletedRows());
        assertThat(receipts).isEqualTo(profile.retentionBatches());
        assertThat(completionEvents).isEqualTo(profile.retentionBatches());
        assertThat(completionPayloadFacts.eventCount()).isEqualTo(profile.retentionBatches());
        assertThat(completionPayloadFacts.aggregateDeletedCount()).isEqualTo(profile.expectedDeletedRows());
        assertThat(completionPayloadFacts.metadataAllowlistOnly()).isTrue();
        assertThat(completionPayloadFacts.changesEmpty()).isTrue();
        assertThat(completionPayloadFacts.deletedMarkersAbsent()).isTrue();
        assertThat(completionPayloadFacts.leakedDeletedEventIds()).isZero();
        assertThat(serializedEvidence.passed()).isTrue();
        pendingEvidence = new PendingEvidence(reportDirectory, serializedEvidence);
    }

    private static void seedDataset() throws Exception {
        String onlineSql = """
                INSERT INTO audit_events (
                    event_id, event_type, schema_version, category,
                    occurred_at, observed_at, recorded_at, environment,
                    action, outcome, severity, summary_code,
                    actor_type, actor_id,
                    target_type, target_id,
                    project_id, resource_scope_type,
                    request_id, correlation_id, trace_id,
                    session_id, task_id, run_id, execution_id,
                    source_system, source_record_type, source_record_id, source_sequence,
                    provenance, changes, metadata,
                    data_classification, redaction_status, retention_class,
                    canonical_payload, integrity_hash
                )
                SELECT
                    md5('audit-retention-soak-online-' || source_number)::UUID,
                    'system.settings.updated', 1, 'CONTROL_PLANE',
                    statement_timestamp() - make_interval(
                        secs => ((source_number - 1)::BIGINT * 2591999 / %d)::INTEGER
                    ),
                    statement_timestamp() - make_interval(
                        secs => ((source_number - 1)::BIGINT * 43200 / %d)::INTEGER
                    ),
                    statement_timestamp() - make_interval(
                        secs => ((source_number - 1)::BIGINT * 43200 / %d)::INTEGER
                    ),
                    'performance', 'updated', 'SUCCESS', 'INFO',
                    'audit.system.settings.updated',
                    'HUMAN', 'synthetic-user-' || source_number,
                    'SYNTHETIC_TARGET', 'synthetic-target-' || source_number,
                    md5('project-' || source_number)::UUID, 'INSTANCE',
                    'req-' || source_number, 'corr-' || source_number, md5('trace-' || source_number),
                    md5('session-' || source_number)::UUID,
                    md5('task-' || source_number)::UUID,
                    md5('run-' || source_number)::UUID,
                    md5('execution-' || source_number)::UUID,
                    '%s', 'synthetic_event', 'seed-' || source_number, 0,
                    'NATIVE', '[]'::JSONB, '{}'::JSONB,
                    'SENSITIVE', 'NOT_REQUIRED', 'CONTROL_PLANE',
                    payload.canonical,
                    encode(digest(convert_to(payload.canonical, 'UTF8'), 'sha256'), 'hex')
                FROM generate_series(1, %d) AS series(source_number)
                CROSS JOIN LATERAL (
                    SELECT jsonb_build_object(
                        'schemaVersion', 1,
                        'source', 'synthetic-retention-soak',
                        'sequence', source_number
                    )::TEXT AS canonical
                ) payload
                """.formatted(
                profile.datasetRows(), profile.datasetRows(), profile.datasetRows(),
                ONLINE_SOURCE, profile.datasetRows()
        );
        String expiredSql = """
                INSERT INTO audit_events (
                    event_id, event_type, schema_version, category,
                    occurred_at, observed_at, recorded_at, environment,
                    action, outcome, severity, summary_code,
                    actor_type, actor_id, resource_scope_type,
                    source_system, source_record_type, source_record_id, source_sequence,
                    provenance, changes, metadata,
                    data_classification, redaction_status, retention_class,
                    canonical_payload, integrity_hash
                )
                SELECT
                    md5('audit-retention-soak-expired-' || source_number)::UUID,
                    'system.scheduler.job_started', 1, 'SYSTEM_OPERATION',
                    statement_timestamp() - interval '3 days' - make_interval(secs => source_number),
                    statement_timestamp() - interval '3 days' - make_interval(secs => source_number),
                    statement_timestamp() - interval '3 days' - make_interval(secs => source_number),
                    'performance', 'job_started', 'SUCCESS', 'INFO',
                    'audit.system.scheduler.job_started',
                    'SYSTEM', 'synthetic-scheduler', 'INSTANCE',
                    '%s', 'retention_candidate', 'expired-' || source_number, 0,
                    'NATIVE', '[]'::JSONB, '{}'::JSONB,
                    'INTERNAL', 'NOT_REQUIRED', '%s',
                    payload.canonical,
                    encode(digest(convert_to(payload.canonical, 'UTF8'), 'sha256'), 'hex')
                FROM generate_series(1, %d) AS series(source_number)
                CROSS JOIN LATERAL (
                    SELECT jsonb_build_object(
                        'schemaVersion', 1,
                        'source', 'synthetic-expired-retention',
                        'sequence', source_number
                    )::TEXT AS canonical
                ) payload
                """.formatted(EXPIRED_SOURCE, RETENTION_CLASS, profile.expiredRows());
        try (Connection connection = ownerConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("SET synchronous_commit = off");
            statement.executeUpdate(onlineSql);
            statement.executeUpdate(expiredSql);
            statement.executeUpdate("""
                    UPDATE audit_retention_policies
                       SET retain_for = interval '1 day',
                           enabled = true,
                           updated_by = 'synthetic-performance-profile'
                     WHERE retention_class = 'SYSTEM_OPERATION'
                    """);
            statement.execute("ANALYZE audit_events");
        }
    }

    private static void restartPostgresForFirstPassMeasurement() throws Exception {
        currentMappedPostgresPort = 0;
        POSTGRES.getDockerClient()
                .restartContainerCmd(POSTGRES.getContainerId())
                .withTimeout(30)
                .exec();
        long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        String lastFailureClass = "CONTAINER_NOT_READY";
        while (System.nanoTime() < deadline) {
            try {
                InspectContainerResponse inspection = freshContainerInspection();
                if (!isRunning(inspection)) {
                    lastFailureClass = "CONTAINER_NOT_RUNNING";
                } else {
                    currentMappedPostgresPort = mappedPostgresPort(inspection);
                    try (Connection connection = ownerConnection();
                         Statement statement = connection.createStatement();
                         ResultSet result = statement.executeQuery("SELECT 1")) {
                        if (result.next() && result.getInt(1) == 1) {
                            return;
                        }
                        lastFailureClass = "READINESS_QUERY_UNSUCCESSFUL";
                    }
                }
            } catch (Exception exception) {
                currentMappedPostgresPort = 0;
                lastFailureClass = exception.getClass().getName();
            }
            try {
                Thread.sleep(250L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("PostgreSQL restart readiness wait was interrupted");
            }
        }
        throw new IllegalStateException(
                "PostgreSQL did not recover within the bounded restart window; lastFailureClass="
                        + lastFailureClass
        );
    }

    private static void refreshMappedPostgresPortAfterStart() {
        InspectContainerResponse inspection;
        try {
            inspection = freshContainerInspection();
        } catch (RuntimeException failure) {
            currentMappedPostgresPort = 0;
            throw new IllegalStateException(
                    "Fresh PostgreSQL container inspection failed; failureClass="
                            + failure.getClass().getName()
            );
        }
        if (!isRunning(inspection)) {
            currentMappedPostgresPort = 0;
            throw new IllegalStateException("Fresh PostgreSQL container inspection is not running");
        }
        currentMappedPostgresPort = mappedPostgresPort(inspection);
    }

    private static InspectContainerResponse freshContainerInspection() {
        return POSTGRES.getDockerClient()
                .inspectContainerCmd(POSTGRES.getContainerId())
                .exec();
    }

    private static boolean isRunning(InspectContainerResponse inspection) {
        return inspection != null
                && inspection.getState() != null
                && Boolean.TRUE.equals(inspection.getState().getRunning());
    }

    private static int mappedPostgresPort(InspectContainerResponse inspection) {
        if (inspection.getNetworkSettings() == null
                || inspection.getNetworkSettings().getPorts() == null
                || inspection.getNetworkSettings().getPorts().getBindings() == null) {
            throw new IllegalStateException("Fresh PostgreSQL inspection has no published-port bindings");
        }
        Ports.Binding[] bindings = inspection.getNetworkSettings()
                .getPorts()
                .getBindings()
                .get(ExposedPort.tcp(PostgreSQLContainer.POSTGRESQL_PORT));
        if (bindings != null) {
            for (Ports.Binding binding : bindings) {
                if (binding == null || binding.getHostPortSpec() == null) {
                    continue;
                }
                try {
                    int candidate = Integer.parseInt(binding.getHostPortSpec());
                    if (candidate > 0 && candidate <= 65_535) {
                        return candidate;
                    }
                } catch (NumberFormatException ignored) {
                    // Try the next fresh binding; do not expose binding values in failures or evidence.
                }
            }
        }
        throw new IllegalStateException("Fresh PostgreSQL inspection has no valid TCP binding");
    }

    private static void resetProductionPathsAndRestartPostgres() throws Exception {
        disposeProductionPaths();
        restartPostgresForFirstPassMeasurement();
        initializeProductionPaths();
    }

    private static void initializeProductionPaths() {
        if (runtimePool != null || queryPool != null || retentionPool != null) {
            throw new IllegalStateException("Audit production pools must be reset before initialization");
        }
        ConnectionPool newRuntimePool = null;
        ConnectionPool newQueryPool = null;
        ConnectionPool newRetentionPool = null;
        try {
            newRuntimePool = pool(r2dbcUrl("qa_runtime", RUNTIME_PASSWORD), 10);
            newQueryPool = pool(r2dbcUrl("qa_audit_query", QUERY_PASSWORD), 12);
            newRetentionPool = pool(r2dbcUrl("qa_audit_retention_operator", RETENTION_PASSWORD), 2);
            newRuntimePool.warmup().block(Duration.ofSeconds(30));
            newQueryPool.warmup().block(Duration.ofSeconds(30));
            newRetentionPool.warmup().block(Duration.ofSeconds(30));

            AuditEventFactory newEventFactory = new AuditEventFactory(MAPPER, "performance");
            PostgresAuditEventStore newEventStore = new PostgresAuditEventStore(
                    DatabaseClient.create(newRuntimePool), MAPPER, newEventFactory
            );
            PostgresAuditQueryRepository newQueryRepository = new PostgresAuditQueryRepository(
                    DatabaseClient.create(newQueryPool), MAPPER
            );
            AuditRetentionRepository repository = new AuditRetentionRepository(
                    DatabaseClient.create(newRetentionPool)
            );
            AuditRetentionEventProjector projector = new AuditRetentionEventProjector(
                    newEventFactory,
                    newEventStore,
                    new AuditTrustedContextResolver(mock(SecurityContextAccessor.class))
            );
            AuditRetentionService newRetentionService = new AuditRetentionService(
                    repository,
                    projector,
                    new AuditOperationsMetrics(new SimpleMeterRegistry())
            );

            runtimePool = newRuntimePool;
            queryPool = newQueryPool;
            retentionPool = newRetentionPool;
            eventFactory = newEventFactory;
            eventStore = newEventStore;
            queryRepository = newQueryRepository;
            retentionService = newRetentionService;
        } catch (RuntimeException | Error failure) {
            disposeAfterFailure(failure, newRuntimePool, newQueryPool, newRetentionPool);
            throw failure;
        }
    }

    private static Map<String, QueryCacheMeasurement> measureFirstPassAndWarmQueries(
            List<QueryCase> queryCases
    ) throws Exception {
        Map<String, QueryCacheMeasurement> result = new LinkedHashMap<>();
        for (QueryCase queryCase : queryCases) {
            resetProductionPathsAndRestartPostgres();
            long firstPassStarted = System.nanoTime();
            assertQueryHit(queryCase);
            double firstPassMillis = elapsedMillis(firstPassStarted);

            ConcurrentLinkedQueue<Long> warmNanos = new ConcurrentLinkedQueue<>();
            for (int sample = 0; sample < profile.warmSamplesPerFilter(); sample++) {
                long started = System.nanoTime();
                assertQueryHit(queryCase);
                warmNanos.add(System.nanoTime() - started);
            }
            result.put(queryCase.name(), new QueryCacheMeasurement(
                    firstPassMillis,
                    percentile95Millis(warmNanos),
                    warmNanos.size()
            ));
        }
        return Map.copyOf(result);
    }

    private static void assertQueryHit(QueryCase queryCase) {
        List<AuditQueryEvent> page = queryRepository.findPage(new AuditQueryRepository.PageRequest(
                queryCase.filter(), queryCase.snapshotAt(), null, null, 50
        ), SCOPE).block(Duration.ofSeconds(30));
        assertThat(page).as("production-path high-cardinality query %s", queryCase.name())
                .isNotNull()
                .isNotEmpty();
    }

    private static Map<String, JsonNode> explainAndSanitizePlans(
            List<QueryCase> queryCases,
            Instant snapshotAt
    ) throws Exception {
        Map<String, JsonNode> plans = new LinkedHashMap<>();
        for (QueryCase queryCase : queryCases) {
            String raw = explain(queryCase.planSql(), queryCase.planParameters());
            assertThat(raw).as("EXPLAIN JSON for %s", queryCase.name()).isNotBlank();
            assertThat(raw).doesNotContain("\"Node Type\": \"Seq Scan\"");
            assertThat(raw).contains(queryCase.expectedIndex());
            plans.put(queryCase.name(), sanitizedPlan(raw));
        }
        String retentionPlan = explain("""
                        SELECT event_id
                          FROM audit_events
                         WHERE retention_class = ?
                           AND recorded_at < ?
                         ORDER BY recorded_at, event_id
                         LIMIT ?
                        """,
                List.of(RETENTION_CLASS, Timestamp.from(snapshotAt.minus(Duration.ofDays(1))),
                        profile.retentionBatchSize()));
        assertThat(retentionPlan).doesNotContain("\"Node Type\": \"Seq Scan\"");
        assertThat(retentionPlan).contains("ix_audit_events_recorded");
        plans.put("retention-selection", sanitizedPlan(retentionPlan));
        return Map.copyOf(plans);
    }

    private static WorkloadResult runSustainedWorkload(List<QueryCase> queryCases) throws Exception {
        ConcurrentLinkedQueue<Long> appendNanos = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Long> readNanos = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Long> dryRunNanos = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Long> purgeNanos = new ConcurrentLinkedQueue<>();
        AtomicInteger successfulWrites = new AtomicInteger();
        AtomicInteger successfulReads = new AtomicInteger();
        AtomicInteger deletedRows = new AtomicInteger();
        AtomicInteger retentionBatches = new AtomicInteger();
        ConcurrentLinkedQueue<WorkerFailure> workerFailures = new ConcurrentLinkedQueue<>();
        AtomicInteger temporalColoadAppendSamples = new AtomicInteger();
        AtomicInteger temporalColoadReadSamples = new AtomicInteger();
        AtomicBoolean retentionActive = new AtomicBoolean();
        AtomicBoolean writerTrafficStarted = new AtomicBoolean();
        AtomicBoolean readerTrafficStarted = new AtomicBoolean();
        CountDownLatch trafficStarted = new CountDownLatch(2);
        CountDownLatch retentionStarted = new CountDownLatch(1);
        int workersCount = profile.writerThreads() + profile.readerThreads() + 1;
        CountDownLatch ready = new CountDownLatch(workersCount);
        CountDownLatch start = new CountDownLatch(1);
        AtomicLong deadline = new AtomicLong();
        ExecutorService workers = Executors.newFixedThreadPool(workersCount);
        List<Future<?>> futures = new ArrayList<>();
        long workloadStarted;
        try {
            for (int worker = 0; worker < profile.writerThreads(); worker++) {
                int writer = worker;
                futures.add(workers.submit(() -> guarded("writer-" + writer, workerFailures,
                        () -> writeUntilDeadline(
                                writer, ready, start, deadline, retentionActive, writerTrafficStarted,
                                trafficStarted, retentionStarted, appendNanos,
                                successfulWrites, temporalColoadAppendSamples
                        ))));
            }
            for (int worker = 0; worker < profile.readerThreads(); worker++) {
                int reader = worker;
                futures.add(workers.submit(() -> guarded("reader-" + reader, workerFailures,
                        () -> readUntilDeadline(
                                reader, queryCases, ready, start, deadline,
                                retentionActive, readerTrafficStarted,
                                trafficStarted, retentionStarted, readNanos,
                                successfulReads, temporalColoadReadSamples
                        ))));
            }
            futures.add(workers.submit(() -> guarded("retention", workerFailures, () -> retainBatches(
                    ready, start, trafficStarted, retentionStarted, retentionActive,
                    dryRunNanos, purgeNanos,
                    deletedRows, retentionBatches
            ))));

            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            workloadStarted = System.nanoTime();
            deadline.set(workloadStarted + profile.soakDuration().toNanos());
            start.countDown();
            for (Future<?> future : futures) {
                future.get(profile.workloadTimeout().toSeconds(), TimeUnit.SECONDS);
            }
        } finally {
            start.countDown();
            workers.shutdownNow();
            assertThat(workers.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }
        List<WorkerFailure> failures = List.copyOf(workerFailures);
        return new WorkloadResult(
                new WorkloadMeasurements(
                        elapsedMillis(workloadStarted) / 1_000.0d,
                        nullablePercentile95Millis(appendNanos),
                        nullablePercentile95Millis(readNanos),
                        nullableMaxMillis(dryRunNanos),
                        nullableMaxMillis(purgeNanos),
                        appendNanos.size(),
                        readNanos.size(),
                        dryRunNanos.size(),
                        purgeNanos.size(),
                        successfulWrites.get(),
                        successfulReads.get(),
                        deletedRows.get(),
                        retentionBatches.get(),
                        failures.stream().map(WorkerFailure::safeEvidence).toList(),
                        temporalColoadAppendSamples.get(),
                        temporalColoadReadSamples.get()
                ),
                failures
        );
    }

    private static void writeUntilDeadline(
            int writer,
            CountDownLatch ready,
            CountDownLatch start,
            AtomicLong deadline,
            AtomicBoolean retentionActive,
            AtomicBoolean trafficFlag,
            CountDownLatch trafficStarted,
            CountDownLatch retentionStarted,
            ConcurrentLinkedQueue<Long> samples,
            AtomicInteger successes,
            AtomicInteger temporalColoadSamples
    ) {
        ready.countDown();
        await(start);
        if (trafficFlag.compareAndSet(false, true)) {
            trafficStarted.countDown();
        }
        await(retentionStarted);
        long interval = TimeUnit.SECONDS.toNanos(1) / profile.writerOperationsPerSecond();
        long nextOperation = System.nanoTime();
        int operation = 0;
        while (System.nanoTime() < deadline.get()) {
            String sourceId = "critical-" + writer + '-' + operation++ + '-' + UUID.randomUUID();
            AuditEventDraft draft = new AuditEventDraft(
                    "auth.login.failed", (short) 1, Instant.now(), AuditOutcome.FAILURE,
                    "INVALID_CREDENTIALS", null,
                    new AuditTarget("USER_LOGIN", "masked:synthetic-performance", null),
                    new AuditSource(LIVE_SOURCE, "login_attempt", sourceId, 0, AuditProvenance.NATIVE),
                    List.of(), Map.of("authMethod", "password", "failureCode", "INVALID_CREDENTIALS")
            );
            TrustedAuditContext context = new TrustedAuditContext(
                    new AuditPrincipal(AuditActorType.SYSTEM, "synthetic-auth-gateway", null),
                    null, null, null, "service", null, null, null,
                    AuditResourceScope.instance(), AuditCorrelation.empty()
            );
            boolean temporalCoload = retentionActive.get();
            long started = System.nanoTime();
            eventStore.append(eventFactory.materialize(draft, context)).block(Duration.ofSeconds(30));
            samples.add(System.nanoTime() - started);
            successes.incrementAndGet();
            if (temporalCoload || retentionActive.get()) {
                temporalColoadSamples.incrementAndGet();
            }
            nextOperation += interval;
            pace(nextOperation);
        }
    }

    private static void readUntilDeadline(
            int reader,
            List<QueryCase> queryCases,
            CountDownLatch ready,
            CountDownLatch start,
            AtomicLong deadline,
            AtomicBoolean retentionActive,
            AtomicBoolean trafficFlag,
            CountDownLatch trafficStarted,
            CountDownLatch retentionStarted,
            ConcurrentLinkedQueue<Long> samples,
            AtomicInteger successes,
            AtomicInteger temporalColoadSamples
    ) {
        ready.countDown();
        await(start);
        if (trafficFlag.compareAndSet(false, true)) {
            trafficStarted.countDown();
        }
        await(retentionStarted);
        long interval = TimeUnit.SECONDS.toNanos(1) / profile.readerOperationsPerSecond();
        long nextOperation = System.nanoTime();
        int operation = 0;
        while (System.nanoTime() < deadline.get()) {
            QueryCase queryCase = queryCases.get((reader + operation++) % queryCases.size());
            boolean temporalCoload = retentionActive.get();
            long started = System.nanoTime();
            assertQueryHit(queryCase);
            samples.add(System.nanoTime() - started);
            successes.incrementAndGet();
            if (temporalCoload || retentionActive.get()) {
                temporalColoadSamples.incrementAndGet();
            }
            nextOperation += interval;
            pace(nextOperation);
        }
    }

    private static void retainBatches(
            CountDownLatch ready,
            CountDownLatch start,
            CountDownLatch trafficStarted,
            CountDownLatch retentionStarted,
            AtomicBoolean retentionActive,
            ConcurrentLinkedQueue<Long> dryRunNanos,
            ConcurrentLinkedQueue<Long> purgeNanos,
            AtomicInteger deletedRows,
            AtomicInteger completedBatches
    ) {
        ready.countDown();
        await(start);
        await(trafficStarted);
        retentionActive.set(true);
        retentionStarted.countDown();
        try {
            for (int batch = 0; batch < profile.retentionBatches(); batch++) {
                long dryRunStarted = System.nanoTime();
                AuditRetentionManifest manifest = retentionService.dryRun(new AuditRetentionDryRunRequest(
                        RETENTION_CLASS,
                        profile.retentionBatchSize(),
                        OPERATOR_ID,
                        Duration.ofHours(1)
                )).block(Duration.ofSeconds(30));
                dryRunNanos.add(System.nanoTime() - dryRunStarted);
                assertThat(manifest).isNotNull();
                assertThat(manifest.candidateCount()).isEqualTo(profile.retentionBatchSize());

                long purgeStarted = System.nanoTime();
                AuditRetentionPurgeReceipt receipt = retentionService.purge(new AuditRetentionPurgeRequest(
                        manifest.manifestId(),
                        manifest.manifestDigest(),
                        manifest.candidateCount(),
                        OPERATOR_ID,
                        AuditRetentionPurgeRequest.REQUIRED_CONFIRMATION
                )).block(Duration.ofSeconds(30));
                purgeNanos.add(System.nanoTime() - purgeStarted);
                assertThat(receipt).isNotNull();
                deletedRows.addAndGet(receipt.deletedCount());
                completedBatches.incrementAndGet();
            }
        } finally {
            retentionActive.set(false);
        }
    }

    private static List<QueryCase> queryCases(Instant snapshotAt) {
        Instant from = snapshotAt.minus(Duration.ofDays(31));
        List<QueryCase> cases = new ArrayList<>();
        String sequence = filterSequence(0);
        cases.add(queryCase(
                "actor", snapshotAt,
                Map.of("actorType", List.of("HUMAN"), "actorId", List.of("synthetic-user-" + sequence)),
                "actor_type = ? AND actor_id = ?", List.of("HUMAN", "synthetic-user-" + sequence),
                "ix_audit_events_actor"
        ));
        sequence = filterSequence(1);
        cases.add(queryCase(
                "target", snapshotAt,
                Map.of("targetType", List.of("SYNTHETIC_TARGET"),
                        "targetId", List.of("synthetic-target-" + sequence)),
                "target_type = ? AND target_id = ?",
                List.of("SYNTHETIC_TARGET", "synthetic-target-" + sequence),
                "ix_audit_events_target"
        ));
        sequence = filterSequence(2);
        cases.add(queryCase(
                "request", snapshotAt,
                Map.of("requestId", List.of("req-" + sequence)),
                "request_id = ?", List.of("req-" + sequence), "ix_audit_events_request"
        ));
        sequence = filterSequence(3);
        cases.add(queryCase(
                "correlation", snapshotAt,
                Map.of("correlationId", List.of("corr-" + sequence)),
                "correlation_id = ?", List.of("corr-" + sequence), "ix_audit_events_correlation"
        ));
        sequence = filterSequence(4);
        cases.add(queryCase(
                "trace", snapshotAt,
                Map.of("traceId", List.of(md5Hex("trace-" + sequence))),
                "trace_id = ?", List.of(md5Hex("trace-" + sequence)), "ix_audit_events_trace"
        ));
        sequence = filterSequence(5);
        cases.add(queryCase(
                "session", snapshotAt,
                Map.of("sessionId", List.of(md5Uuid("session-" + sequence).toString())),
                "session_id = ?", List.of(md5Uuid("session-" + sequence)), "ix_audit_events_session"
        ));
        sequence = filterSequence(6);
        cases.add(queryCase(
                "task", snapshotAt,
                Map.of("taskId", List.of(md5Uuid("task-" + sequence).toString())),
                "task_id = ?", List.of(md5Uuid("task-" + sequence)), "ix_audit_events_task"
        ));
        sequence = filterSequence(7);
        cases.add(queryCase(
                "run", snapshotAt,
                Map.of("runId", List.of(md5Uuid("run-" + sequence).toString())),
                "run_id = ?", List.of(md5Uuid("run-" + sequence)), "ix_audit_events_run"
        ));
        sequence = filterSequence(8);
        cases.add(queryCase(
                "execution", snapshotAt,
                Map.of("executionId", List.of(md5Uuid("execution-" + sequence).toString())),
                "execution_id = ?", List.of(md5Uuid("execution-" + sequence)),
                "ix_audit_events_execution"
        ));
        assertThat(Duration.between(from, snapshotAt)).isEqualTo(Duration.ofDays(31));
        return List.copyOf(cases);
    }

    private static QueryCase queryCase(
            String name,
            Instant snapshotAt,
            Map<String, List<String>> exactParameters,
            String planPredicate,
            List<Object> planValues,
            String expectedIndex
    ) {
        Instant from = snapshotAt.minus(Duration.ofDays(31));
        Map<String, List<String>> parameters = new LinkedHashMap<>();
        parameters.put("from", List.of(from.toString()));
        parameters.put("to", List.of(snapshotAt.toString()));
        parameters.putAll(exactParameters);
        List<Object> planParameters = new ArrayList<>();
        planParameters.add(Timestamp.from(from));
        planParameters.add(Timestamp.from(snapshotAt));
        planParameters.addAll(planValues);
        planParameters.add(Timestamp.from(snapshotAt));
        List<String> sensitiveValues = planValues.stream()
                .map(Object::toString)
                .filter(value -> !List.of("HUMAN", "SYNTHETIC_TARGET").contains(value))
                .toList();
        String sql = "SELECT event_id FROM audit_events "
                + "WHERE occurred_at >= ? AND occurred_at < ? AND " + planPredicate
                + " AND recorded_at <= ? ORDER BY occurred_at DESC, event_id DESC LIMIT 50";
        return new QueryCase(
                name,
                AuditQueryFilter.parse(parameters, snapshotAt),
                snapshotAt,
                sql,
                List.copyOf(planParameters),
                expectedIndex,
                sensitiveValues
        );
    }

    private static String filterSequence(int slot) {
        return Long.toString(FILTER_ANCHOR + slot * 50_000L);
    }

    private static String explain(String sql, List<Object> parameters) throws Exception {
        try (Connection connection = queryConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) " + sql
             )) {
            for (int index = 0; index < parameters.size(); index++) {
                statement.setObject(index + 1, parameters.get(index));
            }
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getString(1);
            }
        }
    }

    private static JsonNode sanitizedPlan(String rawPlan) throws Exception {
        JsonNode root = MAPPER.readTree(rawPlan);
        ObjectNode result = MAPPER.createObjectNode();
        JsonNode statement = root.get(0);
        copyNumber(statement, result, "Planning Time");
        copyNumber(statement, result, "Execution Time");
        result.set("Plan", sanitizedPlanNode(statement.get("Plan")));
        return result;
    }

    private static JsonNode sanitizedPlanNode(JsonNode source) {
        ObjectNode target = MAPPER.createObjectNode();
        for (String field : List.of(
                "Node Type", "Relation Name", "Alias", "Index Name", "Join Type",
                "Startup Cost", "Total Cost", "Plan Rows", "Plan Width",
                "Actual Startup Time", "Actual Total Time", "Actual Rows", "Actual Loops",
                "Rows Removed by Filter", "Rows Removed by Index Recheck",
                "Shared Hit Blocks", "Shared Read Blocks", "Shared Dirtied Blocks",
                "Shared Written Blocks", "Temp Read Blocks", "Temp Written Blocks"
        )) {
            JsonNode value = source.get(field);
            if (value != null && (value.isTextual() || value.isNumber() || value.isBoolean())) {
                target.set(field, value);
            }
        }
        JsonNode children = source.get("Plans");
        if (children != null && children.isArray()) {
            ArrayNode sanitizedChildren = MAPPER.createArrayNode();
            children.forEach(child -> sanitizedChildren.add(sanitizedPlanNode(child)));
            target.set("Plans", sanitizedChildren);
        }
        return target;
    }

    private static void copyNumber(JsonNode source, ObjectNode target, String field) {
        JsonNode value = source.get(field);
        if (value != null && value.isNumber()) {
            target.set(field, value);
        }
    }

    private static CompletionPayloadFacts inspectCompletionPayloads() throws Exception {
        Set<String> allowedMetadata = Set.of(
                "eventCount", "retentionClass", "policyVersion",
                "cutoffAt", "manifestId", "manifestDigest"
        );
        int eventCount = 0;
        long aggregateDeletedCount = 0L;
        boolean metadataAllowlistOnly = true;
        boolean changesEmpty = true;
        boolean deletedMarkersAbsent = true;
        try (Connection connection = ownerConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT canonical_payload, changes::TEXT, metadata::TEXT
                       FROM audit_events
                      WHERE event_type = 'audit.retention.completed'
                      ORDER BY occurred_at, event_id
                     """)) {
            while (rows.next()) {
                eventCount++;
                String canonicalPayload = rows.getString("canonical_payload");
                JsonNode changes = MAPPER.readTree(rows.getString("changes"));
                JsonNode metadata = MAPPER.readTree(rows.getString("metadata"));
                int metadataEventCount = metadata.path("eventCount").asInt(-1);
                if (metadataEventCount > 0) {
                    aggregateDeletedCount += metadataEventCount;
                }
                Set<String> actualMetadata = new java.util.HashSet<>();
                metadata.fieldNames().forEachRemaining(actualMetadata::add);
                metadataAllowlistOnly &= actualMetadata.equals(allowedMetadata)
                        && metadata.path("eventCount").canConvertToInt()
                        && metadataEventCount == profile.retentionBatchSize()
                        && RETENTION_CLASS.equals(metadata.path("retentionClass").asText())
                        && metadata.path("policyVersion").canConvertToLong()
                        && metadata.path("manifestId").asText().matches("[0-9a-f-]{36}")
                        && metadata.path("manifestDigest").asText().matches("[0-9a-f]{64}");
                changesEmpty &= changes.isArray() && changes.isEmpty();
                deletedMarkersAbsent &= canonicalPayload != null
                        && !canonicalPayload.contains("expired-")
                        && !canonicalPayload.contains("synthetic-scheduler")
                        && !canonicalPayload.contains("sourceRecordIds")
                        && !canonicalPayload.contains("eventIds");
            }
        }
        long leakedDeletedEventIds = count("""
                SELECT count(*)
                  FROM audit_events completion
                  JOIN audit_retention_manifest_items item
                    ON item.manifest_id = (completion.metadata->>'manifestId')::UUID
                 WHERE completion.event_type = 'audit.retention.completed'
                   AND strpos(completion.canonical_payload, item.event_id::TEXT) > 0
                """);
        return new CompletionPayloadFacts(
                eventCount,
                aggregateDeletedCount,
                metadataAllowlistOnly,
                changesEmpty,
                deletedMarkersAbsent,
                leakedDeletedEventIds
        );
    }

    private static Path prepareEvidenceDirectory() throws IOException {
        pendingEvidence = null;
        Path directory = Path.of(System.getProperty(
                "audit.retention.soak.reportDir",
                "build/reports/audit-retention-soak-performance"
        )).toAbsolutePath().normalize();
        Files.createDirectories(directory);
        Files.deleteIfExists(resolveInside(directory, "summary.json"));
        Files.deleteIfExists(resolveInside(directory, "summary.json.tmp"));

        Path planDirectory = resolveInside(directory, "plans");
        Files.createDirectories(planDirectory);
        try (var paths = Files.list(planDirectory)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                String name = path.getFileName().toString();
                if (name.endsWith("-plan.json") || name.endsWith("-plan.json.tmp")) {
                    Files.delete(path);
                }
            }
        }
        return directory;
    }

    private static String requiredBuildId() {
        String buildId = System.getProperty("audit.retention.soak.buildId");
        if (buildId == null || buildId.isBlank()) {
            throw new IllegalArgumentException("audit.retention.soak.buildId must be nonblank");
        }
        return buildId;
    }

    private static SerializedEvidence serializeEvidence(
            String buildId,
            Instant startedAt,
            double seedSeconds,
            Map<String, QueryCacheMeasurement> cacheMeasurements,
            Map<String, JsonNode> plans,
            WorkloadMeasurements workload,
            long persistedWrites,
            long expiredRemaining,
            long receipts,
            long completionEvents,
            CompletionPayloadFacts completionPayloadFacts
    ) throws Exception {
        Map<String, byte[]> serializedPlans = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> plan : plans.entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList()) {
            if (!plan.getKey().matches("[a-z0-9-]+")) {
                throw new IllegalArgumentException("Unsafe sanitized plan name");
            }
            serializedPlans.put(
                    plan.getKey() + "-plan.json",
                    MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(plan.getValue())
            );
        }

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("evidenceType", "SYNTHETIC_AUDIT_RETENTION_SOAK_PERFORMANCE");
        evidence.put("testIds", List.of(
                "PERF-001_RETENTION_TEMPORAL_COLOAD_SUPPLEMENT",
                "PERF-002_HIGH_CARDINALITY_SUPPLEMENT",
                "RET-002", "RET-003",
                "LOAD_PROFILE_HIGH_CARDINALITY_FILTERS",
                "LOAD_PROFILE_RETENTION_BATCH",
                "LOAD_PROFILE_POSTGRES_PER_QUERY_RESTART_FIRST_PASS_WARM",
                "LOAD_PROFILE_BOUNDED_TEMPORAL_COLOAD"
        ));
        evidence.put("synthetic", true);
        evidence.put("productionMeasurement", false);
        evidence.put("profileApprovalScope", "REPOSITORY_DEFINED_SYNTHETIC_CONTRACT_ONLY");
        evidence.put("limitation",
                "Testcontainers PostgreSQL production-code-path profile; not an owner-approved stage soak, "
                        + "capacity decision, hardware cold-cache measurement, operator drill "
                        + "or production observation. "
                        + "Every first-pass query follows a PostgreSQL restart and production-pool reset, "
                        + "but Docker host page cache is uncontrolled. Temporal co-load uses independent "
                        + "event sets; it is not a lock-contention or same-row contention benchmark.");
        evidence.put("buildId", buildId);
        evidence.put("startedAt", startedAt.toString());
        evidence.put("finishedAt", Instant.now().toString());
        evidence.put("postgresImage", IMAGE);
        evidence.put("dataset", Map.of(
                "onlineRows", profile.datasetRows(),
                "expiredRows", profile.expiredRows(),
                "actorCardinality", profile.datasetRows(),
                "targetCardinality", profile.datasetRows(),
                "requestCardinality", profile.datasetRows(),
                "traceCardinality", profile.datasetRows(),
                "seedSeconds", seedSeconds
        ));
        evidence.put("profile", profile.asMap());
        evidence.put("cacheBoundary", Map.of(
                "postgresContainerRestarted", true,
                "restartCount", cacheMeasurements.size(),
                "perQuery", true,
                "productionPoolsResetPerQuery", true,
                "postgresSharedBuffers", "RESET_BY_CONTAINER_RESTART",
                "dockerHostPageCache", "UNCONTROLLED"
        ));
        evidence.put("productionCodePaths", List.of(
                PostgresAuditEventStore.class.getName(),
                PostgresAuditQueryRepository.class.getName(),
                AuditRetentionService.class.getName(),
                AuditRetentionRepository.class.getName(),
                AuditRetentionEventProjector.class.getName()
        ));
        evidence.put("queryProfiles", cacheMeasurements);
        evidence.put("workload", workload.asMap());
        evidence.put("postConditions", Map.of(
                "persistedWrites", persistedWrites,
                "expiredRowsRemaining", expiredRemaining,
                "retentionReceipts", receipts,
                "retentionCompletionEvents", completionEvents
        ));
        evidence.put("aggregateCompletionPayload", completionPayloadFacts.asMap());
        evidence.put("budgetsMillis", profile.budgets());
        evidence.put("planFiles", serializedPlans.keySet().stream()
                .map(name -> "plans/" + name)
                .toList());
        boolean passed = workload.passes(profile)
                && cacheMeasurements.values().stream().allMatch(value -> value.passes(profile))
                && persistedWrites == workload.successfulWrites()
                && expiredRemaining == profile.expiredRows() - profile.expectedDeletedRows()
                && receipts == profile.retentionBatches()
                && completionEvents == profile.retentionBatches()
                && completionPayloadFacts.passes(profile);
        evidence.put("passed", passed);
        byte[] summary = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(evidence);
        return new SerializedEvidence(summary, Map.copyOf(serializedPlans), passed);
    }

    private static void assertEvidenceContainsNoFilterValues(
            SerializedEvidence evidence,
            List<QueryCase> queryCases
    ) {
        StringBuilder content = new StringBuilder(new String(evidence.summary(), StandardCharsets.UTF_8));
        evidence.plans().values().stream()
                .map(bytes -> new String(bytes, StandardCharsets.UTF_8))
                .forEach(content::append);
        String serialized = content.toString();
        queryCases.stream()
                .flatMap(queryCase -> queryCase.sensitiveValues().stream())
                .forEach(value -> assertThat(serialized).doesNotContain(value));
        assertThat(serialized).doesNotContain(
                SCOPE.subjectId(), "filterCanonical", "scopeCanonical"
        );
        assertThat(queryCases).hasSize(9);
    }

    private static void publishEvidenceAtomically(
            Path directory,
            SerializedEvidence evidence
    ) throws IOException {
        Path planDirectory = resolveInside(directory, "plans");
        for (Map.Entry<String, byte[]> plan : evidence.plans().entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList()) {
            atomicWrite(resolveInside(planDirectory, plan.getKey()), plan.getValue());
        }
        atomicWrite(resolveInside(directory, "summary.json"), evidence.summary());
    }

    private static void atomicWrite(Path target, byte[] content) throws IOException {
        Path normalizedTarget = target.toAbsolutePath().normalize();
        Path temporary = normalizedTarget.resolveSibling(normalizedTarget.getFileName() + ".tmp");
        Files.deleteIfExists(temporary);
        Files.write(temporary, content);
        try {
            try {
                Files.move(
                        temporary,
                        normalizedTarget,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING
                );
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, normalizedTarget, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException failure) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            try {
                Files.deleteIfExists(normalizedTarget);
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    private static Path resolveInside(Path parent, String child) {
        Path normalizedParent = parent.toAbsolutePath().normalize();
        Path resolved = normalizedParent.resolve(child).normalize();
        if (!resolved.startsWith(normalizedParent)) {
            throw new IllegalArgumentException("Audit evidence path escapes normalized report directory");
        }
        return resolved;
    }

    private static void guarded(
            String category,
            ConcurrentLinkedQueue<WorkerFailure> failures,
            CheckedAction action
    ) {
        try {
            action.run();
        } catch (Exception | AssertionError failure) {
            failures.add(new WorkerFailure(category, failure.getClass().getName(), failure));
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for synthetic retention-soak workload");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Synthetic retention-soak workload interrupted", exception);
        }
    }

    private static void pace(long targetNanos) {
        long remaining = targetNanos - System.nanoTime();
        if (remaining > 0L) {
            LockSupport.parkNanos(remaining);
        }
        if (Thread.currentThread().isInterrupted()) {
            throw new IllegalStateException("Synthetic retention-soak workload interrupted");
        }
    }

    private static void assertBudget(String name, Double actualMillis, double budgetMillis) {
        assertThat(actualMillis)
                .as("%s latency on synthetic retention-soak profile", name)
                .isNotNull()
                .isLessThanOrEqualTo(budgetMillis);
    }

    private static double percentile95Millis(ConcurrentLinkedQueue<Long> values) {
        assertThat(values).isNotEmpty();
        List<Long> sorted = values.stream().sorted().toList();
        int index = Math.max(0, (int) Math.ceil(sorted.size() * 0.95d) - 1);
        return sorted.get(index) / 1_000_000.0d;
    }

    private static Double nullablePercentile95Millis(ConcurrentLinkedQueue<Long> values) {
        return values.isEmpty() ? null : percentile95Millis(values);
    }

    private static Double nullableMaxMillis(ConcurrentLinkedQueue<Long> values) {
        if (values.isEmpty()) {
            return null;
        }
        return values.stream().mapToLong(Long::longValue).max().orElseThrow() / 1_000_000.0d;
    }

    private static double elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000.0d;
    }

    private static String md5Hex(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("MD5")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "MD5 is required for deterministic synthetic fixture coordinates", exception
            );
        }
    }

    private static UUID md5Uuid(String value) {
        String hex = md5Hex(value);
        return UUID.fromString(hex.substring(0, 8) + '-' + hex.substring(8, 12) + '-'
                + hex.substring(12, 16) + '-' + hex.substring(16, 20) + '-' + hex.substring(20));
    }

    private static ConnectionPool pool(String url, int maximumSize) {
        return new ConnectionPool(ConnectionPoolConfiguration.builder(ConnectionFactories.get(url))
                .initialSize(Math.min(2, maximumSize))
                .maxSize(maximumSize)
                .maxAcquireTime(Duration.ofSeconds(30))
                .build());
    }

    private static String r2dbcUrl(String username, String password) {
        return "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                username, password, POSTGRES.getHost(),
                requiredCurrentMappedPostgresPort(), POSTGRES.getDatabaseName()
        );
    }

    private static String jdbcUrl() {
        return "jdbc:postgresql://%s:%d/%s".formatted(
                POSTGRES.getHost(), requiredCurrentMappedPostgresPort(), POSTGRES.getDatabaseName()
        );
    }

    private static int requiredCurrentMappedPostgresPort() {
        int port = currentMappedPostgresPort;
        if (port <= 0 || port > 65_535) {
            throw new IllegalStateException("Fresh PostgreSQL mapped port is unavailable");
        }
        return port;
    }

    private static Connection ownerConnection() throws Exception {
        return DriverManager.getConnection(
                jdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
    }

    private static Connection queryConnection() throws Exception {
        return DriverManager.getConnection(jdbcUrl(), "qa_audit_query", QUERY_PASSWORD);
    }

    private static long count(String sql) throws Exception {
        try (Connection connection = ownerConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    private static void disposeProductionPaths() {
        ConnectionPool oldRuntimePool = runtimePool;
        ConnectionPool oldQueryPool = queryPool;
        ConnectionPool oldRetentionPool = retentionPool;
        runtimePool = null;
        queryPool = null;
        retentionPool = null;
        eventFactory = null;
        eventStore = null;
        queryRepository = null;
        retentionService = null;

        RuntimeException firstFailure = null;
        for (ConnectionPool pool : new ConnectionPool[]{oldRuntimePool, oldQueryPool, oldRetentionPool}) {
            if (pool == null) {
                continue;
            }
            try {
                dispose(pool);
            } catch (RuntimeException failure) {
                if (firstFailure == null) {
                    firstFailure = failure;
                } else {
                    firstFailure.addSuppressed(failure);
                }
            }
        }
        if (firstFailure != null) {
            throw firstFailure;
        }
    }

    private static void disposeAfterFailure(Throwable failure, ConnectionPool... pools) {
        for (ConnectionPool pool : pools) {
            if (pool == null) {
                continue;
            }
            try {
                dispose(pool);
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
        }
    }

    private static void dispose(ConnectionPool pool) {
        pool.disposeLater().block(Duration.ofSeconds(30));
    }

    private record SerializedEvidence(
            byte[] summary,
            Map<String, byte[]> plans,
            boolean passed
    ) {
        SerializedEvidence {
            summary = summary.clone();
            plans = Map.copyOf(plans);
        }
    }

    private record PendingEvidence(Path directory, SerializedEvidence evidence) {
    }

    private record QueryCase(
            String name,
            AuditQueryFilter filter,
            Instant snapshotAt,
            String planSql,
            List<Object> planParameters,
            String expectedIndex,
            List<String> sensitiveValues
    ) {
    }

    private record QueryCacheMeasurement(
            double firstPassMillis,
            double warmP95Millis,
            int warmSamples
    ) {
        boolean passes(Profile expected) {
            return firstPassMillis <= expected.firstPassQueryBudgetMillis()
                    && warmP95Millis <= expected.warmQueryBudgetMillis()
                    && warmSamples == expected.warmSamplesPerFilter();
        }
    }

    private record WorkerFailureEvidence(String category, String exceptionClass) {
    }

    private record WorkerFailure(String category, String exceptionClass, Throwable cause) {
        WorkerFailureEvidence safeEvidence() {
            return new WorkerFailureEvidence(category, exceptionClass);
        }
    }

    private record WorkloadResult(
            WorkloadMeasurements measurements,
            List<WorkerFailure> failures
    ) {
        void throwIfFailed() {
            if (failures.isEmpty()) {
                return;
            }
            WorkerFailure first = failures.getFirst();
            AssertionError safeFailure = new AssertionError(
                    "Synthetic Audit " + first.category() + " worker failed with " + first.exceptionClass()
            );
            safeFailure.setStackTrace(first.cause().getStackTrace());
            throw safeFailure;
        }
    }

    private record CompletionPayloadFacts(
            int eventCount,
            long aggregateDeletedCount,
            boolean metadataAllowlistOnly,
            boolean changesEmpty,
            boolean deletedMarkersAbsent,
            long leakedDeletedEventIds
    ) {
        Map<String, Object> asMap() {
            return Map.of(
                    "eventCount", eventCount,
                    "aggregateDeletedCount", aggregateDeletedCount,
                    "metadataAllowlistOnly", metadataAllowlistOnly,
                    "changesEmpty", changesEmpty,
                    "deletedMarkersAbsent", deletedMarkersAbsent,
                    "leakedDeletedEventIds", leakedDeletedEventIds
            );
        }

        boolean passes(Profile expected) {
            return eventCount == expected.retentionBatches()
                    && aggregateDeletedCount == expected.expectedDeletedRows()
                    && metadataAllowlistOnly
                    && changesEmpty
                    && deletedMarkersAbsent
                    && leakedDeletedEventIds == 0L;
        }
    }

    private record WorkloadMeasurements(
            double durationSeconds,
            Double appendP95Millis,
            Double readP95Millis,
            Double retentionDryRunMaxOf4Millis,
            Double retentionPurgeMaxOf4Millis,
            int appendSamples,
            int readSamples,
            int retentionDryRunSamples,
            int retentionPurgeSamples,
            int successfulWrites,
            int successfulReads,
            int deletedRows,
            int retentionBatches,
            List<WorkerFailureEvidence> workerFailures,
            int temporalColoadAppendSamples,
            int temporalColoadReadSamples
    ) {
        Map<String, Object> asMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("durationSeconds", durationSeconds);
            result.put("appendP95Millis", appendP95Millis);
            result.put("readP95Millis", readP95Millis);
            result.put("retentionDryRunMaxOf4Millis", retentionDryRunMaxOf4Millis);
            result.put("retentionPurgeMaxOf4Millis", retentionPurgeMaxOf4Millis);
            result.put("appendSamples", appendSamples);
            result.put("readSamples", readSamples);
            result.put("retentionDryRunSamples", retentionDryRunSamples);
            result.put("retentionPurgeSamples", retentionPurgeSamples);
            result.put("successfulWrites", successfulWrites);
            result.put("successfulReads", successfulReads);
            result.put("deletedRows", deletedRows);
            result.put("retentionBatches", retentionBatches);
            result.put("workerErrors", workerFailures.size());
            result.put("workerFailures", workerFailures);
            result.put("temporalColoadAppendSamples", temporalColoadAppendSamples);
            result.put("temporalColoadReadSamples", temporalColoadReadSamples);
            return java.util.Collections.unmodifiableMap(result);
        }

        boolean passes(Profile expected) {
            return durationSeconds >= expected.soakDuration().toMillis() / 1_000.0d
                    && durationSeconds <= expected.soakDuration().plusSeconds(30).toMillis() / 1_000.0d
                    && within(appendP95Millis, expected.appendBudgetMillis())
                    && within(readP95Millis, expected.warmQueryBudgetMillis())
                    && within(retentionDryRunMaxOf4Millis, expected.retentionDryRunBudgetMillis())
                    && within(retentionPurgeMaxOf4Millis, expected.retentionPurgeBudgetMillis())
                    && appendSamples > 0
                    && readSamples > 0
                    && retentionDryRunSamples == expected.retentionBatches()
                    && retentionPurgeSamples == expected.retentionBatches()
                    && successfulWrites > 0
                    && successfulWrites == appendSamples
                    && successfulReads > 0
                    && successfulReads == readSamples
                    && deletedRows == expected.expectedDeletedRows()
                    && retentionBatches == expected.retentionBatches()
                    && workerFailures.isEmpty()
                    && temporalColoadAppendSamples > 0
                    && temporalColoadReadSamples > 0;
        }

        private static boolean within(Double actual, double budget) {
            return actual != null && actual <= budget;
        }
    }

    private record Profile(
            int datasetRows,
            int expiredRows,
            int writerThreads,
            int readerThreads,
            int writerOperationsPerSecond,
            int readerOperationsPerSecond,
            int retentionBatchSize,
            int retentionBatches,
            int warmSamplesPerFilter,
            Duration soakDuration,
            Duration workloadTimeout,
            double appendBudgetMillis,
            double warmQueryBudgetMillis,
            double firstPassQueryBudgetMillis,
            double retentionDryRunBudgetMillis,
            double retentionPurgeBudgetMillis
    ) {
        static Profile fromSystemProperties() {
            int datasetRows = integer("audit.retention.soak.datasetRows", 1_000_000);
            if (datasetRows < 1_000_000) {
                throw new IllegalArgumentException(
                        "Synthetic Audit retention-soak profile requires at least 1,000,000 online rows"
                );
            }
            int batchSize = boundedInteger("audit.retention.soak.batchSize", 5_000, 1, 5_000);
            int batches = RETENTION_BATCHES;
            int expectedDeleted = Math.multiplyExact(batchSize, batches);
            int expiredRows = integer("audit.retention.soak.expiredRows", expectedDeleted);
            if (expiredRows < expectedDeleted) {
                throw new IllegalArgumentException(
                        "audit.retention.soak.expiredRows must cover every configured retention batch"
                );
            }
            int durationSeconds = boundedInteger("audit.retention.soak.durationSeconds", 30, 30, 600);
            return new Profile(
                    datasetRows,
                    expiredRows,
                    boundedInteger("audit.retention.soak.writerThreads", 4, 1, 16),
                    boundedInteger("audit.retention.soak.readerThreads", 4, 1, 16),
                    boundedInteger("audit.retention.soak.writerOperationsPerSecond", 10, 1, 100),
                    boundedInteger("audit.retention.soak.readerOperationsPerSecond", 10, 1, 100),
                    batchSize,
                    batches,
                    boundedInteger("audit.retention.soak.warmSamplesPerFilter", 20, 10, 100),
                    Duration.ofSeconds(durationSeconds),
                    Duration.ofSeconds(durationSeconds + 180L),
                    decimal("audit.retention.soak.appendBudgetMillis", 25.0d),
                    decimal("audit.retention.soak.warmQueryBudgetMillis", 400.0d),
                    decimal("audit.retention.soak.firstPassQueryBudgetMillis", 1_000.0d),
                    decimal("audit.retention.soak.dryRunBudgetMillis", 1_000.0d),
                    decimal("audit.retention.soak.purgeBudgetMillis", 5_000.0d)
            );
        }

        int expectedDeletedRows() {
            return Math.multiplyExact(retentionBatchSize, retentionBatches);
        }

        Map<String, Object> asMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("name", "synthetic-retention-soak");
            result.put("writerThreads", writerThreads);
            result.put("readerThreads", readerThreads);
            result.put("writerOperationsPerSecond", writerOperationsPerSecond);
            result.put("readerOperationsPerSecond", readerOperationsPerSecond);
            result.put("retentionBatchSize", retentionBatchSize);
            result.put("retentionBatches", retentionBatches);
            result.put("warmSamplesPerFilter", warmSamplesPerFilter);
            result.put("soakDurationSeconds", soakDuration.toSeconds());
            return Map.copyOf(result);
        }

        Map<String, Double> budgets() {
            return Map.of(
                    "PERF-001_RETENTION_TEMPORAL_COLOAD_APPEND_P95", appendBudgetMillis,
                    "PERF-002_HIGH_CARDINALITY_SUPPLEMENT_WARM_P95", warmQueryBudgetMillis,
                    "FIRST_PASS_HIGH_CARD_MAX", firstPassQueryBudgetMillis,
                    "RETENTION_DRY_RUN_BATCH_MAX_OF_4", retentionDryRunBudgetMillis,
                    "RETENTION_PURGE_BATCH_MAX_OF_4", retentionPurgeBudgetMillis
            );
        }

        private static int integer(String property, int defaultValue) {
            int value = Integer.parseInt(System.getProperty(property, Integer.toString(defaultValue)));
            if (value < 1) {
                throw new IllegalArgumentException(property + " must be positive");
            }
            return value;
        }

        private static int boundedInteger(String property, int defaultValue, int minimum, int maximum) {
            int value = integer(property, defaultValue);
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException(
                        property + " must be between " + minimum + " and " + maximum
                );
            }
            return value;
        }

        private static double decimal(String property, double defaultValue) {
            double value = Double.parseDouble(System.getProperty(property, Double.toString(defaultValue)));
            if (!Double.isFinite(value) || value <= 0.0d) {
                throw new IllegalArgumentException(property + " must be a positive finite number");
            }
            return value;
        }
    }

    @FunctionalInterface
    private interface CheckedAction {
        void run() throws Exception;
    }
}
