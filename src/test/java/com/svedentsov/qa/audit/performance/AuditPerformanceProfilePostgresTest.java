package com.svedentsov.qa.audit.performance;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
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
import java.util.concurrent.atomic.AtomicInteger;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in, synthetic PostgreSQL baseline for Audit. This test deliberately does not present
 * container measurements as production evidence. The dedicated Gradle tasks select either a
 * bounded CI smoke profile or the one-million-row full profile.
 */
@EnabledIfSystemProperty(named = "audit.performance.enabled", matches = "true")
class AuditPerformanceProfilePostgresTest {

    private static final String QUERY_PASSWORD = "audit-performance-query-password";
    private static final String IMAGE = "postgres:16-alpine";
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(IMAGE)
            .withDatabaseName("qa_agent_platform_audit_performance")
            .withUsername("qa")
            .withPassword("qa");
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    private static Profile profile;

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
    }

    @AfterAll
    static void tearDown() {
        POSTGRES.stop();
    }

    @Test
    void measuresConcurrentIngestionAndReadBudgetsWithPlanEvidence() throws Exception {
        Instant startedAt = Instant.now();
        long seedStarted = System.nanoTime();
        seedDataset();
        double seedSeconds = elapsedMillis(seedStarted) / 1_000.0d;

        DatasetFacts facts = datasetFacts();
        assertThat(facts.rows()).isEqualTo(profile.rows());
        List<UUID> anchors = anchors();
        assertThat(anchors).isNotEmpty();

        Measurements measurements = runConcurrentWorkload(anchors);
        Map<String, String> plans = explainPlans(anchors.getFirst());
        Path reportDirectory = writeEvidence(startedAt, seedSeconds, facts, measurements, plans);

        assertBudget("PERF-001 critical append", measurements.appendP95Millis(),
                profile.appendBudgetMillis());
        assertBudget("PERF-002 first list page", measurements.listP95Millis(),
                profile.listBudgetMillis());
        assertBudget("PERF-003 detail", measurements.detailP95Millis(),
                profile.detailBudgetMillis());
        assertBudget("PERF-004 related", measurements.relatedP95Millis(),
                profile.relatedBudgetMillis());

        assertIndexPlan(plans.get("list"), "ix_audit_events_category", "ix_audit_events_occurred");
        assertIndexPlan(plans.get("detail"), "audit_events_pkey");
        assertIndexPlan(plans.get("new-events"), "ix_audit_events_recorded");
        assertIndexPlan(plans.get("related"),
                "ix_audit_events_run", "ix_audit_events_task", "ix_audit_events_target");
        assertThat(reportDirectory.resolve("summary.json")).exists();
    }

    private static void seedDataset() throws Exception {
        String sql = """
                INSERT INTO audit_events (
                    event_id, event_type, schema_version, category,
                    occurred_at, observed_at, recorded_at, environment,
                    action, outcome, severity, summary_code,
                    actor_type, actor_id,
                    initiator_type, initiator_id,
                    target_type, target_id,
                    resource_scope_type,
                    task_id, run_id,
                    source_system, source_record_type, source_record_id, source_sequence,
                    provenance, changes, metadata,
                    data_classification, redaction_status, retention_class,
                    canonical_payload, integrity_hash
                )
                SELECT
                    md5('audit-event-' || source_number)::UUID,
                    definition.event_type,
                    1,
                    definition.category,
                    clock_timestamp() - make_interval(
                        secs => ((source_number - 1)::BIGINT * 2592000 / %d)::INTEGER
                    ),
                    clock_timestamp() - make_interval(
                        secs => ((source_number - 1)::BIGINT * 2592000 / %d)::INTEGER
                    ),
                    clock_timestamp() - make_interval(
                        secs => ((source_number - 1)::BIGINT * 2592000 / %d)::INTEGER
                    ),
                    'performance',
                    definition.action,
                    definition.outcome,
                    definition.severity,
                    'audit.' || definition.event_type,
                    CASE WHEN definition.event_type = 'agent.run.completed' THEN 'AGENT' ELSE 'HUMAN' END,
                    'synthetic-user-' || (source_number %% 10000),
                    CASE WHEN definition.event_type = 'agent.run.completed' THEN 'HUMAN' END,
                    CASE WHEN definition.event_type = 'agent.run.completed'
                         THEN 'synthetic-user-' || (source_number %% 10000) END,
                    'SYNTHETIC_TARGET',
                    'synthetic-target-' || ((source_number - 1) / 5),
                    'INSTANCE',
                    md5('audit-task-' || ((source_number - 1) / 10))::UUID,
                    md5('audit-run-' || ((source_number - 1) / 20))::UUID,
                    'audit-performance',
                    'synthetic_event',
                    'seed-' || source_number,
                    0,
                    'NATIVE',
                    '[]'::JSONB,
                    '{}'::JSONB,
                    definition.classification,
                    'NOT_REQUIRED',
                    definition.retention_class,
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
                        'source', 'synthetic-performance',
                        'sequence', source_number
                    )::TEXT AS canonical
                ) payload
                """.formatted(profile.rows(), profile.rows(), profile.rows(), profile.rows());
        try (Connection connection = ownerConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("SET synchronous_commit = off");
            statement.executeUpdate(sql);
            statement.execute("ANALYZE audit_events");
        }
    }

    private static Measurements runConcurrentWorkload(List<UUID> anchors) throws Exception {
        ConcurrentLinkedQueue<Long> appendNanos = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Long> listNanos = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Long> detailNanos = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Long> relatedNanos = new ConcurrentLinkedQueue<>();
        AtomicInteger activeWriters = new AtomicInteger();
        AtomicInteger peakConcurrentWriters = new AtomicInteger();
        int workerCount = profile.writerThreads() + profile.readerThreads();
        CountDownLatch ready = new CountDownLatch(workerCount);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(workerCount);
        List<Future<?>> futures = new ArrayList<>();
        long workloadStarted = System.nanoTime();
        try {
            for (int worker = 0; worker < profile.writerThreads(); worker++) {
                int writer = worker;
                futures.add(workers.submit(() -> writeEvents(
                        writer, ready, start, appendNanos, activeWriters, peakConcurrentWriters
                )));
            }
            for (int worker = 0; worker < profile.readerThreads(); worker++) {
                int reader = worker;
                futures.add(workers.submit(() -> readEvents(
                        reader, anchors, ready, start, listNanos, detailNanos, relatedNanos
                )));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(profile.workloadTimeout().toSeconds(), TimeUnit.SECONDS);
            }
        } finally {
            start.countDown();
            workers.shutdownNow();
            assertThat(workers.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }
        double workloadSeconds = elapsedMillis(workloadStarted) / 1_000.0d;
        int writes = profile.writerThreads() * profile.writesPerThread();
        return new Measurements(
                percentile95Millis(appendNanos),
                percentile95Millis(listNanos),
                percentile95Millis(detailNanos),
                percentile95Millis(relatedNanos),
                writes / workloadSeconds,
                peakConcurrentWriters.get(),
                appendNanos.size(), listNanos.size(), detailNanos.size(), relatedNanos.size()
        );
    }

    private static void writeEvents(
            int writer,
            CountDownLatch ready,
            CountDownLatch start,
            ConcurrentLinkedQueue<Long> appendNanos,
            AtomicInteger activeWriters,
            AtomicInteger peakConcurrentWriters
    ) {
        String sql = """
                WITH payload AS (SELECT ?::TEXT AS canonical)
                INSERT INTO audit_events (
                    event_id, event_type, schema_version, category,
                    occurred_at, observed_at, recorded_at, environment,
                    action, outcome, severity, summary_code,
                    actor_type, actor_id, target_type, target_id, resource_scope_type,
                    task_id, run_id,
                    source_system, source_record_type, source_record_id, source_sequence,
                    provenance, changes, metadata,
                    data_classification, redaction_status, retention_class,
                    canonical_payload, integrity_hash
                )
                SELECT
                    ?, 'system.settings.updated', 1, 'CONTROL_PLANE',
                    clock_timestamp(), clock_timestamp(), clock_timestamp(), 'performance',
                    'updated', 'SUCCESS', 'INFO', 'audit.system.settings.updated',
                    'SYSTEM', 'audit-performance-writer',
                    'SYNTHETIC_TARGET', ?, 'INSTANCE', ?, ?,
                    'audit-performance', 'concurrent_event', ?, 0,
                    'NATIVE', '[]'::JSONB,
                    '{}'::JSONB,
                    'SENSITIVE', 'NOT_REQUIRED', 'CONTROL_PLANE',
                    payload.canonical,
                    encode(digest(convert_to(payload.canonical, 'UTF8'), 'sha256'), 'hex')
                FROM payload
                """;
        ready.countDown();
        await(start);
        try (Connection connection = ownerConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            connection.createStatement().execute("SET synchronous_commit = on");
            for (int operation = 0; operation < profile.writesPerThread(); operation++) {
                String sourceId = "live-" + writer + '-' + operation + '-' + UUID.randomUUID();
                String canonical = "{\"schemaVersion\":1,\"source\":\"synthetic-live\",\"id\":\""
                        + sourceId + "\"}";
                statement.setString(1, canonical);
                statement.setObject(2, UUID.randomUUID());
                statement.setString(3, "live-target-" + writer + '-' + operation);
                statement.setObject(4, UUID.randomUUID());
                statement.setObject(5, UUID.randomUUID());
                statement.setString(6, sourceId);
                long started = System.nanoTime();
                int active = activeWriters.incrementAndGet();
                peakConcurrentWriters.accumulateAndGet(active, Math::max);
                try {
                    statement.executeUpdate();
                    appendNanos.add(System.nanoTime() - started);
                } finally {
                    activeWriters.decrementAndGet();
                }
            }
        } catch (Exception exception) {
            throw new IllegalStateException("Synthetic Audit writer failed", exception);
        }
    }

    private static void readEvents(
            int reader,
            List<UUID> anchors,
            CountDownLatch ready,
            CountDownLatch start,
            ConcurrentLinkedQueue<Long> listNanos,
            ConcurrentLinkedQueue<Long> detailNanos,
            ConcurrentLinkedQueue<Long> relatedNanos
    ) {
        String listSql = """
                SELECT event_id
                  FROM audit_events
                 WHERE occurred_at >= clock_timestamp() - interval '24 hours'
                   AND occurred_at < clock_timestamp() + interval '1 minute'
                   AND recorded_at <= clock_timestamp()
                   AND category = ?
                 ORDER BY occurred_at DESC, event_id DESC
                 LIMIT 50
                """;
        String detailSql = "SELECT event_id, event_type, outcome FROM audit_events WHERE event_id = ?";
        String relatedSql = """
                WITH anchor AS (
                    SELECT event_id, causation_event_id, run_id, task_id, target_type, target_id
                      FROM audit_events
                     WHERE event_id = ?
                )
                SELECT event.event_id
                  FROM audit_events event
                  CROSS JOIN anchor
                 WHERE event.event_id <> anchor.event_id
                   AND (
                        event.causation_event_id = anchor.event_id
                     OR anchor.causation_event_id = event.event_id
                     OR (event.run_id IS NOT NULL AND event.run_id = anchor.run_id)
                     OR (event.task_id IS NOT NULL AND event.task_id = anchor.task_id)
                     OR (event.target_type IS NOT NULL AND event.target_type = anchor.target_type
                         AND event.target_id = anchor.target_id)
                   )
                 ORDER BY event.occurred_at DESC, event.event_id DESC
                 LIMIT 100
                """;
        ready.countDown();
        await(start);
        try (Connection connection = queryConnection();
             PreparedStatement list = connection.prepareStatement(listSql);
             PreparedStatement detail = connection.prepareStatement(detailSql);
             PreparedStatement related = connection.prepareStatement(relatedSql)) {
            connection.createStatement().execute("SET statement_timeout = '5s'");
            for (int operation = 0; operation < profile.readsPerThread(); operation++) {
                UUID anchor = anchors.get((reader * profile.readsPerThread() + operation) % anchors.size());
                list.setString(1, categories().get(operation % categories().size()));
                executeAndMeasure(list, listNanos);
                detail.setObject(1, anchor);
                executeAndMeasure(detail, detailNanos);
                related.setObject(1, anchor);
                executeAndMeasure(related, relatedNanos);
            }
        } catch (Exception exception) {
            throw new IllegalStateException("Synthetic Audit reader failed", exception);
        }
    }

    private static void executeAndMeasure(
            PreparedStatement statement,
            ConcurrentLinkedQueue<Long> measurements
    ) throws Exception {
        long started = System.nanoTime();
        try (ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                rows.getObject(1);
            }
        }
        measurements.add(System.nanoTime() - started);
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

    private static DatasetFacts datasetFacts() throws Exception {
        try (Connection connection = queryConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT count(*) AS row_count,
                            percentile_cont(0.95) WITHIN GROUP (
                                ORDER BY octet_length(canonical_payload)
                                       + octet_length(changes::TEXT)
                                       + octet_length(metadata::TEXT)
                            ) AS p95_payload_bytes,
                            count(*) FILTER (
                                WHERE occurred_at >= clock_timestamp() - interval '24 hours'
                            ) AS latest_day_count,
                            count(DISTINCT actor_id) AS actor_cardinality,
                            count(DISTINCT target_id) AS target_cardinality
                       FROM audit_events
                     """)) {
            assertThat(rows.next()).isTrue();
            return new DatasetFacts(
                    rows.getLong("row_count"),
                    rows.getDouble("p95_payload_bytes"),
                    rows.getLong("latest_day_count"),
                    rows.getLong("actor_cardinality"),
                    rows.getLong("target_cardinality"),
                    distribution(connection, "source_system"),
                    distribution(connection, "category"),
                    distribution(connection, "event_type")
            );
        }
    }

    private static Map<String, Long> distribution(Connection connection, String column) throws Exception {
        if (!List.of("source_system", "category", "event_type").contains(column)) {
            throw new IllegalArgumentException("Unsupported Audit performance distribution");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT " + column + ", count(*) FROM audit_events GROUP BY " + column
                             + " ORDER BY " + column
             )) {
            Map<String, Long> distribution = new LinkedHashMap<>();
            while (rows.next()) {
                distribution.put(rows.getString(1), rows.getLong(2));
            }
            return Map.copyOf(distribution);
        }
    }

    private static Map<String, String> explainPlans(UUID anchor) throws Exception {
        Map<String, String> plans = new LinkedHashMap<>();
        try (Connection connection = queryConnection()) {
            plans.put("list", explain(connection, """
                    SELECT event_id
                      FROM audit_events
                     WHERE occurred_at >= clock_timestamp() - interval '24 hours'
                       AND occurred_at < clock_timestamp() + interval '1 minute'
                       AND recorded_at <= clock_timestamp()
                       AND category = 'SECURITY_ACCESS'
                     ORDER BY occurred_at DESC, event_id DESC
                     LIMIT 50
                    """));
            plans.put("detail", explain(connection,
                    "SELECT event_id, event_type, outcome FROM audit_events WHERE event_id = '"
                            + anchor + "'::UUID"));
            plans.put("new-events", explain(connection, """
                    SELECT recorded_at
                      FROM audit_events
                     WHERE recorded_at > clock_timestamp() - interval '1 hour'
                     ORDER BY recorded_at DESC, event_id DESC
                     LIMIT 1
                    """));
            plans.put("related", explain(connection, """
                    WITH anchor AS (
                        SELECT event_id, causation_event_id, run_id, task_id, target_type, target_id
                          FROM audit_events
                         WHERE event_id = '%s'::UUID
                    )
                    SELECT event.event_id
                      FROM audit_events event
                      CROSS JOIN anchor
                     WHERE event.event_id <> anchor.event_id
                       AND (
                            event.causation_event_id = anchor.event_id
                         OR anchor.causation_event_id = event.event_id
                         OR (event.run_id IS NOT NULL AND event.run_id = anchor.run_id)
                         OR (event.task_id IS NOT NULL AND event.task_id = anchor.task_id)
                         OR (event.target_type IS NOT NULL AND event.target_type = anchor.target_type
                             AND event.target_id = anchor.target_id)
                       )
                     ORDER BY event.occurred_at DESC, event.event_id DESC
                     LIMIT 100
                    """.formatted(anchor)));
        }
        return Map.copyOf(plans);
    }

    private static String explain(Connection connection, String query) throws Exception {
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "EXPLAIN (ANALYZE, BUFFERS, WAL, FORMAT JSON) " + query
             )) {
            assertThat(rows.next()).isTrue();
            return rows.getString(1);
        }
    }

    private static Path writeEvidence(
            Instant startedAt,
            double seedSeconds,
            DatasetFacts facts,
            Measurements measurements,
            Map<String, String> plans
    ) throws Exception {
        Path directory = Path.of(System.getProperty(
                "audit.performance.reportDir", "build/reports/audit-performance"
        )).resolve(profile.name());
        Files.createDirectories(directory);
        for (Map.Entry<String, String> plan : plans.entrySet()) {
            Files.writeString(directory.resolve(plan.getKey() + "-plan.json"), plan.getValue());
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("evidenceType", "SYNTHETIC_AUDIT_PERFORMANCE_BASELINE");
        evidence.put("synthetic", true);
        evidence.put("productionMeasurement", false);
        evidence.put("limitation",
                "Testcontainers baseline; requires a separately approved production-like stage profile and production observation.");
        evidence.put("profile", profile.name());
        evidence.put("buildId", System.getProperty("audit.performance.buildId", "local-unassigned"));
        evidence.put("startedAt", startedAt.toString());
        evidence.put("finishedAt", Instant.now().toString());
        evidence.put("postgresImage", IMAGE);
        evidence.put("rows", facts.rows());
        evidence.put("p95PayloadBytes", facts.p95PayloadBytes());
        evidence.put("latestDayCount", facts.latestDayCount());
        evidence.put("actorCardinality", facts.actorCardinality());
        evidence.put("targetCardinality", facts.targetCardinality());
        evidence.put("sourceSystemDistribution", facts.sourceSystemDistribution());
        evidence.put("categoryDistribution", facts.categoryDistribution());
        evidence.put("eventTypeDistribution", facts.eventTypeDistribution());
        evidence.put("seedSeconds", seedSeconds);
        evidence.put("writerThreads", profile.writerThreads());
        evidence.put("readerThreads", profile.readerThreads());
        evidence.put("measurements", measurements.asMap());
        evidence.put("budgetsMillis", profile.budgets());
        evidence.put("planFiles", plans.keySet().stream()
                .map(name -> name + "-plan.json")
                .sorted(Comparator.naturalOrder())
                .toList());
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(directory.resolve("summary.json").toFile(), evidence);
        return directory;
    }

    private static void assertBudget(String name, double actualMillis, double budgetMillis) {
        assertThat(actualMillis)
                .as("%s p95 on synthetic %s profile", name, profile.name())
                .isLessThanOrEqualTo(budgetMillis);
    }

    private static void assertIndexPlan(String plan, String... expectedIndexes) {
        assertThat(plan).as("EXPLAIN JSON must be present").isNotBlank();
        assertThat(plan).doesNotContain("\"Node Type\": \"Seq Scan\"");
        assertThat(List.of(expectedIndexes).stream().anyMatch(plan::contains))
                .as("plan should use one of %s", List.of(expectedIndexes))
                .isTrue();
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

    private static Connection ownerConnection() throws Exception {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
    }

    private static Connection queryConnection() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), "qa_audit_query", QUERY_PASSWORD);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for synthetic Audit workload start");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Synthetic Audit workload interrupted", exception);
        }
    }

    private static List<String> categories() {
        return List.of(
                "SECURITY_ACCESS", "CONTROL_PLANE", "USER_ACTIVITY",
                "AGENT_LIFECYCLE", "SYSTEM_OPERATION", "INTEGRATION"
        );
    }

    private record DatasetFacts(
            long rows,
            double p95PayloadBytes,
            long latestDayCount,
            long actorCardinality,
            long targetCardinality,
            Map<String, Long> sourceSystemDistribution,
            Map<String, Long> categoryDistribution,
            Map<String, Long> eventTypeDistribution
    ) {
    }

    private record Measurements(
            double appendP95Millis,
            double listP95Millis,
            double detailP95Millis,
            double relatedP95Millis,
            double writesPerSecond,
            int peakConcurrentWriters,
            int appendSamples,
            int listSamples,
            int detailSamples,
            int relatedSamples
    ) {
        Map<String, Object> asMap() {
            return Map.of(
                    "appendP95Millis", appendP95Millis,
                    "listP95Millis", listP95Millis,
                    "detailP95Millis", detailP95Millis,
                    "relatedP95Millis", relatedP95Millis,
                    "writesPerSecond", writesPerSecond,
                    "peakConcurrentWriters", peakConcurrentWriters,
                    "appendSamples", appendSamples,
                    "listSamples", listSamples,
                    "detailSamples", detailSamples,
                    "relatedSamples", relatedSamples
            );
        }
    }

    private record Profile(
            String name,
            int rows,
            int writerThreads,
            int readerThreads,
            int writesPerThread,
            int readsPerThread,
            double appendBudgetMillis,
            double listBudgetMillis,
            double detailBudgetMillis,
            double relatedBudgetMillis,
            Duration workloadTimeout
    ) {
        static Profile fromSystemProperties() {
            String name = System.getProperty("audit.performance.profile", "smoke");
            if (!List.of("smoke", "full").contains(name)) {
                throw new IllegalArgumentException("Audit performance profile must be smoke or full");
            }
            boolean full = "full".equals(name);
            int rows = integer("audit.performance.rows", full ? 1_000_000 : 100_000);
            int minimumRows = full ? 1_000_000 : 50_000;
            if (rows < minimumRows) {
                throw new IllegalArgumentException(
                        "Audit performance " + name + " profile requires at least " + minimumRows + " rows"
                );
            }
            return new Profile(
                    name,
                    rows,
                    integer("audit.performance.writerThreads", full ? 4 : 2),
                    integer("audit.performance.readerThreads", full ? 4 : 2),
                    integer("audit.performance.writesPerThread", full ? 500 : 100),
                    integer("audit.performance.readsPerThread", full ? 100 : 30),
                    decimal("audit.performance.appendBudgetMillis", 25.0d),
                    decimal("audit.performance.listBudgetMillis", 400.0d),
                    decimal("audit.performance.detailBudgetMillis", 250.0d),
                    decimal("audit.performance.relatedBudgetMillis", 500.0d),
                    Duration.ofMinutes(integer("audit.performance.timeoutMinutes", full ? 15 : 5))
            );
        }

        Map<String, Double> budgets() {
            return Map.of(
                    "PERF-001", appendBudgetMillis,
                    "PERF-002", listBudgetMillis,
                    "PERF-003", detailBudgetMillis,
                    "PERF-004", relatedBudgetMillis
            );
        }

        private static int integer(String property, int defaultValue) {
            int value = Integer.parseInt(System.getProperty(property, Integer.toString(defaultValue)));
            if (value < 1) {
                throw new IllegalArgumentException(property + " must be positive");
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
}
