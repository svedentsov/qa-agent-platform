package com.svedentsov.qa.audit.performance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AuditEventFactory;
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
import com.svedentsov.qa.audit.export.AuditExportArtifactStore;
import com.svedentsov.qa.audit.export.AuditExportFormat;
import com.svedentsov.qa.audit.export.AuditExportJob;
import com.svedentsov.qa.audit.export.AuditExportRowSource;
import com.svedentsov.qa.audit.export.AuditExportSerializer;
import com.svedentsov.qa.audit.export.AuditExportStatus;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditEventStore;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditQueryRepository;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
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

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * EXP-007/PERF-007 synthetic full-profile contract. The measured export traverses the same
 * repository, server-authorized scope, immutable filter/snapshot and serializer used by the
 * production worker. Testcontainers results are deliberately labelled non-production evidence.
 */
@EnabledIfSystemProperty(named = "audit.export.performance.enabled", matches = "true")
class AuditExportPerformancePostgresTest {

    private static final String IMAGE = "postgres:16-alpine";
    private static final String QUERY_PASSWORD = "audit-export-performance-query-password";
    private static final String EXPORT_SOURCE = "audit-export-performance";
    private static final String LIVE_SOURCE = "audit-export-performance-live";
    private static final int EXPORT_ROWS = 100_000;
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final AuditAuthorizedScope SCOPE = AuditAuthorizedScope.instanceAdmin(
            "synthetic-export-performance-admin",
            List.of("ROLE_ADMIN", "AUDIT_VIEW", "AUDIT_EXPORT")
    );
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(IMAGE)
            .withDatabaseName("qa_agent_platform_audit_export_performance")
            .withUsername("qa")
            .withPassword("qa");

    private static Profile profile;
    private static ConnectionPool ownerPool;
    private static ConnectionPool queryPool;
    private static PostgresAuditEventStore eventStore;
    private static PostgresAuditQueryRepository repository;
    private static AuditExportRowSource rowSource;
    private static AuditExportSerializer serializer;
    private static AuditEventFactory eventFactory;

    @BeforeAll
    static void setUp() throws Exception {
        profile = Profile.fromSystemProperties();
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_query LOGIN PASSWORD '" + QUERY_PASSWORD + "'");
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
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .baselineVersion("410")
                .target("430")
                .load();
        flyway.baseline();
        flyway.migrate();

        ownerPool = pool(r2dbcUrl(POSTGRES.getUsername(), POSTGRES.getPassword()), 8);
        queryPool = pool(r2dbcUrl("qa_audit_query", QUERY_PASSWORD), 12);
        ownerPool.warmup().block(Duration.ofSeconds(30));
        queryPool.warmup().block(Duration.ofSeconds(30));
        DatabaseClient ownerDatabase = DatabaseClient.create(ownerPool);
        DatabaseClient queryDatabase = DatabaseClient.create(queryPool);
        eventFactory = new AuditEventFactory(MAPPER, "performance");
        eventStore = new PostgresAuditEventStore(ownerDatabase, MAPPER, eventFactory);
        repository = new PostgresAuditQueryRepository(queryDatabase, MAPPER);
        rowSource = new AuditExportRowSource(java.util.Optional.of(repository));
        serializer = new AuditExportSerializer(MAPPER);
    }

    @AfterAll
    static void tearDown() {
        if (ownerPool != null) {
            ownerPool.disposeLater().block(Duration.ofSeconds(30));
        }
        if (queryPool != null) {
            queryPool.disposeLater().block(Duration.ofSeconds(30));
        }
        POSTGRES.stop();
    }

    @Test
    void exportsExactlyOneHundredThousandRowsWithoutBreakingConcurrentReadOrAppendBudgets()
            throws Exception {
        Instant startedAt = Instant.now();
        long seedStarted = System.nanoTime();
        seedDataset();
        double seedSeconds = elapsedMillis(seedStarted) / 1_000.0d;
        assertThat(count("SELECT count(*) FROM audit_events")).isEqualTo(profile.datasetRows());

        Instant snapshotAt = Instant.now();
        AuditQueryFilter exportFilter = AuditQueryFilter.parse(Map.of(
                "from", List.of(snapshotAt.minus(Duration.ofDays(31)).toString()),
                "to", List.of(snapshotAt.toString()),
                "sourceSystem", List.of(EXPORT_SOURCE)
        ), snapshotAt);
        AuditExportJob job = exportJob(exportFilter, snapshotAt);
        long authorizedRows = required(rowSource.count(job.filter(), job.authorizedScope())
                .block(Duration.ofSeconds(30)), "authorized export row count");
        assertThat(authorizedRows).isEqualTo(EXPORT_ROWS);

        List<UUID> anchors = anchors();
        assertThat(anchors).hasSize(512);
        ConcurrentMeasurements measurements = runConcurrentWorkload(job, anchors);

        long persistedCriticalWrites = count(
                "SELECT count(*) FROM audit_events WHERE source_system = '" + LIVE_SOURCE + "'"
        );
        int expectedCriticalWrites = profile.writerThreads() * profile.writesPerThread();
        long immutableExportRows = required(rowSource.count(job.filter(), job.authorizedScope())
                .block(Duration.ofSeconds(30)), "post-workload authorized export row count");

        Path report = writeEvidence(
                startedAt, seedSeconds, job, authorizedRows, persistedCriticalWrites,
                immutableExportRows, measurements
        );

        assertThat(measurements.export().rows()).as("PERF-007 exported rows").isEqualTo(EXPORT_ROWS);
        assertThat(measurements.export().durationMillis())
                .as("PERF-007 100k-row export duration on synthetic full profile")
                .isLessThanOrEqualTo(profile.exportBudgetMillis());
        assertBudget("PERF-001 critical append", measurements.appendP95Millis(),
                profile.appendBudgetMillis());
        assertBudget("PERF-002 first list page", measurements.listP95Millis(),
                profile.listBudgetMillis());
        assertBudget("PERF-003 detail", measurements.detailP95Millis(),
                profile.detailBudgetMillis());
        assertBudget("PERF-004 related", measurements.relatedP95Millis(),
                profile.relatedBudgetMillis());
        assertThat(measurements.overlappingAppendSamples()).isPositive();
        assertThat(measurements.overlappingReadSamples()).isPositive();
        assertThat(persistedCriticalWrites).isEqualTo(expectedCriticalWrites);
        assertThat(immutableExportRows).isEqualTo(EXPORT_ROWS);
        assertThat(report.resolve("summary.json")).isRegularFile();
        String persistedEvidence = Files.readString(report.resolve("summary.json"));
        assertThat(persistedEvidence)
                .doesNotContain("filterCanonical", "scopeCanonical", SCOPE.subjectId())
                .doesNotContain(job.filter().canonical(), job.authorizedScope().canonical());
    }

    private static ConcurrentMeasurements runConcurrentWorkload(
            AuditExportJob job,
            List<UUID> anchors
    ) throws Exception {
        ConcurrentLinkedQueue<Long> appendNanos = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Long> listNanos = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Long> detailNanos = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Long> relatedNanos = new ConcurrentLinkedQueue<>();
        AtomicBoolean exportActive = new AtomicBoolean();
        AtomicInteger overlappingAppendSamples = new AtomicInteger();
        AtomicInteger overlappingReadSamples = new AtomicInteger();
        int workerCount = profile.writerThreads() + profile.readerThreads() + 1;
        CountDownLatch ready = new CountDownLatch(workerCount);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch exportStarted = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(workerCount);
        List<Future<?>> workloadFutures = new ArrayList<>();
        try {
            Future<ExportMeasurement> exportFuture = workers.submit(() -> runExport(
                    job, ready, start, exportStarted, exportActive
            ));
            for (int worker = 0; worker < profile.writerThreads(); worker++) {
                int writer = worker;
                workloadFutures.add(workers.submit(() -> writeCriticalEvents(
                        writer, ready, start, exportStarted, exportActive,
                        appendNanos, overlappingAppendSamples
                )));
            }
            for (int worker = 0; worker < profile.readerThreads(); worker++) {
                int reader = worker;
                workloadFutures.add(workers.submit(() -> readEvents(
                        reader, job, anchors, ready, start, exportStarted, exportActive,
                        listNanos, detailNanos, relatedNanos, overlappingReadSamples
                )));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            ExportMeasurement export = exportFuture.get(
                    profile.workloadTimeout().toSeconds(), TimeUnit.SECONDS
            );
            for (Future<?> future : workloadFutures) {
                future.get(profile.workloadTimeout().toSeconds(), TimeUnit.SECONDS);
            }
            return new ConcurrentMeasurements(
                    export,
                    percentile95Millis(appendNanos),
                    percentile95Millis(listNanos),
                    percentile95Millis(detailNanos),
                    percentile95Millis(relatedNanos),
                    appendNanos.size(), listNanos.size(), detailNanos.size(), relatedNanos.size(),
                    overlappingAppendSamples.get(), overlappingReadSamples.get()
            );
        } finally {
            start.countDown();
            exportStarted.countDown();
            workers.shutdownNow();
            assertThat(workers.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }
    }

    private static ExportMeasurement runExport(
            AuditExportJob job,
            CountDownLatch ready,
            CountDownLatch start,
            CountDownLatch exportStarted,
            AtomicBoolean exportActive
    ) {
        ready.countDown();
        await(start);
        exportActive.set(true);
        exportStarted.countDown();
        Path artifact = Path.of(System.getProperty(
                "audit.export.performance.artifactDir", "build/tmp/audit-export-performance"
        )).resolve("synthetic-100k.csv");
        try {
            Files.createDirectories(artifact.getParent());
            Files.deleteIfExists(artifact);
            long started = System.nanoTime();
            AuditExportArtifactStore.ContentSummary content;
            try (OutputStream output = Files.newOutputStream(artifact)) {
                content = serializer.write(
                        output, job, profile.exportPageSize(), EXPORT_ROWS,
                        profile.maximumExportBytes(),
                        (afterOccurredAt, afterEventId, pageSize) -> required(rowSource.page(
                                job.filter(), job.authorizedScope(), job.snapshotAt(),
                                afterOccurredAt, afterEventId, pageSize
                        ).block(Duration.ofSeconds(30)), "export page")
                );
            }
            double durationMillis = elapsedMillis(started);
            assertThat(Files.size(artifact)).isEqualTo(content.byteCount());
            return new ExportMeasurement(content.rowCount(), content.byteCount(), durationMillis);
        } catch (Exception exception) {
            throw new IllegalStateException("Synthetic production-path Audit export failed", exception);
        } finally {
            exportActive.set(false);
            try {
                Files.deleteIfExists(artifact);
            } catch (Exception ignored) {
                // The generated artifact contains synthetic data only; the test temp tree exposes cleanup failures.
            }
        }
    }

    private static void writeCriticalEvents(
            int writer,
            CountDownLatch ready,
            CountDownLatch start,
            CountDownLatch exportStarted,
            AtomicBoolean exportActive,
            ConcurrentLinkedQueue<Long> appendNanos,
            AtomicInteger overlappingSamples
    ) {
        ready.countDown();
        await(start);
        await(exportStarted);
        for (int operation = 0; operation < profile.writesPerThread(); operation++) {
            String sourceId = "critical-" + writer + '-' + operation + '-' + UUID.randomUUID();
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
            long started = System.nanoTime();
            boolean overlapping = exportActive.get();
            eventStore.append(eventFactory.materialize(draft, context))
                    .block(Duration.ofSeconds(30));
            appendNanos.add(System.nanoTime() - started);
            if (overlapping) {
                overlappingSamples.incrementAndGet();
            }
        }
    }

    private static void readEvents(
            int reader,
            AuditExportJob job,
            List<UUID> anchors,
            CountDownLatch ready,
            CountDownLatch start,
            CountDownLatch exportStarted,
            AtomicBoolean exportActive,
            ConcurrentLinkedQueue<Long> listNanos,
            ConcurrentLinkedQueue<Long> detailNanos,
            ConcurrentLinkedQueue<Long> relatedNanos,
            AtomicInteger overlappingSamples
    ) {
        List<AuditQueryFilter> listFilters = categories().stream()
                .map(category -> AuditQueryFilter.parse(Map.of(
                        "from", List.of(job.snapshotAt().minus(Duration.ofHours(24)).toString()),
                        "to", List.of(job.snapshotAt().toString()),
                        "category", List.of(category)
                ), job.snapshotAt()))
                .toList();
        ready.countDown();
        await(start);
        await(exportStarted);
        for (int operation = 0; operation < profile.readsPerThread(); operation++) {
            UUID anchor = anchors.get((reader * profile.readsPerThread() + operation) % anchors.size());
            AuditQueryFilter listFilter = listFilters.get(operation % listFilters.size());
            measure(listNanos, overlappingSamples, exportActive, () -> {
                List<AuditQueryEvent> page = repository.findPage(new AuditQueryRepository.PageRequest(
                        listFilter, job.snapshotAt(), null, null, 50
                ), job.authorizedScope()).block(Duration.ofSeconds(30));
                assertThat(page).isNotNull().isNotEmpty();
            });
            measure(detailNanos, overlappingSamples, exportActive, () -> assertThat(repository
                    .findById(anchor, job.authorizedScope())
                    .block(Duration.ofSeconds(30))).isNotNull());
            measure(relatedNanos, overlappingSamples, exportActive, () -> assertThat(repository
                    .findRelated(anchor, 100, job.authorizedScope())
                    .block(Duration.ofSeconds(30))).isNotNull());
        }
    }

    private static void measure(
            ConcurrentLinkedQueue<Long> samples,
            AtomicInteger overlappingSamples,
            AtomicBoolean exportActive,
            CheckedAction action
    ) {
        long started = System.nanoTime();
        boolean overlapping = exportActive.get();
        try {
            action.run();
        } catch (Exception exception) {
            throw new IllegalStateException("Concurrent synthetic Audit read failed", exception);
        }
        samples.add(System.nanoTime() - started);
        if (overlapping) {
            overlappingSamples.incrementAndGet();
        }
    }

    private static void seedDataset() throws Exception {
        String sql = """
                INSERT INTO audit_events (
                    event_id, event_type, schema_version, category,
                    occurred_at, observed_at, recorded_at, environment,
                    action, outcome, severity, summary_code,
                    actor_type, actor_id, initiator_type, initiator_id,
                    target_type, target_id, resource_scope_type,
                    task_id, run_id,
                    source_system, source_record_type, source_record_id, source_sequence,
                    provenance, changes, metadata,
                    data_classification, redaction_status, retention_class,
                    canonical_payload, integrity_hash
                )
                SELECT
                    md5('audit-export-event-' || source_number)::UUID,
                    definition.event_type, 1, definition.category,
                    clock_timestamp() - make_interval(
                        secs => ((source_number - 1)::BIGINT * 2592000 / %d)::INTEGER
                    ),
                    clock_timestamp() - make_interval(
                        secs => ((source_number - 1)::BIGINT * 2592000 / %d)::INTEGER
                    ),
                    clock_timestamp() - make_interval(
                        secs => ((source_number - 1)::BIGINT * 2592000 / %d)::INTEGER
                    ),
                    'performance', definition.action, definition.outcome, definition.severity,
                    'audit.' || definition.event_type,
                    CASE WHEN definition.event_type = 'agent.run.completed' THEN 'AGENT' ELSE 'HUMAN' END,
                    'synthetic-user-' || (source_number %% 10000),
                    CASE WHEN definition.event_type = 'agent.run.completed' THEN 'HUMAN' END,
                    CASE WHEN definition.event_type = 'agent.run.completed'
                         THEN 'synthetic-user-' || (source_number %% 10000) END,
                    'SYNTHETIC_TARGET', 'synthetic-target-' || ((source_number - 1) / 5),
                    'INSTANCE',
                    md5('audit-export-task-' || ((source_number - 1) / 10))::UUID,
                    md5('audit-export-run-' || ((source_number - 1) / 20))::UUID,
                    CASE WHEN source_number <= %d
                         THEN '%s' ELSE 'audit-export-performance-background' END,
                    'synthetic_event', 'seed-' || source_number, 0,
                    'NATIVE', '[]'::JSONB, '{}'::JSONB,
                    definition.classification, 'NOT_REQUIRED', definition.retention_class,
                    payload.canonical,
                    encode(digest(convert_to(payload.canonical, 'UTF8'), 'sha256'), 'hex')
                FROM generate_series(1, %d) AS series(source_number)
                CROSS JOIN LATERAL (
                    SELECT event_type, category, action, outcome, severity, classification, retention_class
                      FROM (VALUES
                          (0, 'auth.login.succeeded', 'SECURITY_ACCESS', 'succeeded', 'SUCCESS', 'INFO',
                           'SENSITIVE', 'SECURITY_ACCESS'),
                          (1, 'auth.login.failed', 'SECURITY_ACCESS', 'failed', 'FAILURE', 'WARNING',
                           'SENSITIVE', 'SECURITY_ACCESS'),
                          (2, 'access.user.profile_updated', 'SECURITY_ACCESS', 'profile_updated', 'SUCCESS',
                           'INFO', 'SENSITIVE', 'CONTROL_PLANE'),
                          (3, 'agent.run.completed', 'AGENT_LIFECYCLE', 'completed', 'SUCCESS', 'INFO',
                           'INTERNAL', 'AGENT_LIFECYCLE'),
                          (4, 'system.settings.updated', 'CONTROL_PLANE', 'updated', 'SUCCESS', 'INFO',
                           'SENSITIVE', 'CONTROL_PLANE'),
                          (5, 'integration.delivery.failed', 'INTEGRATION', 'failed', 'FAILURE', 'ERROR',
                           'SENSITIVE', 'CONTROL_PLANE')
                      ) AS catalog(
                          selector, event_type, category, action, outcome, severity,
                          classification, retention_class
                      )
                     WHERE catalog.selector = source_number %% 6
                ) definition
                CROSS JOIN LATERAL (
                    SELECT jsonb_build_object(
                        'schemaVersion', 1,
                        'source', 'synthetic-export-performance',
                        'sequence', source_number
                    )::TEXT AS canonical
                ) payload
                """.formatted(
                profile.datasetRows(), profile.datasetRows(), profile.datasetRows(),
                EXPORT_ROWS, EXPORT_SOURCE, profile.datasetRows()
        );
        try (Connection connection = ownerConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("SET synchronous_commit = off");
            statement.executeUpdate(sql);
            statement.execute("ANALYZE audit_events");
        }
    }

    private static AuditExportJob exportJob(AuditQueryFilter filter, Instant snapshotAt) {
        String filterHash = sha256(filter.canonical());
        String scopeHash = sha256(SCOPE.canonical());
        return new AuditExportJob(
                UUID.randomUUID(), SCOPE.subjectId(), SCOPE, scopeHash, filter, filterHash,
                snapshotAt, AuditExportFormat.CSV, "UTC", AuditExportStatus.PROCESSING,
                0, 0L, null, null, null, 0, null,
                snapshotAt, snapshotAt, null, snapshotAt.plus(Duration.ofHours(1))
        );
    }

    private static Path writeEvidence(
            Instant startedAt,
            double seedSeconds,
            AuditExportJob job,
            long authorizedRows,
            long persistedCriticalWrites,
            long immutableExportRows,
            ConcurrentMeasurements measurements
    ) throws Exception {
        Path directory = Path.of(System.getProperty(
                "audit.export.performance.reportDir", "build/reports/audit-export-performance"
        )).resolve("full");
        Files.createDirectories(directory);
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("evidenceType", "SYNTHETIC_AUDIT_EXPORT_PERFORMANCE");
        evidence.put("testIds", List.of(
                "EXP-007", "PERF-007", "PERF-001", "PERF-002", "PERF-003", "PERF-004"
        ));
        evidence.put("synthetic", true);
        evidence.put("productionMeasurement", false);
        evidence.put("profileApprovalScope", "REPOSITORY_DEFINED_SYNTHETIC_FULL_CONTRACT_ONLY");
        evidence.put("limitation",
                "Testcontainers evidence is not an approved production-like stage measurement "
                        + "and does not replace stage load, soak or production observation.");
        evidence.put("profile", "synthetic-full-export");
        evidence.put("buildId", System.getProperty("audit.export.performance.buildId", "local-unassigned"));
        evidence.put("startedAt", startedAt.toString());
        evidence.put("finishedAt", Instant.now().toString());
        evidence.put("postgresImage", IMAGE);
        evidence.put("datasetRows", profile.datasetRows());
        evidence.put("seedSeconds", seedSeconds);
        evidence.put("exportAuthorizedRows", authorizedRows);
        evidence.put("exportRowsAfterConcurrentWrites", immutableExportRows);
        evidence.put("snapshotAt", job.snapshotAt().toString());
        evidence.put("filterProfile", Map.of(
                "windowDays", 31,
                "sourceSystem", EXPORT_SOURCE,
                "snapshotBounded", true
        ));
        evidence.put("filterHash", job.filterHash());
        evidence.put("scopeMode", job.authorizedScope().mode().name());
        evidence.put("scopeHash", job.scopeHash());
        evidence.put("format", job.format().name());
        evidence.put("productionPath", List.of(
                PostgresAuditQueryRepository.class.getName(),
                AuditExportRowSource.class.getName(),
                AuditExportSerializer.class.getName()
        ));
        evidence.put("writerThreads", profile.writerThreads());
        evidence.put("readerThreads", profile.readerThreads());
        evidence.put("persistedCriticalWrites", persistedCriticalWrites);
        evidence.put("measurements", measurements.asMap());
        evidence.put("budgetsMillis", profile.budgets());
        evidence.put("passed", measurements.passes(profile)
                && authorizedRows == EXPORT_ROWS
                && immutableExportRows == EXPORT_ROWS
                && persistedCriticalWrites == (long) profile.writerThreads() * profile.writesPerThread());
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(directory.resolve("summary.json").toFile(), evidence);
        return directory;
    }

    private static List<UUID> anchors() throws Exception {
        try (Connection connection = queryConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT event_id
                       FROM audit_events
                      WHERE run_id IS NOT NULL
                      ORDER BY occurred_at DESC, event_id DESC
                      LIMIT 512
                     """)) {
            List<UUID> result = new ArrayList<>();
            while (rows.next()) {
                result.add(rows.getObject(1, UUID.class));
            }
            return List.copyOf(result);
        }
    }

    private static long count(String sql) throws Exception {
        try (Connection connection = queryConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    private static void assertBudget(String name, double actualMillis, double budgetMillis) {
        assertThat(actualMillis)
                .as("%s p95 during synthetic 100k-row export", name)
                .isLessThanOrEqualTo(budgetMillis);
    }

    private static double percentile95Millis(ConcurrentLinkedQueue<Long> values) {
        assertThat(values).isNotEmpty();
        List<Long> sorted = values.stream().sorted().toList();
        int index = Math.max(0, (int) Math.ceil(sorted.size() * 0.95d) - 1);
        return sorted.get(index) / 1_000_000.0d;
    }

    private static double elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000.0d;
    }

    private static ConnectionPool pool(String url, int maximumSize) {
        return new ConnectionPool(ConnectionPoolConfiguration.builder(ConnectionFactories.get(url))
                .initialSize(Math.min(4, maximumSize))
                .maxSize(maximumSize)
                .maxAcquireTime(Duration.ofSeconds(30))
                .build());
    }

    private static String r2dbcUrl(String username, String password) {
        return "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                username, password, POSTGRES.getHost(),
                POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), POSTGRES.getDatabaseName()
        );
    }

    private static Connection ownerConnection() throws Exception {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
    }

    private static Connection queryConnection() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), "qa_audit_query", QUERY_PASSWORD);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to hash synthetic Audit export contract", exception);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for synthetic Audit export workload");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Synthetic Audit export workload interrupted", exception);
        }
    }

    private static List<String> categories() {
        return List.of("SECURITY_ACCESS", "CONTROL_PLANE", "AGENT_LIFECYCLE", "INTEGRATION");
    }

    private static <T> T required(T value, String description) {
        if (value == null) {
            throw new IllegalStateException("Missing " + description);
        }
        return value;
    }

    @FunctionalInterface
    private interface CheckedAction {
        void run() throws Exception;
    }

    private record ExportMeasurement(int rows, long bytes, double durationMillis) {
        Map<String, Object> asMap() {
            return Map.of(
                    "rows", rows,
                    "bytes", bytes,
                    "durationMillis", durationMillis
            );
        }
    }

    private record ConcurrentMeasurements(
            ExportMeasurement export,
            double appendP95Millis,
            double listP95Millis,
            double detailP95Millis,
            double relatedP95Millis,
            int appendSamples,
            int listSamples,
            int detailSamples,
            int relatedSamples,
            int overlappingAppendSamples,
            int overlappingReadSamples
    ) {
        Map<String, Object> asMap() {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("export", export.asMap());
            values.put("appendP95Millis", appendP95Millis);
            values.put("listP95Millis", listP95Millis);
            values.put("detailP95Millis", detailP95Millis);
            values.put("relatedP95Millis", relatedP95Millis);
            values.put("appendSamples", appendSamples);
            values.put("listSamples", listSamples);
            values.put("detailSamples", detailSamples);
            values.put("relatedSamples", relatedSamples);
            values.put("overlappingAppendSamples", overlappingAppendSamples);
            values.put("overlappingReadSamples", overlappingReadSamples);
            return Map.copyOf(values);
        }

        boolean passes(Profile expected) {
            return export.rows() == EXPORT_ROWS
                    && export.durationMillis() <= expected.exportBudgetMillis()
                    && appendP95Millis <= expected.appendBudgetMillis()
                    && listP95Millis <= expected.listBudgetMillis()
                    && detailP95Millis <= expected.detailBudgetMillis()
                    && relatedP95Millis <= expected.relatedBudgetMillis()
                    && overlappingAppendSamples > 0
                    && overlappingReadSamples > 0;
        }
    }

    private record Profile(
            int datasetRows,
            int writerThreads,
            int readerThreads,
            int writesPerThread,
            int readsPerThread,
            int exportPageSize,
            long maximumExportBytes,
            double exportBudgetMillis,
            double appendBudgetMillis,
            double listBudgetMillis,
            double detailBudgetMillis,
            double relatedBudgetMillis,
            Duration workloadTimeout
    ) {
        static Profile fromSystemProperties() {
            int datasetRows = Integer.parseInt(System.getProperty(
                    "audit.export.performance.datasetRows", "1000000"
            ));
            if (datasetRows < 1_000_000) {
                throw new IllegalArgumentException(
                        "Synthetic Audit export full profile requires at least 1,000,000 online rows"
                );
            }
            return new Profile(
                    datasetRows, 4, 4, 500, 100, 100, 1_073_741_824L,
                    300_000.0d, 25.0d, 400.0d, 250.0d, 500.0d,
                    Duration.ofMinutes(10)
            );
        }

        Map<String, Double> budgets() {
            return Map.of(
                    "PERF-001", appendBudgetMillis,
                    "PERF-002", listBudgetMillis,
                    "PERF-003", detailBudgetMillis,
                    "PERF-004", relatedBudgetMillis,
                    "PERF-007", exportBudgetMillis
            );
        }
    }
}
