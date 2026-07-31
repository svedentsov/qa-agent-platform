package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.MetricStatus;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.OperationalObservation;
import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.pool.ConnectionPoolConfiguration;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.spi.ConnectionFactoryMetadata;
import org.reactivestreams.Publisher;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Tag("push-quality-postgres")
class PostgresPushOperationalDashboardRepositoryTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID FOREIGN_PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW =
            Instant.parse("2026-07-30T08:00:00Z");

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_operational_dashboard")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushOperationalDashboardRepository repository;
    private static ConnectionPool connectionPool;
    private static CountingConnectionFactory countingFactory;

    @BeforeAll
    static void prepareDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE push_evaluation_runs (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        status VARCHAR(24) NOT NULL,
                        run_type VARCHAR(24) NOT NULL,
                        processed_rows BIGINT NOT NULL DEFAULT 0,
                        verdict VARCHAR(16),
                        failure_code VARCHAR(80),
                        created_at TIMESTAMPTZ NOT NULL,
                        uploaded_at TIMESTAMPTZ,
                        started_at TIMESTAMPTZ,
                        completed_at TIMESTAMPTZ,
                        deleted_at TIMESTAMPTZ
                    )
                    """);
            statement.execute("""
                    CREATE VIEW push_quality_product_runs_v1 AS
                    SELECT run.*, statement_timestamp() AS observed_at
                      FROM push_evaluation_runs run
                     WHERE run.deleted_at IS NULL
                    """);
            statement.execute("""
                    CREATE TABLE push_row_evaluations (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        status VARCHAR(24) NOT NULL,
                        trigger VARCHAR(24) NOT NULL,
                        cache_status VARCHAR(16) NOT NULL,
                        failure_code VARCHAR(80),
                        created_at TIMESTAMPTZ NOT NULL,
                        started_at TIMESTAMPTZ,
                        completed_at TIMESTAMPTZ
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_row_evaluation_jobs (
                        row_evaluation_id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        status VARCHAR(24) NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_agentops_publication_outbox (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        status VARCHAR(24) NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_semantic_stage_attempts (
                        id UUID PRIMARY KEY,
                        row_evaluation_id UUID NOT NULL,
                        status VARCHAR(32) NOT NULL,
                        input_tokens INTEGER NOT NULL,
                        output_tokens INTEGER NOT NULL,
                        latency_millis BIGINT NOT NULL,
                        started_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_row_review_decisions (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        action VARCHAR(32) NOT NULL,
                        new_effective_verdict VARCHAR(16) NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_dashboard_snapshots (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        filter_fingerprint VARCHAR(64) NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL,
                        expires_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE push_project_operational_observations (
                        id UUID PRIMARY KEY,
                        project_id UUID NOT NULL,
                        kind VARCHAR(40) NOT NULL,
                        status VARCHAR(24),
                        category VARCHAR(80),
                        duration_millis BIGINT,
                        occurred_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            apply(
                    connection,
                    "V513__Create_push_operational_dashboard_snapshot.sql"
            );
            seed(statement);
        }

        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@"
                        + POSTGRES.getHost() + ":"
                        + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        connectionPool = new ConnectionPool(
                ConnectionPoolConfiguration.builder(connectionFactory)
                        .initialSize(0)
                        .maxSize(2)
                        .maxAcquireTime(Duration.ofSeconds(10))
                        .build()
        );
        countingFactory = new CountingConnectionFactory(connectionPool);
        repository = new PostgresPushOperationalDashboardRepository(
                DatabaseClient.create(countingFactory),
                new ObjectMapper()
        );
    }

    @AfterAll
    static void stopDatabase() {
        connectionPool.disposeLater().block(Duration.ofSeconds(30));
        POSTGRES.stop();
    }

    @Test
    void loadsEveryRollupSourceWithoutLeakingForeignProjectFacts() {
        var snapshot = repository.load(
                PROJECT_ID,
                NOW.minusSeconds(30 * 86_400L),
                NOW
        ).block();
        assertThat(snapshot).isNotNull();
        List<OperationalObservation> observations = snapshot.observations();

        assertThat(snapshot.asOf()).isAfter(NOW);
        assertThat(value(observations, "runs_total")).isEqualTo(2L);
        assertThat(value(observations, "rows_processed_total"))
                .isEqualTo(10L);
        assertThat(value(observations, "llm_calls_total")).isEqualTo(1L);
        assertThat(value(observations, "manual_reviews_total"))
                .isEqualTo(1L);
        assertThat(value(observations, "dashboard_queries_total"))
                .isEqualTo(1L);
        assertThat(observations).anySatisfy(observation -> {
            if ("terminal_run_failure_rate".equals(
                    observation.metricKey()
            )) {
                assertThat(observation.status())
                        .isEqualTo(MetricStatus.AVAILABLE);
                assertThat(observation.numerator()).isEqualTo(1L);
                assertThat(observation.denominator()).isEqualTo(2L);
            }
        });
    }

    @Test
    void usesOneRoundTripAndOneConnectionLeasePerSnapshot() {
        awaitConnectionRelease();
        countingFactory.reset();

        var snapshot = repository.load(
                PROJECT_ID,
                NOW.minusSeconds(30 * 86_400L),
                NOW
        ).block(Duration.ofSeconds(10));

        assertThat(snapshot).isNotNull();
        assertThat(PostgresPushOperationalDashboardRepository
                .ROUND_TRIPS_PER_SNAPSHOT).isEqualTo(1);
        assertThat(countingFactory.acquisitions()).isEqualTo(1);
        assertThat(countingFactory.statements()).isEqualTo(1);
        assertThat(countingFactory.peakLeases()).isEqualTo(1);
        awaitConnectionRelease();
    }

    @Test
    void concurrentTerminalizationKeepsRollupsConsistentWithinPoolBudget()
            throws Exception {
        awaitConnectionRelease();
        countingFactory.reset();
        CountDownLatch firstInsert = new CountDownLatch(1);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var writer = executor.submit(() -> insertConcurrentRuns(
                    firstInsert,
                    60
            ));
            assertThat(firstInsert.await(5, TimeUnit.SECONDS)).isTrue();

            List<TimedSnapshot> snapshots = Flux.range(0, 24)
                    .flatMap(ignored -> timedSnapshot(), 8)
                    .collectList()
                    .block(Duration.ofSeconds(30));
            writer.get(10, TimeUnit.SECONDS);

            assertThat(snapshots).hasSize(24);
            for (TimedSnapshot sample : snapshots) {
                List<OperationalObservation> values =
                        sample.snapshot().observations();
                assertThat(value(values, "runs_total"))
                        .isEqualTo(sum(values, "runs_per_day"));
                assertThat(value(values, "rows_processed_total"))
                        .isEqualTo(sum(
                                values,
                                "rows_processed_per_day"
                        ));
                assertThat(value(values, "failed_runs_total"))
                        .isEqualTo(sum(values, "failed_runs_per_day"));
                assertThat(value(values, "corrected_runs_total"))
                        .isEqualTo(sum(values, "corrected_runs_per_day"));
            }

            List<Long> latencies = snapshots.stream()
                    .map(TimedSnapshot::elapsedMillis)
                    .sorted()
                    .toList();
            int p95Index = (int) Math.ceil(latencies.size() * 0.95) - 1;
            assertThat(latencies.get(p95Index)).isLessThan(5_000L);
            assertThat(countingFactory.statements()).isEqualTo(24);
            assertThat(countingFactory.acquisitions()).isEqualTo(24);
            assertThat(countingFactory.peakLeases()).isLessThanOrEqualTo(2);
            awaitConnectionRelease();
        } finally {
            deleteConcurrentRuns();
        }
    }

    private static Mono<TimedSnapshot> timedSnapshot() {
        return Mono.defer(() -> {
            long started = System.nanoTime();
            return repository.load(
                    PROJECT_ID,
                    NOW.minusSeconds(30 * 86_400L),
                    NOW
            ).map(snapshot -> new TimedSnapshot(
                    snapshot,
                    Duration.ofNanos(System.nanoTime() - started)
                            .toMillis()
            ));
        });
    }

    private static void awaitConnectionRelease() {
        await().atMost(Duration.ofSeconds(2)).untilAsserted(() ->
                assertThat(countingFactory.activeLeases()).isZero());
    }

    private static void insertConcurrentRuns(
            CountDownLatch firstInsert,
            int count
    ) {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            for (int index = 0; index < count; index++) {
                String status = index % 2 == 0 ? "COMPLETED" : "FAILED";
                String runType = index % 3 == 0
                        ? "ROW_CORRECTION"
                        : "INITIAL";
                statement.executeUpdate("""
                        INSERT INTO push_evaluation_runs(
                            id, project_id, status, run_type,
                            processed_rows, verdict, failure_code,
                            created_at, uploaded_at, started_at, completed_at
                        ) VALUES (
                            '%s', '%s', '%s', '%s', 1, 'BLOCK',
                            'REF13_CONCURRENT', '%s', '%s', '%s', '%s'
                        )
                        """.formatted(
                        UUID.randomUUID(),
                        PROJECT_ID,
                        status,
                        runType,
                        NOW.minusSeconds(600 + index),
                        NOW.minusSeconds(590 + index),
                        NOW.minusSeconds(580 + index),
                        NOW.minusSeconds(570 + index)
                ));
                if (index == 0) {
                    firstInsert.countDown();
                }
                Thread.sleep(10);
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(error);
        } catch (SQLException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void deleteConcurrentRuns() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    DELETE FROM push_evaluation_runs
                     WHERE failure_code = 'REF13_CONCURRENT'
                    """);
        }
    }

    private static void apply(Connection connection, String migration)
            throws Exception {
        try (InputStream stream =
                     PostgresPushOperationalDashboardRepositoryTest.class
                             .getResourceAsStream(
                                     "/db/migration/" + migration
                             )) {
            if (stream == null) {
                throw new IllegalStateException(
                        "Migration not found: " + migration
                );
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute(new String(
                        stream.readAllBytes(),
                        StandardCharsets.UTF_8
                ));
            }
        }
    }

    private static long value(
            List<OperationalObservation> observations,
            String metricKey
    ) {
        return observations.stream()
                .filter(value -> metricKey.equals(value.metricKey()))
                .findFirst()
                .orElseThrow()
                .value()
                .longValueExact();
    }

    private static long sum(
            List<OperationalObservation> observations,
            String metricKey
    ) {
        return observations.stream()
                .filter(value -> metricKey.equals(value.metricKey()))
                .mapToLong(value -> value.value().longValueExact())
                .sum();
    }

    private static void seed(Statement statement) throws SQLException {
        statement.execute("""
                INSERT INTO push_evaluation_runs(
                    id, project_id, status, run_type, processed_rows,
                    verdict, failure_code, created_at, uploaded_at,
                    started_at, completed_at
                ) VALUES
                    (
                        '20000000-0000-0000-0000-000000000001',
                        '%s', 'COMPLETED', 'INITIAL', 10, 'BLOCK', NULL,
                        '%s', '%s', '%s', '%s'
                    ),
                    (
                        '20000000-0000-0000-0000-000000000002',
                        '%s', 'FAILED', 'INITIAL', 0, NULL,
                        'WORKER_FAILURE', '%s', '%s', '%s', '%s'
                    ),
                    (
                        '20000000-0000-0000-0000-000000000003',
                        '%s', 'COMPLETED', 'INITIAL', 999, 'PASS', NULL,
                        '%s', '%s', '%s', '%s'
                    )
                """.formatted(
                PROJECT_ID,
                NOW.minusSeconds(3_700),
                NOW.minusSeconds(3_650),
                NOW.minusSeconds(3_600),
                NOW.minusSeconds(3_500),
                PROJECT_ID,
                NOW.minusSeconds(2_700),
                NOW.minusSeconds(2_650),
                NOW.minusSeconds(2_600),
                NOW.minusSeconds(2_500),
                FOREIGN_PROJECT_ID,
                NOW.minusSeconds(1_700),
                NOW.minusSeconds(1_650),
                NOW.minusSeconds(1_600),
                NOW.minusSeconds(1_500)
        ));
        statement.execute("""
                INSERT INTO push_evaluation_runs(
                    id, project_id, status, run_type, processed_rows,
                    verdict, failure_code, created_at, uploaded_at,
                    started_at, completed_at, deleted_at
                ) VALUES (
                    '20000000-0000-0000-0000-000000000004',
                    '%s', 'FAILED', 'INITIAL', 777, NULL,
                    'DELETED_FAILURE', '%s', '%s', '%s', '%s', '%s'
                )
                """.formatted(
                PROJECT_ID,
                NOW.minusSeconds(2_400),
                NOW.minusSeconds(2_350),
                NOW.minusSeconds(2_300),
                NOW.minusSeconds(2_200),
                NOW.minusSeconds(2_100)
        ));
        statement.execute("""
                INSERT INTO push_row_evaluations(
                    id, project_id, status, trigger, cache_status,
                    created_at, started_at, completed_at
                ) VALUES (
                    '30000000-0000-0000-0000-000000000001',
                    '%s', 'COMPLETED', 'EDITED_CONTENT', 'MISS',
                    '%s', '%s', '%s'
                )
                """.formatted(
                PROJECT_ID,
                NOW.minusSeconds(3_400),
                NOW.minusSeconds(3_390),
                NOW.minusSeconds(3_380)
        ));
        statement.execute("""
                INSERT INTO push_semantic_stage_attempts(
                    id, row_evaluation_id, status, input_tokens,
                    output_tokens, latency_millis, started_at
                ) VALUES (
                    '40000000-0000-0000-0000-000000000001',
                    '30000000-0000-0000-0000-000000000001',
                    'COMPLETED', 100, 20, 1500, '%s'
                )
                """.formatted(NOW.minusSeconds(3_385)));
        statement.execute("""
                INSERT INTO push_row_review_decisions(
                    id, project_id, action, new_effective_verdict,
                    created_at
                ) VALUES (
                    '50000000-0000-0000-0000-000000000001',
                    '%s', 'CONFIRM', 'BLOCK', '%s'
                )
                """.formatted(PROJECT_ID, NOW.minusSeconds(3_300)));
        statement.execute("""
                INSERT INTO push_dashboard_snapshots(
                    id, project_id, filter_fingerprint,
                    created_at, expires_at
                ) VALUES (
                    '60000000-0000-0000-0000-000000000001',
                    '%s', repeat('a', 64), '%s', '%s'
                )
                """.formatted(
                PROJECT_ID,
                NOW.minusSeconds(3_200),
                NOW.plusSeconds(3_200)
        ));
        statement.execute("""
                INSERT INTO push_project_operational_observations(
                    id, project_id, kind, status, category,
                    duration_millis, occurred_at
                ) VALUES (
                    '70000000-0000-0000-0000-000000000001',
                    '%s', 'DASHBOARD_QUERY', 'SUCCESS', 'PRODUCT',
                    125, '%s'
                )
                """.formatted(PROJECT_ID, NOW.minusSeconds(3_100)));
    }

    private record TimedSnapshot(
            com.svedentsov.qa.pushquality.application
                    .PushOperationalDashboardPort
                    .OperationalDashboardSnapshot snapshot,
            long elapsedMillis
    ) {
    }

    private static final class CountingConnectionFactory
            implements ConnectionFactory {

        private final ConnectionFactory delegate;
        private final AtomicInteger acquisitions = new AtomicInteger();
        private final AtomicInteger statements = new AtomicInteger();
        private final AtomicInteger activeLeases = new AtomicInteger();
        private final AtomicInteger peakLeases = new AtomicInteger();

        private CountingConnectionFactory(ConnectionFactory delegate) {
            this.delegate = delegate;
        }

        @Override
        public Publisher<? extends io.r2dbc.spi.Connection> create() {
            return Mono.from(delegate.create()).map(connection -> {
                acquisitions.incrementAndGet();
                int active = activeLeases.incrementAndGet();
                peakLeases.accumulateAndGet(active, Math::max);
                AtomicBoolean closed = new AtomicBoolean();
                return (io.r2dbc.spi.Connection) Proxy.newProxyInstance(
                        io.r2dbc.spi.Connection.class.getClassLoader(),
                        new Class<?>[]{io.r2dbc.spi.Connection.class},
                        (proxy, method, arguments) -> {
                            if (method.getName().equals("createStatement")) {
                                statements.incrementAndGet();
                            }
                            try {
                                Object value = method.invoke(
                                        connection,
                                        arguments
                                );
                                if (method.getName().equals("close")) {
                                    @SuppressWarnings("unchecked")
                                    Publisher<Void> close =
                                            (Publisher<Void>) value;
                                    return Mono.from(close).doFinally(
                                            ignored -> {
                                                if (closed.compareAndSet(
                                                        false,
                                                        true
                                                )) {
                                                    activeLeases
                                                            .decrementAndGet();
                                                }
                                            }
                                    );
                                }
                                return value;
                            } catch (InvocationTargetException error) {
                                throw error.getCause();
                            }
                        }
                );
            });
        }

        @Override
        public ConnectionFactoryMetadata getMetadata() {
            return delegate.getMetadata();
        }

        void reset() {
            if (activeLeases.get() != 0) {
                throw new IllegalStateException(
                        "Cannot reset active connection accounting"
                );
            }
            acquisitions.set(0);
            statements.set(0);
            peakLeases.set(0);
        }

        int acquisitions() {
            return acquisitions.get();
        }

        int statements() {
            return statements.get();
        }

        int activeLeases() {
            return activeLeases.get();
        }

        int peakLeases() {
            return peakLeases.get();
        }
    }
}
