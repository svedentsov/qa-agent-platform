package com.svedentsov.qa.shared.security.auth;

import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.sql.Connection;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginThrottlePersistencePostgresTest {

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("pgvector/pgvector:pg16")
            .withDatabaseName("login_throttle_test")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;
    private static PostgresLoginThrottleStore first;
    private static PostgresLoginThrottleStore second;

    @BeforeAll
    static void migrate() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime LOGIN PASSWORD 'runtime-test-secret'");
        }
        Flyway flyway = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .baselineVersion("435")
                .target("436")
                .load();
        flyway.baseline();
        flyway.migrate();

        String r2dbcUrl = "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                "qa_runtime",
                "runtime-test-secret",
                POSTGRES.getHost(),
                POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
                POSTGRES.getDatabaseName()
        );
        ConnectionFactory connectionFactory = ConnectionFactories.get(r2dbcUrl);
        database = DatabaseClient.create(connectionFactory);
        R2dbcTransactionManager transactions = new R2dbcTransactionManager(connectionFactory);
        first = new PostgresLoginThrottleStore(database, transactions);
        second = new PostgresLoginThrottleStore(database, transactions);
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @BeforeEach
    void clearState() {
        database.sql("DELETE FROM auth_login_throttle_states")
                .fetch().rowsUpdated().block();
        Long tracked = database.sql("""
                        SELECT tracked_keys
                          FROM auth_login_throttle_capacity
                         WHERE id = 1
                        """)
                .map((row, metadata) -> row.get("tracked_keys", Long.class))
                .one().block();
        assertThat(tracked).isZero();
    }

    @Test
    void concurrentInstancesAtomicallyShareOneIpTokenBucket() {
        Instant now = Instant.parse("2026-07-22T12:00:00Z");

        List<LoginThrottleStore.Decision> decisions = Flux.range(0, 20)
                .flatMap(index -> (index % 2 == 0 ? first : second).consumeIpRequest(
                        hash('a'), 5, Duration.ofMinutes(10), Duration.ofHours(1),
                        100, 50, now
                ), 20)
                .collectList()
                .block(Duration.ofSeconds(20));

        assertThat(decisions).isNotNull();
        assertThat(decisions.stream().filter(LoginThrottleStore.Decision::permitted).count())
                .isEqualTo(5);
        assertThat(decisions.stream().filter(decision -> !decision.permitted()))
                .allSatisfy(decision -> assertThat(decision.retryAfterSeconds()).isPositive());
    }

    @Test
    void distributedUsernameFailuresAreResetAcrossEverySourcePair() {
        Instant now = Instant.parse("2026-07-22T12:00:00Z");
        LoginThrottleStore.FailurePolicy policy = policy(3, 2, 100);
        String username = hash('b');

        first.recordFailure(username, hash('c'), policy, now).block();
        second.recordFailure(username, hash('d'), policy, now).block();
        assertThat(first.checkFailureLock(username, hash('e'), now).block().permitted())
                .isTrue();

        second.recordFailure(username, hash('e'), policy, now).block();
        assertThat(first.checkFailureLock(username, hash('f'), now).block())
                .satisfies(decision -> {
                    assertThat(decision.permitted()).isFalse();
                    assertThat(decision.retryAfterSeconds()).isEqualTo(30);
                });

        Long removed = first.resetFailures(username).block();
        assertThat(removed).isEqualTo(4);
        assertThat(second.checkFailureLock(username, hash('c'), now).block().permitted())
                .isTrue();
    }

    @Test
    void failureCountAutomaticallyRestartsAfterInactivityWindow() {
        Instant now = Instant.parse("2026-07-22T12:00:00Z");
        LoginThrottleStore.FailurePolicy policy = policy(100, 2, 100);
        String username = hash('1');
        String pair = hash('2');

        first.recordFailure(username, pair, policy, now).block();
        first.recordFailure(username, pair, policy, now).block();
        assertThat(first.checkFailureLock(username, pair, now).block().permitted()).isFalse();

        Instant recovered = now.plus(Duration.ofMinutes(11));
        assertThat(first.checkFailureLock(username, pair, recovered).block().permitted()).isTrue();
        second.recordFailure(username, pair, policy, recovered).block();

        Long failures = database.sql("""
                        SELECT failure_count
                          FROM auth_login_throttle_states
                         WHERE scope = 'USER_IP_FAILURE'
                           AND subject_hash = :subjectHash
                        """)
                .bind("subjectHash", pair)
                .map((row, metadata) -> row.get("failure_count", Long.class))
                .one().block();
        assertThat(failures).isEqualTo(1L);
    }

    @Test
    void storageLimitIsStrictAndExpiredRowsMakeRoomForNewKeys() {
        Instant now = Instant.parse("2026-07-22T12:00:00Z");
        for (char value : new char[]{'3', '4', '5'}) {
            assertThat(first.consumeIpRequest(
                    hash(value), 10, Duration.ofMinutes(1), Duration.ofSeconds(1),
                    3, 10, now
            ).block().permitted()).isTrue();
        }

        assertThatThrownBy(() -> second.consumeIpRequest(
                hash('6'), 10, Duration.ofMinutes(1), Duration.ofSeconds(1),
                3, 10, now
        ).block()).isInstanceOf(LoginThrottleStorageCapacityException.class);

        assertThat(second.consumeIpRequest(
                hash('7'), 10, Duration.ofMinutes(1), Duration.ofSeconds(1),
                3, 10, now.plusSeconds(2)
        ).block().permitted()).isTrue();
        Long tracked = database.sql("SELECT tracked_keys FROM auth_login_throttle_capacity WHERE id = 1")
                .map((row, metadata) -> row.get("tracked_keys", Long.class))
                .one().block();
        assertThat(tracked).isEqualTo(1L);
    }

    private LoginThrottleStore.FailurePolicy policy(
            long usernameThreshold,
            long pairThreshold,
            long maximum
    ) {
        return new LoginThrottleStore.FailurePolicy(
                usernameThreshold, Duration.ofMinutes(10),
                pairThreshold, Duration.ofMinutes(10),
                Duration.ofSeconds(30), Duration.ofMinutes(10),
                Duration.ofHours(1), maximum, 50
        );
    }

    private static String hash(char value) {
        return String.valueOf(value).repeat(64);
    }
}
