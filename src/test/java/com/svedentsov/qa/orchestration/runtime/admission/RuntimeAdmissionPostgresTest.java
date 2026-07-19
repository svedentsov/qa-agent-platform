package com.svedentsov.qa.orchestration.runtime.admission;

import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class RuntimeAdmissionPostgresTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(90);
    private static final Duration LEASE_DURATION = Duration.ofSeconds(30);

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("runtime_admission")
            .withUsername("qa")
            .withPassword("qa");

    private DatabaseClient databaseClient;
    private SessionTurnLeaseStore sessionStore;
    private CapacityPermitStore capacityStore;
    private TransactionalOperator transaction;

    @BeforeAll
    static void migrate() throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, """
                    CREATE TABLE chat_sessions (
                        session_id UUID PRIMARY KEY,
                        user_name VARCHAR(255) NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                        updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )
                    """);
            applyMigration(connection, "/db/migration/V351__Create_runtime_admission_leases.sql");
        }
    }

    @BeforeEach
    void setUp() throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, """
                    TRUNCATE TABLE
                        runtime_capacity_allocations,
                        runtime_capacity_admissions,
                        runtime_capacity_buckets,
                        runtime_session_turn_leases,
                        chat_sessions
                    CASCADE
                    """);
        }

        PostgresqlConnectionFactory factory = new PostgresqlConnectionFactory(
                PostgresqlConnectionConfiguration.builder()
                        .host(postgres.getHost())
                        .port(postgres.getFirstMappedPort())
                        .database(postgres.getDatabaseName())
                        .username(postgres.getUsername())
                        .password(postgres.getPassword())
                        .build());
        databaseClient = DatabaseClient.create(factory);
        sessionStore = new PostgresSessionTurnLeaseStore(databaseClient);
        capacityStore = new PostgresCapacityPermitStore(databaseClient);
        transaction = TransactionalOperator.create(new R2dbcTransactionManager(factory));
    }

    @Test
    void fiftyRequestsForOneSessionHaveExactlyOneWinner() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        seedSession(sessionId);
        RuntimeAdmissionService service = service(100, 100, LEASE_DURATION);
        Instant now = now();

        List<RuntimeAdmissionResult> results = Flux.range(0, 50)
                .flatMap(index -> service.admitAt(request(
                        UUID.randomUUID(),
                        sessionId,
                        "tenant-a",
                        RuntimeWorkClass.INTERACTIVE,
                        "replica-" + index), now), 50)
                .collectList()
                .block(TIMEOUT);

        assertThat(results).isNotNull().hasSize(50);
        assertThat(results.stream().filter(RuntimeAdmissionResult.Granted.class::isInstance)).hasSize(1);
        assertThat(results.stream()
                .filter(RuntimeAdmissionResult.Rejected.class::isInstance)
                .map(RuntimeAdmissionResult.Rejected.class::cast)
                .map(RuntimeAdmissionResult.Rejected::reason))
                .containsOnly(RuntimeAdmissionRejectionReason.SESSION_BUSY)
                .hasSize(49);
        assertThat(count("SELECT count(*) FROM runtime_session_turn_leases WHERE lease_status = 'ACTIVE'"))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM runtime_capacity_admissions WHERE lease_status = 'ACTIVE'"))
                .isEqualTo(1);
    }

    @Test
    void admissionUsesInjectedIdentifiersForBothDurableFences() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        UUID workId = UUID.randomUUID();
        UUID sessionToken = UUID.fromString("00000000-0000-0000-0000-000000000051");
        UUID capacityToken = UUID.fromString("00000000-0000-0000-0000-000000000052");
        Instant admittedAt = Instant.parse("2026-07-12T09:30:00Z");
        seedSession(sessionId);
        RuntimeAdmissionService service = new RuntimeAdmissionService(
                sessionStore,
                capacityStore,
                new RuntimeAdmissionPolicy(),
                transaction,
                RuntimeAdmissionLimits.uniform(LEASE_DURATION, 10, 10),
                () -> admittedAt,
                namespace -> namespace.startsWith("runtime-admission-session-token:")
                        ? sessionToken
                        : capacityToken);

        RuntimeAdmissionResult result = service.admitAt(request(
                workId,
                sessionId,
                "tenant-a",
                RuntimeWorkClass.INTERACTIVE,
                "deterministic-owner"), admittedAt).block(TIMEOUT);

        assertThat(result).isInstanceOfSatisfying(RuntimeAdmissionResult.Granted.class, granted -> {
            assertThat(granted.lease().sessionLease()).hasValueSatisfying(lease ->
                    assertThat(lease.fence().claimToken()).isEqualTo(sessionToken));
            assertThat(granted.lease().capacityPermit().fence().claimToken()).isEqualTo(capacityToken);
        });
    }

    @Test
    void globalLimitAllowsExactlyNConcurrentWorkItems() throws SQLException {
        RuntimeAdmissionService service = service(3, 100, LEASE_DURATION);
        Instant now = now();

        List<RuntimeAdmissionResult> results = Flux.range(0, 20)
                .flatMap(index -> service.admitAt(request(
                        UUID.randomUUID(),
                        null,
                        "tenant-" + index,
                        RuntimeWorkClass.BACKGROUND,
                        "worker-" + index), now), 20)
                .collectList()
                .block(TIMEOUT);

        assertThat(results).isNotNull().hasSize(20);
        assertThat(results.stream().filter(RuntimeAdmissionResult.Granted.class::isInstance)).hasSize(3);
        assertThat(results.stream()
                .filter(RuntimeAdmissionResult.Rejected.class::isInstance)
                .map(RuntimeAdmissionResult.Rejected.class::cast)
                .map(RuntimeAdmissionResult.Rejected::reason))
                .containsOnly(RuntimeAdmissionRejectionReason.GLOBAL_CAPACITY_EXCEEDED)
                .hasSize(17);
        assertThat(count("""
                SELECT count(*) FROM runtime_capacity_allocations
                 WHERE scope_type = 'GLOBAL' AND work_class = 'BACKGROUND'
                """)).isEqualTo(3);
    }

    @Test
    void replicaClockSkewCannotStealALiveSessionLease() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        seedSession(sessionId);
        RuntimeAdmissionDatabaseClock databaseClock = new PostgresRuntimeAdmissionDatabaseClock(databaseClient);
        RuntimeAdmissionLimits limits = RuntimeAdmissionLimits.uniform(LEASE_DURATION, 10, 10);
        com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource ids =
                com.svedentsov.qa.orchestration.support.DeterministicOrchestrationSources.sequentialIds();
        RuntimeAdmissionService slowReplica = new RuntimeAdmissionService(
                sessionStore,
                capacityStore,
                new RuntimeAdmissionPolicy(),
                transaction,
                limits,
                () -> Instant.parse("2001-01-01T00:00:00Z"),
                ids,
                databaseClock);
        RuntimeAdmissionService fastReplica = new RuntimeAdmissionService(
                sessionStore,
                capacityStore,
                new RuntimeAdmissionPolicy(),
                transaction,
                limits,
                () -> Instant.parse("2099-01-01T00:00:00Z"),
                ids,
                databaseClock);

        RuntimeAdmissionResult first = slowReplica.admit(request(
                        UUID.randomUUID(),
                        sessionId,
                        "tenant-a",
                        RuntimeWorkClass.INTERACTIVE,
                        "slow-replica"))
                .block(TIMEOUT);
        RuntimeAdmissionResult contender = fastReplica.admit(request(
                        UUID.randomUUID(),
                        sessionId,
                        "tenant-a",
                        RuntimeWorkClass.INTERACTIVE,
                        "fast-replica"))
                .block(TIMEOUT);

        assertThat(first).isInstanceOf(RuntimeAdmissionResult.Granted.class);
        assertRejected(contender, RuntimeAdmissionRejectionReason.SESSION_BUSY);
        RuntimeAdmissionLease lease = granted(first);
        Instant databaseNow = databaseClock.now().block(TIMEOUT);
        assertThat(databaseNow).isNotNull();
        assertThat(lease.capacityPermit().heartbeatAt())
                .isBetween(databaseNow.minusSeconds(5), databaseNow.plusSeconds(1));
    }

    @Test
    void admittedFirstMutationFailureRollsBackSessionAndCapacityTogether() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        seedSession(sessionId);
        RuntimeAdmissionService service = service(10, 10, LEASE_DURATION);

        assertThatThrownBy(() -> service.admitThen(
                        request(
                                UUID.randomUUID(),
                                sessionId,
                                "tenant-a",
                                RuntimeWorkClass.INTERACTIVE,
                                "replica-a"),
                        ignored -> reactor.core.publisher.Mono.<String>error(
                                new IllegalStateException("first mutation failed")))
                .block(TIMEOUT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("first mutation failed");

        assertThat(count("SELECT count(*) FROM runtime_session_turn_leases WHERE lease_status = 'ACTIVE'"))
                .isZero();
        assertThat(count("SELECT count(*) FROM runtime_capacity_admissions WHERE lease_status = 'ACTIVE'"))
                .isZero();
        assertThat(count("SELECT count(*) FROM runtime_capacity_allocations"))
                .isZero();
    }

    @Test
    void callerMutationFailureRollsBackProvisionalRemoteCancellation() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        UUID workId = UUID.randomUUID();
        seedSession(sessionId);
        RuntimeAdmissionService service = service(10, 10, LEASE_DURATION);
        Instant now = now();
        RuntimeAdmissionLease lease = granted(service.admitAt(request(
                        workId,
                        sessionId,
                        "tenant-a",
                        RuntimeWorkClass.INTERACTIVE,
                        "replica-a"), now)
                .block(TIMEOUT));

        assertThatThrownBy(() -> service.requestCancelThenAt(
                        workId,
                        sessionId,
                        now.plusSeconds(1),
                        "orphan-check",
                        ignored -> reactor.core.publisher.Mono.<Boolean>error(
                                new IllegalStateException("live owner must win")))
                .block(TIMEOUT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("live owner must win");

        assertThat(string("""
                SELECT lease_status FROM runtime_session_turn_leases
                 WHERE session_id = '%s'
                """.formatted(sessionId))).isEqualTo("ACTIVE");
        assertThat(string("""
                SELECT lease_status FROM runtime_capacity_admissions
                 WHERE work_id = '%s'
                """.formatted(workId))).isEqualTo("ACTIVE");
        service.releaseAt(lease, now.plusSeconds(2)).block(TIMEOUT);
    }

    @Test
    void elapsedRemoteAdmissionIsFencedBeforeMutationAndLateHeartbeatCannotReviveIt() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        UUID workId = UUID.randomUUID();
        seedSession(sessionId);
        RuntimeAdmissionService service = service(10, 10, LEASE_DURATION);
        Instant now = now();
        RuntimeAdmissionLease lease = granted(service.admitAt(request(
                        workId,
                        sessionId,
                        "tenant-a",
                        RuntimeWorkClass.INTERACTIVE,
                        "replica-a"), now)
                .block(TIMEOUT));

        RuntimeAdmissionService.RemoteCancellationResult result = service.requestCancelThenAt(
                        workId,
                        sessionId,
                        now.plus(LEASE_DURATION).plusSeconds(1),
                        "orphan-check",
                        reactor.core.publisher.Mono::just)
                .block(TIMEOUT);

        assertThat(result).isEqualTo(RuntimeAdmissionService.RemoteCancellationResult.NOT_ACTIVE);
        assertThat(string("""
                SELECT lease_status FROM runtime_capacity_admissions
                 WHERE work_id = '%s'
                """.formatted(workId))).isEqualTo("EXPIRED");
        assertThatThrownBy(() -> service.renewAt(
                        lease,
                        now.plus(LEASE_DURATION).minusSeconds(1))
                .block(TIMEOUT))
                .isInstanceOf(StaleRuntimeAdmissionFenceException.class);
        assertThat(string("""
                SELECT lease_status FROM runtime_capacity_admissions
                 WHERE work_id = '%s'
                """.formatted(workId))).isEqualTo("EXPIRED");
    }

    @Test
    void firstCancellationReasonIsImmutableAndConflictingRetryIsExplicit() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        seedSession(sessionId);
        RuntimeAdmissionService service = service(10, 10, LEASE_DURATION);
        Instant now = now();
        RuntimeAdmissionLease lease = granted(service.admitAt(request(
                        UUID.randomUUID(),
                        sessionId,
                        "tenant-a",
                        RuntimeWorkClass.INTERACTIVE,
                        "replica-a"), now)
                .block(TIMEOUT));

        service.requestCancelAt(lease, now.plusSeconds(1), "first-reason").block(TIMEOUT);
        service.requestCancelAt(lease, now.plusSeconds(2), "first-reason").block(TIMEOUT);

        assertThatThrownBy(() -> service.requestCancelAt(
                        lease,
                        now.plusSeconds(3),
                        "conflicting-reason")
                .block(TIMEOUT))
                .isInstanceOf(RuntimeAdmissionCancellationConflictException.class)
                .hasMessageContaining("different reason");
        assertThat(string("""
                SELECT cancel_reason FROM runtime_session_turn_leases
                 WHERE session_id = '%s'
                """.formatted(sessionId))).isEqualTo("first-reason");
        assertThat(string("""
                SELECT cancel_reason FROM runtime_capacity_admissions
                 WHERE work_id = '%s'
                """.formatted(lease.workId()))).isEqualTo("first-reason");

        service.releaseAt(lease, now.plusSeconds(4)).block(TIMEOUT);
    }

    @Test
    void saturatedTenantDoesNotBlockAnotherTenant() {
        RuntimeAdmissionService service = service(10, 1, LEASE_DURATION);
        Instant now = now();

        RuntimeAdmissionResult tenantAFirst = service.admitAt(request(
                UUID.randomUUID(), null, "tenant-a", RuntimeWorkClass.BACKGROUND, "a-1"), now)
                .block(TIMEOUT);
        RuntimeAdmissionResult tenantASecond = service.admitAt(request(
                UUID.randomUUID(), null, "tenant-a", RuntimeWorkClass.BACKGROUND, "a-2"), now)
                .block(TIMEOUT);
        RuntimeAdmissionResult tenantB = service.admitAt(request(
                UUID.randomUUID(), null, "tenant-b", RuntimeWorkClass.BACKGROUND, "b-1"), now)
                .block(TIMEOUT);

        assertThat(tenantAFirst).isInstanceOf(RuntimeAdmissionResult.Granted.class);
        assertRejected(tenantASecond, RuntimeAdmissionRejectionReason.TENANT_CAPACITY_EXCEEDED);
        assertThat(tenantB).isInstanceOf(RuntimeAdmissionResult.Granted.class);
    }

    @Test
    void tenantRejectionRollsBackSessionAndDoesNotLeakGlobalPermit() throws SQLException {
        UUID sessionA = UUID.randomUUID();
        UUID rejectedSession = UUID.randomUUID();
        UUID sessionB = UUID.randomUUID();
        seedSession(sessionA);
        seedSession(rejectedSession);
        seedSession(sessionB);
        RuntimeAdmissionService service = service(2, 1, LEASE_DURATION);
        Instant now = now();

        assertThat(service.admitAt(request(
                UUID.randomUUID(), sessionA, "tenant-a", RuntimeWorkClass.INTERACTIVE, "a-1"), now)
                .block(TIMEOUT)).isInstanceOf(RuntimeAdmissionResult.Granted.class);
        RuntimeAdmissionResult rejected = service.admitAt(request(
                UUID.randomUUID(), rejectedSession, "tenant-a", RuntimeWorkClass.INTERACTIVE, "a-2"), now)
                .block(TIMEOUT);
        assertRejected(rejected, RuntimeAdmissionRejectionReason.TENANT_CAPACITY_EXCEEDED);

        assertThat(service.admitAt(request(
                UUID.randomUUID(), sessionB, "tenant-b", RuntimeWorkClass.INTERACTIVE, "b-1"), now)
                .block(TIMEOUT)).isInstanceOf(RuntimeAdmissionResult.Granted.class);
        assertThat(count("""
                SELECT count(*) FROM runtime_session_turn_leases
                 WHERE session_id = '%s'
                """.formatted(rejectedSession))).isZero();
        assertThat(count("""
                SELECT count(*) FROM runtime_capacity_allocations
                 WHERE scope_type = 'GLOBAL' AND work_class = 'INTERACTIVE'
                """)).isEqualTo(2);
    }

    @Test
    void staleFenceCannotMutateAndPartialReleaseRollsBack() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        seedSession(sessionId);
        RuntimeAdmissionService service = service(10, 10, LEASE_DURATION);
        Instant now = now();
        RuntimeAdmissionLease lease = granted(service.admitAt(request(
                UUID.randomUUID(), sessionId, "tenant-a", RuntimeWorkClass.INTERACTIVE, "owner"), now)
                .block(TIMEOUT));
        CapacityPermit currentPermit = lease.capacityPermit();
        CapacityPermit stalePermit = new CapacityPermit(
                currentPermit.workClass(),
                new RuntimeLeaseFence(
                        currentPermit.fence().workId(),
                        currentPermit.fence().ownerId(),
                        UUID.randomUUID(),
                        currentPermit.fence().generation()),
                currentPermit.status(),
                currentPermit.claimedAt(),
                currentPermit.heartbeatAt(),
                currentPermit.expiresAt(),
                currentPermit.cancelRequestedAt());
        RuntimeAdmissionLease staleLease = new RuntimeAdmissionLease(
                lease.workId(), lease.workClass(), lease.sessionLease(), stalePermit);

        assertThatThrownBy(() -> service.releaseAt(staleLease, now.plusSeconds(1)).block(TIMEOUT))
                .isInstanceOf(StaleRuntimeAdmissionFenceException.class);
        assertThat(count("""
                SELECT count(*) FROM runtime_session_turn_leases
                 WHERE session_id = '%s' AND lease_status = 'ACTIVE'
                """.formatted(sessionId))).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM runtime_capacity_admissions
                 WHERE work_id = '%s' AND lease_status = 'ACTIVE'
                """.formatted(lease.workId()))).isEqualTo(1);

        RuntimeAdmissionLease renewed = service.renewAt(lease, now.plusSeconds(2)).block(TIMEOUT);
        assertThat(renewed).isNotNull();
        assertThat(renewed.capacityPermit().heartbeatAt()).isEqualTo(now.plusSeconds(2));
    }

    @Test
    void liveLeaseIsNotReclaimedAndExpiredLeaseReacquiresWithNextGeneration() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        UUID workId = UUID.randomUUID();
        seedSession(sessionId);
        RuntimeAdmissionService service = service(10, 10, LEASE_DURATION);
        Instant now = now();
        RuntimeAdmissionLease first = granted(service.admitAt(request(
                workId, sessionId, "tenant-a", RuntimeWorkClass.INTERACTIVE, "owner-1"), now)
                .block(TIMEOUT));

        RuntimeAdmissionService.ReconciliationReport live = service.reconcileExpiredAt(
                now.plusSeconds(10), 100).block(TIMEOUT);
        assertThat(live).isEqualTo(new RuntimeAdmissionService.ReconciliationReport(0, 0));
        RuntimeAdmissionResult busy = service.admitAt(request(
                UUID.randomUUID(), sessionId, "tenant-a", RuntimeWorkClass.INTERACTIVE, "owner-2"),
                now.plusSeconds(10)).block(TIMEOUT);
        assertRejected(busy, RuntimeAdmissionRejectionReason.SESSION_BUSY);

        RuntimeAdmissionService.ReconciliationReport expired = service.reconcileExpiredAt(
                now.plusSeconds(31), 100).block(TIMEOUT);
        assertThat(expired).isEqualTo(new RuntimeAdmissionService.ReconciliationReport(1, 1));
        RuntimeAdmissionLease second = granted(service.admitAt(request(
                workId, sessionId, "tenant-a", RuntimeWorkClass.INTERACTIVE, "owner-2"),
                now.plusSeconds(32)).block(TIMEOUT));

        assertThat(first.sessionLease().orElseThrow().fence().generation()).isEqualTo(1);
        assertThat(first.capacityPermit().fence().generation()).isEqualTo(1);
        assertThat(second.sessionLease().orElseThrow().fence().generation()).isEqualTo(2);
        assertThat(second.capacityPermit().fence().generation()).isEqualTo(2);
    }

    @Test
    void bypassCommandsNeverAcquireLeaseOrPermit() throws SQLException {
        RuntimeAdmissionService service = service(1, 1, LEASE_DURATION);
        for (RuntimeWorkClass workClass : List.of(
                RuntimeWorkClass.STATUS,
                RuntimeWorkClass.CANCEL,
                RuntimeWorkClass.INTERRUPT,
                RuntimeWorkClass.HEALTH,
                RuntimeWorkClass.BOUNDED_DIAGNOSTIC,
                RuntimeWorkClass.APPROVE,
                RuntimeWorkClass.RESUME,
                RuntimeWorkClass.STEER)) {
            RuntimeAdmissionResult result = service.admitAt(
                    new RuntimeAdmissionRequest(null, null, null, null, workClass, null), now())
                    .block(TIMEOUT);
            assertThat(result).isInstanceOf(RuntimeAdmissionResult.Bypassed.class);
        }

        assertThat(count("SELECT count(*) FROM runtime_session_turn_leases")).isZero();
        assertThat(count("SELECT count(*) FROM runtime_capacity_admissions")).isZero();
        assertThat(count("SELECT count(*) FROM runtime_capacity_buckets")).isZero();
    }

    @Test
    void admittedRequestsFailClosedAndPrincipalIsTheTenantFallback() throws SQLException {
        RuntimeAdmissionService service = service(10, 10, LEASE_DURATION);
        Instant now = now();

        assertRejected(service.admitAt(new RuntimeAdmissionRequest(
                        null, null, "tenant-a", null, RuntimeWorkClass.BACKGROUND, "owner"), now)
                        .block(TIMEOUT),
                RuntimeAdmissionRejectionReason.INVALID_REQUEST);
        assertRejected(service.admitAt(new RuntimeAdmissionRequest(
                        UUID.randomUUID(), null, "tenant-a", null, RuntimeWorkClass.BACKGROUND, " "), now)
                        .block(TIMEOUT),
                RuntimeAdmissionRejectionReason.INVALID_REQUEST);
        assertRejected(service.admitAt(new RuntimeAdmissionRequest(
                        UUID.randomUUID(), null, null, null, RuntimeWorkClass.BACKGROUND, "owner"), now)
                        .block(TIMEOUT),
                RuntimeAdmissionRejectionReason.MISSING_IDENTITY_SCOPE);
        assertRejected(service.admitAt(new RuntimeAdmissionRequest(
                        UUID.randomUUID(), null, "x".repeat(256), null,
                        RuntimeWorkClass.BACKGROUND, "owner"), now)
                        .block(TIMEOUT),
                RuntimeAdmissionRejectionReason.INVALID_REQUEST);
        assertRejected(service.admitAt(new RuntimeAdmissionRequest(
                        UUID.randomUUID(), null, "tenant-a", null,
                        RuntimeWorkClass.INTERACTIVE, "owner"), now)
                        .block(TIMEOUT),
                RuntimeAdmissionRejectionReason.INVALID_REQUEST);
        assertThat(count("SELECT count(*) FROM runtime_capacity_buckets")).isZero();
        assertThat(count("SELECT count(*) FROM runtime_capacity_admissions")).isZero();

        RuntimeAdmissionResult principal = service.admitAt(new RuntimeAdmissionRequest(
                        UUID.randomUUID(), null, null, "principal-a",
                        RuntimeWorkClass.BACKGROUND, "owner"), now)
                .block(TIMEOUT);
        assertThat(principal).isInstanceOf(RuntimeAdmissionResult.Granted.class);
        assertThat(count("""
                SELECT count(*) FROM runtime_capacity_allocations
                 WHERE scope_type = 'PRINCIPAL' AND work_class = 'BACKGROUND'
                """)).isEqualTo(1);
    }

    @Test
    void childAndSystemWorkDoNotTakeOrdinarySessionLease() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        seedSession(sessionId);
        RuntimeAdmissionService service = service(10, 10, LEASE_DURATION);
        Instant now = now();
        RuntimeAdmissionLease parent = granted(service.admitAt(request(
                UUID.randomUUID(), sessionId, "tenant-a", RuntimeWorkClass.INTERACTIVE, "parent"), now)
                .block(TIMEOUT));

        RuntimeAdmissionResult child = service.admitAt(request(
                UUID.randomUUID(), sessionId, "tenant-a", RuntimeWorkClass.CHILD, "child"), now)
                .block(TIMEOUT);
        RuntimeAdmissionResult system = service.admitAt(new RuntimeAdmissionRequest(
                        UUID.randomUUID(), sessionId, null, null,
                        RuntimeWorkClass.SYSTEM, "system"), now)
                .block(TIMEOUT);

        assertThat(child).isInstanceOf(RuntimeAdmissionResult.Granted.class);
        assertThat(system).isInstanceOf(RuntimeAdmissionResult.Granted.class);
        assertThat(count("SELECT count(*) FROM runtime_session_turn_leases")).isEqualTo(1);
        assertThat(string("""
                SELECT active_work_id::text FROM runtime_session_turn_leases
                 WHERE session_id = '%s'
                """.formatted(sessionId))).isEqualTo(parent.workId().toString());
        assertThat(count("""
                SELECT count(*) FROM runtime_capacity_allocations
                 WHERE work_class = 'SYSTEM'
                """)).isEqualTo(1);
        assertThat(string("""
                SELECT scope_type FROM runtime_capacity_allocations
                 WHERE work_class = 'SYSTEM'
                """)).isEqualTo("GLOBAL");
    }

    @Test
    void cancelRequestIsFencedAndRetainsCapacityUntilRelease() {
        RuntimeAdmissionService service = service(1, 10, LEASE_DURATION);
        Instant now = now();
        RuntimeAdmissionLease first = granted(service.admitAt(request(
                UUID.randomUUID(), null, "tenant-a", RuntimeWorkClass.BACKGROUND, "worker-a"), now)
                .block(TIMEOUT));

        RuntimeAdmissionLease cancelled = service.requestCancelAt(first, now.plusSeconds(1), "operator stop")
                .block(TIMEOUT);
        assertThat(cancelled).isNotNull();
        assertThat(cancelled.capacityPermit().status()).isEqualTo(RuntimeLeaseStatus.CANCEL_REQUESTED);
        RuntimeAdmissionResult blocked = service.admitAt(request(
                UUID.randomUUID(), null, "tenant-b", RuntimeWorkClass.BACKGROUND, "worker-b"),
                now.plusSeconds(2)).block(TIMEOUT);
        assertRejected(blocked, RuntimeAdmissionRejectionReason.GLOBAL_CAPACITY_EXCEEDED);

        service.releaseAt(cancelled, now.plusSeconds(3)).block(TIMEOUT);
        assertThat(service.admitAt(request(
                UUID.randomUUID(), null, "tenant-b", RuntimeWorkClass.BACKGROUND, "worker-b"),
                now.plusSeconds(4)).block(TIMEOUT))
                .isInstanceOf(RuntimeAdmissionResult.Granted.class);
    }

    @Test
    void remoteCancellationReadsCurrentFenceAndRenewStopsTheOwner() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        seedSession(sessionId);
        RuntimeAdmissionService service = service(2, 2, LEASE_DURATION);
        Instant now = now();
        RuntimeAdmissionLease lease = granted(service.admitAt(request(
                UUID.randomUUID(), sessionId, "tenant-a", RuntimeWorkClass.INTERACTIVE, "replica-a"), now)
                .block(TIMEOUT));

        RuntimeAdmissionService.RemoteCancellationResult cancellation = service.requestCancelAt(
                        lease.workId(), sessionId, now.plusSeconds(1), "remote operator stop")
                .block(TIMEOUT);

        assertThat(cancellation).isEqualTo(RuntimeAdmissionService.RemoteCancellationResult.REQUESTED);
        assertThat(string("""
                SELECT lease_status FROM runtime_session_turn_leases
                 WHERE session_id = '%s'
                """.formatted(sessionId))).isEqualTo("CANCEL_REQUESTED");
        assertThat(string("""
                SELECT lease_status FROM runtime_capacity_admissions
                 WHERE work_id = '%s'
                """.formatted(lease.workId()))).isEqualTo("CANCEL_REQUESTED");
        assertThatThrownBy(() -> service.renewAt(lease, now.plusSeconds(2)).block(TIMEOUT))
                .isInstanceOf(RuntimeAdmissionCancellationRequestedException.class);

        service.releaseAt(lease, now.plusSeconds(3)).block(TIMEOUT);
        assertThat(service.requestCancelAt(
                        lease.workId(), sessionId, now.plusSeconds(4), "late retry")
                .block(TIMEOUT)).isEqualTo(RuntimeAdmissionService.RemoteCancellationResult.NOT_ACTIVE);
    }

    private RuntimeAdmissionService service(int globalLimit, int scopedLimit, Duration leaseDuration) {
        return new RuntimeAdmissionService(
                sessionStore,
                capacityStore,
                new RuntimeAdmissionPolicy(),
                transaction,
                RuntimeAdmissionLimits.uniform(leaseDuration, globalLimit, scopedLimit),
                com.svedentsov.qa.orchestration.support.DeterministicOrchestrationSources.fixedTime(),
                com.svedentsov.qa.orchestration.support.DeterministicOrchestrationSources.sequentialIds());
    }

    private static RuntimeAdmissionRequest request(
            UUID workId,
            UUID sessionId,
            String tenantId,
            RuntimeWorkClass workClass,
            String ownerId
    ) {
        return new RuntimeAdmissionRequest(workId, sessionId, tenantId, null, workClass, ownerId);
    }

    private static RuntimeAdmissionLease granted(RuntimeAdmissionResult result) {
        assertThat(result).isInstanceOf(RuntimeAdmissionResult.Granted.class);
        return ((RuntimeAdmissionResult.Granted) result).lease();
    }

    private static void assertRejected(
            RuntimeAdmissionResult result,
            RuntimeAdmissionRejectionReason reason
    ) {
        assertThat(result).isInstanceOf(RuntimeAdmissionResult.Rejected.class);
        assertThat(((RuntimeAdmissionResult.Rejected) result).reason()).isEqualTo(reason);
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    private static void seedSession(UUID sessionId) throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, """
                    INSERT INTO chat_sessions(session_id, user_name)
                    VALUES ('%s', 'owner')
                    """.formatted(sessionId));
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private static void applyMigration(Connection connection, String path) throws SQLException {
        try (InputStream stream = RuntimeAdmissionPostgresTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + path);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static long count(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String string(String sql) throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }
}
