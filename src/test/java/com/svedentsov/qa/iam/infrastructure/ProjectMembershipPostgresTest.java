package com.svedentsov.qa.iam.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.api.GrantProjectMembershipRequest;
import com.svedentsov.qa.iam.api.IamAdminDtos;
import com.svedentsov.qa.iam.api.IamApiException;
import com.svedentsov.qa.iam.api.RevokeProjectMembershipRequest;
import com.svedentsov.qa.iam.application.IamAdminService;
import com.svedentsov.qa.iam.application.IamCanonicalAuditProducer;
import com.svedentsov.qa.iam.application.IamIdentityNormalizer;
import com.svedentsov.qa.iam.application.IamPasswordPolicy;
import com.svedentsov.qa.iam.application.TemporaryCredentialGenerator;
import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.EffectivePermissionResolver;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot;
import com.svedentsov.qa.iam.security.DatabaseReactiveUserDetailsService;
import com.svedentsov.qa.iam.security.IamSecurityMetrics;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.iam.security.LocalAuthorizationRevocationBus;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Executes V751 against the real pre-IAM PostgreSQL baseline without unrelated head fixtures. */
class ProjectMembershipPostgresTest {

    private static final UUID ROOT_ID = UUID.fromString(
            "75100000-0000-0000-0000-000000000001");
    private static final UUID MEMBER_ID = UUID.fromString(
            "75100000-0000-0000-0000-000000000002");
    private static final UUID PROJECT_ID = UUID.fromString(
            "75100000-0000-0000-0000-000000000003");
    private static final UUID OTHER_PROJECT_ID = UUID.fromString(
            "75100000-0000-0000-0000-000000000004");

    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_project_membership")
                    .withUsername("qa")
                    .withPassword("qa");

    private static DatabaseClient databaseClient;
    private static IamIdentityRepository identities;
    private static DatabaseReactiveUserDetailsService detailsService;
    private static IamAdminService adminService;
    private static LocalAuthorizationRevocationBus revocations;
    private static IamCanonicalAuditProducer canonicalAudit;

    @BeforeAll
    static void setUp() throws Exception {
        postgres.start();
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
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
        }
        Flyway flyway = Flyway.configure()
                .dataSource(
                        postgres.getJdbcUrl(),
                        postgres.getUsername(),
                        postgres.getPassword()
                )
                .baselineVersion("410")
                .target("415")
                .load();
        flyway.baseline();
        flyway.migrate();

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE test_case_projects (
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        name VARCHAR(255) NOT NULL,
                        status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE',
                        created_by VARCHAR(255) NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                        updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )
                    """);
            PushQualityMigrationTestSupport
                    .createIamAuditV466Baseline(statement);
            statement.execute(Files.readString(Path.of(
                    "src/main/resources/db/migration/"
                            + "V751__Add_durable_project_memberships.sql"
            )));
            seedActorsAndProjects(connection, statement);
        }

        String r2dbcUrl = "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                postgres.getUsername(),
                postgres.getPassword(),
                postgres.getHost(),
                postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
                postgres.getDatabaseName()
        );
        ConnectionFactory factory = ConnectionFactories.get(r2dbcUrl);
        databaseClient = DatabaseClient.create(factory);
        identities = new IamIdentityRepository(
                databaseClient, new EffectivePermissionResolver());
        detailsService = new DatabaseReactiveUserDetailsService(
                identities, new IamIdentityNormalizer());
        revocations = new LocalAuthorizationRevocationBus();
        canonicalAudit = mock(IamCanonicalAuditProducer.class);
        when(canonicalAudit.projectMembershipGranted(
                any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        when(canonicalAudit.projectMembershipRevoked(
                any(), any(), any(), any(), any())).thenReturn(Mono.empty());
        adminService = new IamAdminService(
                new IamAdminRepository(databaseClient),
                identities,
                new IamAuditRepository(
                        databaseClient,
                        new ObjectMapper().findAndRegisterModules()
                ),
                new IamIdentityNormalizer(),
                new IamPasswordPolicy(),
                new TemporaryCredentialGenerator(),
                new BCryptPasswordEncoder(4),
                new IamSecurityProperties(),
                new R2dbcTransactionManager(factory),
                revocations,
                canonicalAudit
        );
    }

    @AfterAll
    static void tearDown() {
        postgres.stop();
    }

    @Test
    void grantRevokeIsFencedAuditedLeastPrivilegeAndInvalidatesQueuedWork()
            throws Exception {
        IamUserPrincipal root = (IamUserPrincipal) detailsService
                .findByUsername("membership-root").block();
        assertThat(root).isNotNull();
        IamAdminService.Actor actor = new IamAdminService.Actor(
                ROOT_ID,
                "membership-root",
                "v751-postgres",
                "127.0.0.1"
        );
        long initialSecurityVersion = identities.findById(MEMBER_ID)
                .block().securityVersion();

        AtomicReference<UUID> grantSignal = new AtomicReference<>();
        Disposable grantSubscription = revocations.nextFor(MEMBER_ID)
                .subscribe(grantSignal::set);
        IamAdminDtos.ProjectMembershipMutation granted;
        try {
            granted = adminService.grantProjectMembership(
                    PROJECT_ID,
                    MEMBER_ID,
                    new GrantProjectMembershipRequest("calibration QA access"),
                    actor,
                    root
            ).block();
        } finally {
            grantSubscription.dispose();
        }
        assertThat(granted).isNotNull();
        assertThat(granted.changed()).isTrue();
        assertThat(granted.membership().revision()).isEqualTo(1L);
        assertThat(granted.membership().active()).isTrue();
        assertThat(grantSignal).hasValue(MEMBER_ID);

        IamAdminDtos.ProjectMembershipMutation repeatedGrant =
                adminService.grantProjectMembership(
                        PROJECT_ID,
                        MEMBER_ID,
                        new GrantProjectMembershipRequest("retry has no side effect"),
                        actor,
                        root
                ).block();
        assertThat(repeatedGrant).isNotNull();
        assertThat(repeatedGrant.changed()).isFalse();
        assertThat(repeatedGrant.membership().id())
                .isEqualTo(granted.membership().id());

        IamUserPrincipal afterGrant = (IamUserPrincipal) detailsService
                .findByUsername("membership-member").block();
        assertThat(afterGrant).isNotNull();
        assertThat(afterGrant.projectIds())
                .containsExactly(PROJECT_ID.toString());
        assertThat(identities.hasProjectAccess(
                MEMBER_ID,
                afterGrant.getUsername(),
                false,
                PROJECT_ID
        ).block()).isTrue();

        BackgroundAuthorizationService background =
                new BackgroundAuthorizationService(
                        identities,
                        new IamSecurityProperties(),
                        mock(IamSecurityMetrics.class),
                        revocations
                );
        BackgroundAuthorizationSnapshot queued = new BackgroundAuthorizationSnapshot(
                MEMBER_ID,
                afterGrant.authorizationStamp(),
                IamPermissionCatalog.PLATFORM_USE,
                AuthorizationResourceScope.project(PROJECT_ID.toString()),
                Instant.now()
        );
        StepVerifier.create(background.revalidate(queued)).verifyComplete();

        assertThatThrownBy(() -> adminService.revokeProjectMembership(
                OTHER_PROJECT_ID,
                granted.membership().id(),
                new RevokeProjectMembershipRequest(1, "cross-project attempt"),
                actor,
                root
        ).block())
                .isInstanceOf(IamApiException.class)
                .extracting(error -> ((IamApiException) error).code())
                .isEqualTo("IAM_PROJECT_MEMBERSHIP_VERSION_CONFLICT");
        assertThat(adminService.listProjectMemberships(
                PROJECT_ID, false).block())
                .singleElement()
                .satisfies(membership -> assertThat(membership.active()).isTrue());

        assertThatThrownBy(() -> databaseClient.sql("""
                        UPDATE project_memberships
                           SET grant_reason = 'tampered'
                         WHERE id = :id
                        """)
                .bind("id", granted.membership().id())
                .then().block())
                .hasMessageContaining("immutable");
        assertThatThrownBy(() -> databaseClient.sql(
                        "DELETE FROM project_memberships WHERE id = :id")
                .bind("id", granted.membership().id())
                .then().block())
                .hasMessageContaining("append-only");

        AtomicReference<UUID> revokeSignal = new AtomicReference<>();
        Disposable revokeSubscription = revocations.nextFor(MEMBER_ID)
                .subscribe(revokeSignal::set);
        IamAdminDtos.ProjectMembershipMutation revoked;
        try {
            revoked = adminService.revokeProjectMembership(
                    PROJECT_ID,
                    granted.membership().id(),
                    new RevokeProjectMembershipRequest(
                            1, "calibration work completed"),
                    actor,
                    root
            ).block();
        } finally {
            revokeSubscription.dispose();
        }
        assertThat(revoked).isNotNull();
        assertThat(revoked.changed()).isTrue();
        assertThat(revoked.membership().revision()).isEqualTo(2L);
        assertThat(revoked.membership().active()).isFalse();
        assertThat(revokeSignal).hasValue(MEMBER_ID);

        StepVerifier.create(background.revalidate(queued))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();
        IamUserPrincipal afterRevoke = (IamUserPrincipal) detailsService
                .findByUsername("membership-member").block();
        assertThat(afterRevoke).isNotNull();
        assertThat(afterRevoke.projectIds()).isEmpty();
        assertThat(identities.findById(MEMBER_ID).block().securityVersion())
                .isEqualTo(initialSecurityVersion + 2);

        IamAdminDtos.ProjectMembershipMutation repeatedRevoke =
                adminService.revokeProjectMembership(
                        PROJECT_ID,
                        granted.membership().id(),
                        new RevokeProjectMembershipRequest(
                                1, "calibration work completed"),
                        actor,
                        root
                ).block();
        assertThat(repeatedRevoke).isNotNull();
        assertThat(repeatedRevoke.changed()).isFalse();

        Long legacyEvents = databaseClient.sql("""
                        SELECT count(*) AS total
                          FROM iam_security_audit_events
                         WHERE target_type = 'PROJECT_MEMBERSHIP'
                           AND target_id = :membershipId
                        """)
                .bind("membershipId", granted.membership().id())
                .map((row, metadata) -> row.get("total", Long.class))
                .one().block();
        assertThat(legacyEvents).isEqualTo(2L);
        verify(canonicalAudit, times(1)).projectMembershipGranted(
                any(), any(), any(), any(), any());
        verify(canonicalAudit, times(1)).projectMembershipRevoked(
                any(), any(), any(), any(), any());

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(booleanScalar(statement, """
                    SELECT has_table_privilege(
                        'qa_runtime', 'project_memberships', 'SELECT')
                    """)).isTrue();
            assertThat(booleanScalar(statement, """
                    SELECT has_table_privilege(
                        'qa_runtime', 'project_memberships', 'INSERT')
                    """)).isTrue();
            assertThat(booleanScalar(statement, """
                    SELECT has_table_privilege(
                        'qa_runtime', 'project_memberships', 'DELETE')
                    """)).isFalse();
            assertThat(booleanScalar(statement, """
                    SELECT has_column_privilege(
                        'qa_runtime', 'project_memberships',
                        'revocation_reason', 'UPDATE')
                    """)).isTrue();
            assertThat(booleanScalar(statement, """
                    SELECT has_column_privilege(
                        'qa_runtime', 'project_memberships',
                        'grant_reason', 'UPDATE')
                    """)).isFalse();
            assertThat(longScalar(statement, """
                    SELECT count(*)
                      FROM audit_source_expectations
                     WHERE producer_id = 'iam-transactional-producer'
                       AND source_system = 'iam'
                       AND source_record_type = 'iam_security_audit_events'
                       AND expected_event_type IN (
                           'access.project.membership_granted',
                           'access.project.membership_revoked'
                       )
                    """)).isEqualTo(2L);
        }
    }

    private static void seedActorsAndProjects(
            Connection connection,
            Statement statement
    ) throws Exception {
        connection.setAutoCommit(false);
        statement.execute("""
                INSERT INTO iam_users (
                    id, account_type, identity_source, username,
                    normalized_username, display_name, password_hash,
                    status, interactive_login_allowed
                ) VALUES
                    ('75100000-0000-0000-0000-000000000001',
                     'HUMAN', 'LOCAL', 'membership-root',
                     'membership-root', 'Membership Root', '{noop}root',
                     'ACTIVE', TRUE),
                    ('75100000-0000-0000-0000-000000000002',
                     'HUMAN', 'LOCAL', 'membership-member',
                     'membership-member', 'Membership Member', '{noop}member',
                     'ACTIVE', TRUE)
                """);
        statement.execute("""
                INSERT INTO iam_user_roles (user_id, role_id, reason)
                SELECT '75100000-0000-0000-0000-000000000001', id,
                       'V751 test administrator'
                  FROM iam_roles WHERE code = 'ADMIN'
                """);
        statement.execute("""
                INSERT INTO iam_user_roles (user_id, role_id, reason)
                SELECT '75100000-0000-0000-0000-000000000002', id,
                       'V751 test member'
                  FROM iam_roles WHERE code = 'USER'
                """);
        statement.execute("""
                INSERT INTO test_case_projects (
                    id, name, status, created_by
                ) VALUES
                    ('75100000-0000-0000-0000-000000000003',
                     'Membership project', 'ACTIVE', 'different-owner'),
                    ('75100000-0000-0000-0000-000000000004',
                     'Other project', 'ACTIVE', 'different-owner')
                """);
        connection.commit();
        connection.setAutoCommit(true);
    }

    private static boolean booleanScalar(
            Statement statement,
            String sql
    ) throws Exception {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getBoolean(1);
        }
    }

    private static long longScalar(
            Statement statement,
            String sql
    ) throws Exception {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }
}
