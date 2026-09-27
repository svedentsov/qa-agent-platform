package com.svedentsov.qa.shared.config;

import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.pool.ConnectionPoolConfiguration;
import io.r2dbc.pool.PoolingConnectionFactoryProvider;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactoryOptions;
import io.r2dbc.spi.R2dbcException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.boot.autoconfigure.r2dbc.R2dbcAutoConfiguration;
import org.springframework.boot.autoconfigure.r2dbc.R2dbcConnectionDetails;
import org.springframework.boot.autoconfigure.r2dbc.ConnectionFactoryOptionsBuilderCustomizer;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.test.context.support.TestPropertySourceUtils;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real driver/pool characterization, not a reproduction of a particular browser cancellation.
 * Uses the existing disposable PostgreSQL gate, without application migrations or live data.
 * Raw BEGIN below deliberately bypasses the pool wrapper's transaction bookkeeping to model
 * an already-dirty physical connection; it is NOT evidence that application code does this.
 */
@Tag("push-quality-postgres")
class R2dbcPoolTransactionCleanupPostgresTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16@sha256:"
            + "1d533553fefe4f12e5d80c7b80622ba0c382abb5758856f52983d8789179f0fb")
            .asCompatibleSubstituteFor("postgres"))
        .withDatabaseName("pool_cleanup_fixture").withUsername("fixture").withPassword("fixture");

    @BeforeAll
    static void start() { POSTGRES.start(); }

    @AfterAll
    static void stop() { POSTGRES.stop(); }

    enum Termination { COMPLETE, ERROR, CANCEL }

    @ParameterizedTest
    @EnumSource(Termination.class)
    void managedReadOnlyTransactionReturnsWritableSamePhysicalConnection(Termination termination) {
        try (Fixture fixture = new Fixture(true)) {
            DefaultTransactionDefinition definition = new DefaultTransactionDefinition();
            definition.setReadOnly(true);
            definition.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            TransactionalOperator reads = TransactionalOperator.create(
                new R2dbcTransactionManager(fixture.pool), definition);
            Flux<Integer> body = fixture.db.sql("SELECT pg_backend_pid() AS pid, "
                    + "current_setting('transaction_read_only') AS read_only")
                .map((row, metadata) -> {
                    assertThat(row.get("read_only", String.class)).isEqualTo("on");
                    return row.get("pid", Integer.class);
                }).one().flux();
            if (termination == Termination.ERROR) {
                body = body.concatWith(Mono.error(new IllegalStateException("fixture-error")));
            } else if (termination == Termination.CANCEL) {
                body = body.concatWith(Mono.never());
            }
            var verification = StepVerifier.create(body.as(reads::transactional))
                .expectNext(fixture.pid);
            switch (termination) {
                case COMPLETE -> verification.expectComplete().verify(TIMEOUT);
                case ERROR -> verification.expectErrorMessage("fixture-error").verify(TIMEOUT);
                case CANCEL -> verification.thenCancel().verify(TIMEOUT);
            }
            // maxSize=1 makes the next acquire wait for asynchronous cancel cleanup, no sleeps.
            fixture.assertWritableSamePid();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void defaultPoolPreservesDeliberatelyUntrackedReadOnlyOrAbortedTransaction(boolean abortBeforeReturn) {
        try (Fixture fixture = new Fixture(false)) {
            fixture.returnDirtyConnection(abortBeforeReturn);
            Connection next = fixture.pool.create().block(TIMEOUT);
            try {
                assertThat(next.isAutoCommit()).isFalse();
                assertSqlState(fixture.update(next), abortBeforeReturn ? "25P02" : "25006");
            } finally {
                Mono.from(next.close()).block(TIMEOUT);
            }
            // An independent borrower still sees the aborted transaction: release didn't cure it.
            assertSqlState(fixture.db.sql("SELECT 1").fetch().all().then(), "25P02");
            Connection recovery = fixture.pool.create().block(TIMEOUT);
            try {
                Mono.from(recovery.rollbackTransaction()).block(TIMEOUT);
            } finally {
                Mono.from(recovery.close()).block(TIMEOUT);
            }
            fixture.assertWritableSamePid();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void productionPhysicalRollbackHookRecoversBothDirtyStates(boolean abortBeforeReturn) {
        try (Fixture fixture = new Fixture(true)) {
            fixture.returnDirtyConnection(abortBeforeReturn);
            fixture.assertWritableSamePid();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void productionCleanupFailureInvalidatesRatherThanReusingDirtyPhysicalConnection(boolean urlPool) {
        try (Fixture fixture = new Fixture(true, urlPool)) {
            Connection connection = fixture.pool.create().block(TIMEOUT);
            execute(connection, "BEGIN").block(TIMEOUT);
            fixture.update(connection).block(TIMEOUT);
            // Inject failure BEFORE rollback. This tests the real pool's preRelease error path,
            // not a simulated driver/network race or the cause of the observed E2E failure.
            fixture.failNextCleanup.set(true);
            Mono.from(connection.close()).block(TIMEOUT);
            Integer nextPid = fixture.db.sql("SELECT pg_backend_pid() AS pid")
                .map((row, metadata) -> row.get("pid", Integer.class)).one().block(TIMEOUT);
            assertThat(nextPid).isNotEqualTo(fixture.pid);
            assertThat(fixture.updatedRows()).isZero();
            assertThat(fixture.db.sql("UPDATE " + fixture.table
                + " SET last_activity_at = now() WHERE id = 1").fetch().rowsUpdated()
                .block(TIMEOUT)).isEqualTo(1L);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void productionPhysicalRollbackHookDoesNotCommitUntrackedWrites(boolean urlPool) {
        try (Fixture fixture = new Fixture(true, urlPool)) {
            Connection connection = fixture.pool.create().block(TIMEOUT);
            try {
                execute(connection, "BEGIN").block(TIMEOUT);
                fixture.update(connection).block(TIMEOUT);
            } finally {
                Mono.from(connection.close()).block(TIMEOUT);
            }
            assertThat(fixture.updatedRows()).isZero();
            fixture.assertWritableSamePid();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void productionUrlPoolAlsoRecoversDirtyPhysicalConnection(boolean abortBeforeReturn) {
        try (Fixture fixture = new Fixture(true, true)) {
            fixture.returnDirtyConnection(abortBeforeReturn);
            fixture.assertWritableSamePid();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void productionCleanupAwaitsExistingHookBeforeReleasingConnection(boolean urlPool) {
        try (Fixture fixture = new Fixture(true, urlPool)) {
            Connection connection = fixture.pool.create().block(TIMEOUT);
            execute(connection, "BEGIN READ ONLY").block(TIMEOUT);
            var gate = reactor.core.publisher.Sinks.<Void>empty();
            fixture.cleanupGate.set(gate);
            StepVerifier.create(Mono.from(connection.close()))
                .then(() -> assertThat(fixture.pool.getMetrics().orElseThrow().acquiredSize()).isEqualTo(1))
                .then(() -> gate.tryEmitEmpty())
                .expectComplete().verify(TIMEOUT);
            fixture.assertWritableSamePid();
        }
    }

    private static Mono<Void> execute(Connection connection, String sql) {
        return Flux.from(connection.createStatement(sql).execute())
            .concatMap(result -> result.getRowsUpdated()).then();
    }

    private static void assertSqlState(Mono<?> publisher, String expected) {
        StepVerifier.create(publisher).expectErrorSatisfies(error -> {
            Throwable cause = error;
            while (!(cause instanceof R2dbcException) && cause.getCause() != null) {
                cause = cause.getCause();
            }
            assertThat(cause).isInstanceOf(R2dbcException.class);
            assertThat(((R2dbcException) cause).getSqlState()).isEqualTo(expected);
        }).verify(TIMEOUT);
    }

    private static final class Fixture implements AutoCloseable {
        private final ConnectionPool pool;
        private final DatabaseClient db;
        private final int pid;
        private final String table = "iam_activity_" + java.util.UUID.randomUUID().toString().replace("-", "");
        private final java.util.concurrent.atomic.AtomicBoolean failNextCleanup =
            new java.util.concurrent.atomic.AtomicBoolean();
        private final AnnotationConfigApplicationContext context;
        private final java.util.concurrent.atomic.AtomicReference<reactor.core.publisher.Sinks.Empty<Void>> cleanupGate =
            new java.util.concurrent.atomic.AtomicReference<>();

        Fixture(boolean rollbackHook) {
            this(rollbackHook, false);
        }

        Fixture(boolean rollbackHook, boolean urlPool) {
            var options = ConnectionFactoryOptions.builder()
                .option(ConnectionFactoryOptions.DRIVER, "postgresql")
                .option(ConnectionFactoryOptions.HOST, POSTGRES.getHost())
                .option(ConnectionFactoryOptions.PORT, POSTGRES.getMappedPort(5432))
                .option(ConnectionFactoryOptions.DATABASE, POSTGRES.getDatabaseName())
                .option(ConnectionFactoryOptions.USER, POSTGRES.getUsername())
                .option(ConnectionFactoryOptions.PASSWORD, POSTGRES.getPassword()).build();
            if (rollbackHook) {
                context = new AnnotationConfigApplicationContext();
                if (urlPool) {
                    TestPropertySourceUtils.addInlinedPropertiesToEnvironment(context,
                        "spring.r2dbc.url=r2dbc:pool:postgresql://" + POSTGRES.getHost() + ":"
                            + POSTGRES.getMappedPort(5432) + "/" + POSTGRES.getDatabaseName()
                            + "?initialSize=0&maxSize=1&maxAcquireTime=PT15S",
                        "spring.r2dbc.username=" + POSTGRES.getUsername(),
                        "spring.r2dbc.password=" + POSTGRES.getPassword());
                } else {
                    TestPropertySourceUtils.addInlinedPropertiesToEnvironment(context,
                        "spring.r2dbc.pool.initial-size=0", "spring.r2dbc.pool.max-size=1",
                        "spring.r2dbc.pool.max-acquire-time=15s");
                    context.registerBean(R2dbcConnectionDetails.class, () -> () -> options);
                }
                context.registerBean(ConnectionFactoryOptionsBuilderCustomizer.class, () -> builder ->
                    builder.option(PoolingConnectionFactoryProvider.PRE_RELEASE,
                        connection -> Mono.defer(() -> failNextCleanup.getAndSet(false)
                            ? Mono.error(new IllegalStateException("fixture-cleanup-failure"))
                            : Mono.defer(() -> {
                                var gate = cleanupGate.getAndSet(null);
                                return gate == null ? Mono.empty() : gate.asMono();
                            }))));
                context.register(R2dbcPoolCleanupAutoConfiguration.class, R2dbcAutoConfiguration.class);
                context.refresh();
                pool = context.getBean(ConnectionPool.class);
            } else {
                context = null;
                pool = new ConnectionPool(ConnectionPoolConfiguration.builder(ConnectionFactories.get(options))
                    .initialSize(0).maxSize(1).maxAcquireTime(TIMEOUT).build());
            }
            db = DatabaseClient.create(pool);
            // Must be permanent: PostgreSQL permits writes to TEMP tables in read-only transactions.
            db.sql("CREATE TABLE " + table + " (id integer PRIMARY KEY, "
                + "last_activity_at timestamptz)").then().block(TIMEOUT);
            db.sql("INSERT INTO " + table + " VALUES (1, NULL)").then().block(TIMEOUT);
            pid = db.sql("SELECT pg_backend_pid() AS pid")
                .map((row, metadata) -> row.get("pid", Integer.class)).one().block(TIMEOUT);
        }

        void returnDirtyConnection(boolean abort) {
            Connection connection = pool.create().block(TIMEOUT);
            try {
                execute(connection, "BEGIN READ ONLY").block(TIMEOUT);
                assertThat(connection.isAutoCommit()).isFalse();
                if (abort) { assertSqlState(update(connection), "25006"); }
            } finally {
                Mono.from(connection.close()).block(TIMEOUT);
            }
        }

        Mono<Void> update(Connection connection) {
            return execute(connection, "UPDATE " + table + " SET last_activity_at = now() WHERE id = 1");
        }

        void assertWritableSamePid() {
            Connection connection = pool.create().block(TIMEOUT);
            try {
                assertThat(connection.isAutoCommit()).isTrue();
                Integer actual = Flux.from(connection.createStatement(
                    "SELECT pg_backend_pid() AS pid").execute())
                    .concatMap(result -> result.map((row, metadata) -> row.get("pid", Integer.class)))
                    .single().block(TIMEOUT);
                assertThat(actual).isEqualTo(pid);
                update(connection).block(TIMEOUT);
            } finally {
                Mono.from(connection.close()).block(TIMEOUT);
            }
            assertThat(updatedRows()).isEqualTo(1L);
        }

        long updatedRows() {
            return db.sql("SELECT count(*) AS n FROM " + table + " "
                + "WHERE last_activity_at IS NOT NULL").map((row, metadata) -> row.get("n", Long.class))
                .one().block(TIMEOUT);
        }

        @Override
        public void close() {
            if (context != null) { context.close(); }
            pool.disposeLater().block(TIMEOUT);
        }
    }
}
