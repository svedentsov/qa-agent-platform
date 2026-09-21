package com.svedentsov.qa.iam.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.application.DefaultAuditEventWriter;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditEventStore;
import com.svedentsov.qa.iam.application.DefaultIamCanonicalAuditProducer;
import com.svedentsov.qa.iam.application.IamAdminProvisioningService;
import com.svedentsov.qa.iam.application.IamAdminService;
import com.svedentsov.qa.iam.application.IamIdentityNormalizer;
import com.svedentsov.qa.iam.application.IamPasswordPolicy;
import com.svedentsov.qa.iam.application.IamSelfService;
import com.svedentsov.qa.iam.application.TemporaryCredentialGenerator;
import com.svedentsov.qa.iam.api.CreateUserRequest;
import com.svedentsov.qa.iam.api.GrantProjectMembershipRequest;
import com.svedentsov.qa.iam.api.IamApiException;
import com.svedentsov.qa.iam.api.IamAdminDtos;
import com.svedentsov.qa.iam.api.RevokeProjectMembershipRequest;
import com.svedentsov.qa.iam.api.UpdateUserAccessRequest;
import com.svedentsov.qa.iam.api.UpdateUserRequest;
import com.svedentsov.qa.iam.api.UpdateRolePermissionsRequest;
import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.EffectivePermissionResolver;
import com.svedentsov.qa.iam.security.DatabaseReactiveUserDetailsService;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.iam.security.IamSecurityMetrics;
import com.svedentsov.qa.iam.security.LocalAuthorizationRevocationBus;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.Disposable;
import reactor.test.StepVerifier;

import java.sql.Connection;
import java.sql.Statement;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport.migrateAllPending;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IamProvisioningPostgresTest {

    private static final DockerImageName PGVECTOR_IMAGE = DockerImageName
            .parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres");

    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(PGVECTOR_IMAGE)
            .withDatabaseName("qa_agent_platform_iam_provisioning")
            .withUsername("qa")
            .withPassword("qa");

    private static IamIdentityRepository identities;
    private static IamAdminProvisioningService provisioning;
    private static DatabaseReactiveUserDetailsService detailsService;
    private static IamSelfService selfService;
    private static IamAdminService adminService;
    private static IamAuditRepository auditRepository;
    private static DatabaseClient databaseClient;
    private static LocalAuthorizationRevocationBus revocations;
    private static SecurityContextAccessor auditSecurityContext;

    @BeforeAll
    static void setUp() throws Exception {
        postgres.start();
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .load();
        migrateAllPending(flyway);

        String r2dbcUrl = "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                postgres.getUsername(), postgres.getPassword(), postgres.getHost(),
                postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), postgres.getDatabaseName()
        );
        ConnectionFactory factory = ConnectionFactories.get(r2dbcUrl);
        DatabaseClient client = DatabaseClient.create(factory);
        databaseClient = client;
        identities = new IamIdentityRepository(client, new EffectivePermissionResolver());
        IamSecurityProperties properties = new IamSecurityProperties();
        revocations = new LocalAuthorizationRevocationBus();
        PasswordEncoder encoder = new BCryptPasswordEncoder(4);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        IamAuditRepository audit = new IamAuditRepository(client, objectMapper);
        auditRepository = audit;
        R2dbcTransactionManager transactionManager = new R2dbcTransactionManager(factory);
        detailsService = new DatabaseReactiveUserDetailsService(
                identities, new IamIdentityNormalizer()
        );
        auditSecurityContext = new SecurityContextAccessor("");
        AuditEventFactory auditEventFactory = new AuditEventFactory(objectMapper, "test");
        DefaultAuditEventWriter canonicalWriter = new DefaultAuditEventWriter(
                auditEventFactory,
                new PostgresAuditEventStore(client, objectMapper, auditEventFactory)
        );
        DefaultIamCanonicalAuditProducer canonicalAudit = new DefaultIamCanonicalAuditProducer(
                new AuditTrustedContextResolver(auditSecurityContext), canonicalWriter
        );
        provisioning = new IamAdminProvisioningService(
                identities,
                audit,
                new IamIdentityNormalizer(),
                new IamPasswordPolicy(),
                encoder,
                properties,
                transactionManager,
                canonicalAudit
        );
        selfService = new IamSelfService(
                identities, audit, new IamIdentityNormalizer(), new IamPasswordPolicy(), encoder,
                transactionManager, revocations, canonicalAudit
        );
        adminService = new IamAdminService(
                new IamAdminRepository(client), identities, audit,
                new IamIdentityNormalizer(), new IamPasswordPolicy(),
                new TemporaryCredentialGenerator(), encoder, properties, transactionManager, revocations,
                canonicalAudit
        );
    }

    @AfterAll
    static void tearDown() {
        postgres.stop();
    }

    @Test
    @Order(1)
    void bootstrapIsAtomicIdempotentAndProducesDatabasePrincipal() throws Exception {
        installRejectingAuditTrigger();
        IamAdminProvisioningService.BootstrapCommand command =
                new IamAdminProvisioningService.BootstrapCommand(
                        "Root.Admin", "Первый администратор", "root@example.test",
                        "Safe-Credential-42!", "bootstrap-test"
                );

        assertThatThrownBy(() -> provisioning.bootstrap(command).block())
                .hasMessageContaining("test audit failure");
        assertThat(identities.countUsers().block()).isZero();

        dropRejectingAuditTrigger();
        IamAdminProvisioningService.ProvisioningResult created = provisioning.bootstrap(command).block();
        assertThat(created).isNotNull();
        assertThat(created.changed()).isTrue();
        assertThat(identities.hasRole(created.userId(), "ADMIN").block()).isTrue();
        Long bootstrapCanonical = databaseClient.sql("""
                        SELECT count(*) AS total
                          FROM audit_events
                         WHERE event_type = 'access.bootstrap.completed'
                           AND actor_type = 'SYSTEM'
                           AND actor_id = 'iam-bootstrap'
                           AND target_id = :targetId
                        """)
                .bind("targetId", created.userId().toString())
                .map((row, metadata) -> row.get("total", Long.class)).one().block();
        assertThat(bootstrapCanonical).isEqualTo(1L);

        IamAdminProvisioningService.ProvisioningResult repeated = provisioning.bootstrap(command).block();
        assertThat(repeated).isNotNull();
        assertThat(repeated.changed()).isFalse();
        assertThat(identities.countUsers().block()).isEqualTo(1L);

        StepVerifier.create(detailsService.findByUsername("ROOT.ADMIN"))
                .assertNext(details -> {
                    assertThat(details).isInstanceOf(IamUserPrincipal.class);
                    IamUserPrincipal principal = (IamUserPrincipal) details;
                    assertThat(principal.userId()).isEqualTo(created.userId());
                    assertThat(principal.roles()).contains("ROLE_ADMIN");
                    assertThat(principal.permissions()).contains("IAM_USERS_MANAGE");
                    assertThat(principal.permissions()).doesNotContain("ORCHESTRATION_WORKER");
                    assertThat(principal.authorizationStamp()).startsWith("v1:");
                })
                .verifyComplete();
    }

    @Test
    @Order(2)
    void temporaryCredentialFirstUseHasExactlyOneConcurrentWinner() throws Exception {
        IamAdminProvisioningService.ProvisioningResult recovered = provisioning.recover(
                new IamAdminProvisioningService.RecoveryCommand(
                        "recovery.admin", "Recovery Admin", "recovery@example.test",
                        "BreakGlass-Credential-42!", "ops-user", "Break-glass drill",
                        "CHG-1001", "recovery-test"
                )
        ).block();
        assertThat(recovered).isNotNull();

        Instant now = Instant.now();
        List<Boolean> winners = Flux.merge(
                identities.consumeTemporaryCredential(recovered.userId(), now),
                identities.consumeTemporaryCredential(recovered.userId(), now)
        ).collectList().block();

        assertThat(winners).isNotNull();
        assertThat(winners).containsExactlyInAnyOrder(true, false);
        assertThat(identities.findById(recovered.userId()).block().temporaryCredentialUsedAt())
                .isNotNull();

        IamUserPrincipal principal = (IamUserPrincipal) detailsService
                .findByUsername("recovery.admin").block();
        assertThat(principal).isNotNull();

        installRejectingAuditTrigger();
        try {
            assertThatThrownBy(() -> selfService.updateProfile(
                    principal, "Rolled Back Name", "profile-rollback-test", "127.0.0.1"
            ).block()).hasMessageContaining("test audit failure");
        } finally {
            dropRejectingAuditTrigger();
        }
        assertThat(identities.findById(recovered.userId()).block().displayName())
                .isEqualTo("Recovery Admin");

        var beforeProfileUpdate = identities.findById(recovered.userId()).block();
        assertThat(beforeProfileUpdate).isNotNull();
        assertThat(asPrincipal(principal, selfService.updateProfile(
                principal, "  Recovery Admin Updated  ", "profile-update-test", "127.0.0.1"
        ))).isEqualTo("Recovery Admin Updated");
        var afterProfileUpdate = identities.findById(recovered.userId()).block();
        assertThat(afterProfileUpdate).isNotNull();
        assertThat(afterProfileUpdate.displayName()).isEqualTo("Recovery Admin Updated");
        assertThat(afterProfileUpdate.securityVersion()).isEqualTo(beforeProfileUpdate.securityVersion());
        assertThat(afterProfileUpdate.version()).isGreaterThan(beforeProfileUpdate.version());
        Long profileAuditEvents = databaseClient.sql("""
                        SELECT count(*) AS total
                          FROM iam_security_audit_events
                         WHERE event_type = 'USER_PROFILE_UPDATED'
                           AND metadata #>> '{after,displayName}' = 'Recovery Admin Updated'
                        """)
                .map((row, metadata) -> row.get("total", Long.class))
                .one().block();
        assertThat(profileAuditEvents).isEqualTo(1L);

        long securityVersionBefore = identities.findById(recovered.userId()).block().securityVersion();
        AtomicReference<UUID> passwordRevocation = new AtomicReference<>();
        Disposable passwordRevocationSubscription = revocations.nextFor(recovered.userId())
                .subscribe(passwordRevocation::set);
        try {
            asPrincipal(principal, selfService.changePassword(
                    principal,
                    "BreakGlass-Credential-42!",
                    "Permanent-Safe-Credential-84!",
                    "password-change-test",
                    "127.0.0.1"
            ));
        } finally {
            passwordRevocationSubscription.dispose();
        }
        assertThat(passwordRevocation).hasValue(recovered.userId());

        var afterChange = identities.findById(recovered.userId()).block();
        assertThat(afterChange).isNotNull();
        assertThat(afterChange.mustChangePassword()).isFalse();
        assertThat(afterChange.temporaryCredentialExpiresAt()).isNull();
        assertThat(afterChange.temporaryCredentialUsedAt()).isNull();
        assertThat(afterChange.securityVersion()).isGreaterThan(securityVersionBefore);
        List<String> selfCanonicalEvents = databaseClient.sql("""
                        SELECT event_type
                          FROM audit_events
                         WHERE target_id = :targetId
                         ORDER BY event_type
                        """)
                .bind("targetId", recovered.userId().toString())
                .map((row, metadata) -> row.get("event_type", String.class))
                .all().collectList().block();
        assertThat(selfCanonicalEvents).contains(
                "access.recovery.completed",
                "access.user.profile_updated",
                "access.user.password_changed"
        );
        String selfCanonicalCorpus = databaseClient.sql("""
                        SELECT string_agg(canonical_payload, ' ' ORDER BY event_id) AS corpus
                          FROM audit_events
                         WHERE target_id = :targetId
                        """)
                .bind("targetId", recovered.userId().toString())
                .map((row, metadata) -> row.get("corpus", String.class))
                .one().block();
        assertThat(selfCanonicalCorpus)
                .doesNotContain(
                        "recovery@example.test",
                        "BreakGlass-Credential-42!",
                        "Permanent-Safe-Credential-84!"
                );
    }

    @Test
    @Order(3)
    void adminMutationsAreAtomicVersionedAndPolicyChecked() throws Exception {
        IamUserPrincipal root = (IamUserPrincipal) detailsService.findByUsername("root.admin").block();
        assertThat(root).isNotNull();
        IamAdminService.Actor actor = new IamAdminService.Actor(
                root.userId(), root.getUsername(), "admin-api-test", "127.0.0.1"
        );

        installRejectingAuditTrigger();
        assertThatThrownBy(() -> asRoot(root, adminService.createUser(
                new CreateUserRequest("rollback.user", "Rollback User", "rollback@example.test", "test"),
                actor
        ))).hasMessageContaining("test audit failure");
        dropRejectingAuditTrigger();
        assertThat(identities.findByLogin("rollback.user").block()).isNull();

        installRejectingCanonicalAuditTrigger();
        assertThatThrownBy(() -> asRoot(root, adminService.createUser(
                new CreateUserRequest(
                        "canonical.rollback", "Canonical Rollback", "canonical.rollback@example.test", "test"
                ),
                actor
        ))).hasMessageContaining("canonical audit failure");
        dropRejectingCanonicalAuditTrigger();
        assertThat(identities.findByLogin("canonical.rollback").block()).isNull();
        Long rolledBackLegacy = databaseClient.sql("""
                        SELECT count(*) AS total
                          FROM iam_security_audit_events
                         WHERE target_identifier = 'canonical.rollback'
                        """)
                .map((row, metadata) -> row.get("total", Long.class)).one().block();
        assertThat(rolledBackLegacy).isZero();

        var created = asRoot(root, adminService.createUser(
                new CreateUserRequest("managed.user", "Managed User", "managed@example.test", "onboarding"),
                actor
        ));
        assertThat(created).isNotNull();
        assertThat(created.temporaryPassword()).hasSize(24);
        assertThat(created.user().roles()).extracting(role -> role.code()).containsExactly("USER");
        assertThat(created.user().effectivePermissions())
                .extracting(permission -> permission.code()).contains("PLATFORM_USE");

        Map<String, Object> canonical = databaseClient.sql("""
                        SELECT event.actor_id, event.target_id, event.resource_scope_type,
                               event.source_record_id, event.canonical_payload,
                               legacy.id::text AS legacy_id
                          FROM audit_events event
                          JOIN iam_security_audit_events legacy
                            ON event.source_record_id = legacy.id::text
                         WHERE event.event_type = 'access.user.created'
                           AND event.target_id = :targetId
                        """)
                .bind("targetId", created.user().id().toString())
                .map((row, metadata) -> Map.<String, Object>of(
                        "actorId", row.get("actor_id", String.class),
                        "targetId", row.get("target_id", String.class),
                        "scope", row.get("resource_scope_type", String.class),
                        "sourceId", row.get("source_record_id", String.class),
                        "legacyId", row.get("legacy_id", String.class),
                        "payload", row.get("canonical_payload", String.class)
                ))
                .one().block();
        assertThat(canonical).isNotNull();
        assertThat(canonical.get("actorId")).isEqualTo(root.userId().toString());
        assertThat(canonical.get("targetId")).isEqualTo(created.user().id().toString());
        assertThat(canonical.get("scope")).isEqualTo("INSTANCE");
        assertThat(canonical.get("sourceId")).isEqualTo(canonical.get("legacyId"));
        assertThat(canonical.get("payload").toString())
                .doesNotContain("managed@example.test", "temporaryPassword", "credential");

        UUID userRoleId = adminService.listRoles().block().stream()
                .filter(role -> role.code().equals("USER"))
                .findFirst().orElseThrow().id();
        AtomicReference<UUID> accessRevocation = new AtomicReference<>();
        Disposable accessRevocationSubscription = revocations.nextFor(created.user().id())
                .subscribe(accessRevocation::set);
        IamAdminDtos.UserDetail withDirectGrant;
        try {
            withDirectGrant = asRoot(root, adminService.replaceAccess(
                    created.user().id(),
                    new UpdateUserAccessRequest(
                            Set.of(userRoleId), Set.of("ORCHESTRATION_MANAGE"),
                            created.user().version(), "grant read access", false
                    ),
                    actor,
                    root
            ));
        } finally {
            accessRevocationSubscription.dispose();
        }
        assertThat(accessRevocation).hasValue(created.user().id());
        assertThat(withDirectGrant).isNotNull();
        assertThat(withDirectGrant.directPermissions()).containsExactly("ORCHESTRATION_MANAGE");
        assertThat(withDirectGrant.effectivePermissions())
                .extracting(permission -> permission.code())
                .contains("ORCHESTRATION_MANAGE", "ORCHESTRATION_EXECUTE", "ORCHESTRATION_VIEW");

        IamAdminDtos.UserDetail updatedProfile = asRoot(root, adminService.updateUser(
                created.user().id(),
                new UpdateUserRequest(
                        "Managed User Updated", "managed.updated@example.test",
                        UpdateUserRequest.UserStatus.LOCKED,
                        withDirectGrant.version(), "profile and status test"
                ),
                actor
        ));
        assertThat(updatedProfile.status()).isEqualTo("LOCKED");

        var listed = adminService.listUsers(new IamAdminRepository.UserQuery(
                "managed.user", null, null, 0, 25, "username", "asc"
        )).block();
        assertThat(listed).isNotNull();
        assertThat(listed.items()).singleElement().satisfies(summary ->
                assertThat(summary.effectivePermissionCount())
                        .isEqualTo(withDirectGrant.effectivePermissions().size()));

        long versionBeforeActivity = identities.findById(created.user().id()).block().version();
        Instant activityAt = Instant.now();
        identities.recordActivity(
                created.user().id(), activityAt, activityAt.plusSeconds(1)
        ).block();
        identities.recordSuccessfulLogin(created.user().id(), activityAt.plusSeconds(1)).block();
        assertThat(identities.findById(created.user().id()).block().version())
                .isEqualTo(versionBeforeActivity);

        databaseClient.sql("""
                INSERT INTO iam_users (
                    account_type, identity_source, username, normalized_username,
                    display_name, status, interactive_login_allowed
                ) VALUES (
                    'SERVICE', 'SERVICE', 'worker.service', 'worker.service',
                    'Worker Service', 'ACTIVE', FALSE
                )
                """).then().block();
        assertThatThrownBy(() -> provisioning.recover(
                new IamAdminProvisioningService.RecoveryCommand(
                        "worker.service", "Compromised Worker", "worker@example.test",
                        "Recovery-Credential-55!", "ops-user", "recovery boundary test",
                        "CHG-1002", "recovery-boundary-test"
                )
        ).block())
                .hasMessageContaining("existing LOCAL HUMAN");

        assertThatThrownBy(() -> asRoot(root, adminService.replaceAccess(
                created.user().id(),
                new UpdateUserAccessRequest(
                        Set.of(userRoleId), Set.of("IAM_USERS_MANAGE"),
                        withDirectGrant.version(), "unsafe grant", false
                ),
                actor,
                root
        )))
                .isInstanceOf(IamApiException.class)
                .extracting(exception -> ((IamApiException) exception).code())
                .isEqualTo("IAM_PERMISSION_NOT_ASSIGNABLE");

        assertThatThrownBy(() -> asRoot(root, adminService.replaceAccess(
                created.user().id(),
                new UpdateUserAccessRequest(
                        Set.of(userRoleId), Set.of(),
                        created.user().version(), "stale edit", false
                ),
                actor,
                root
        )))
                .isInstanceOf(IamApiException.class)
                .extracting(exception -> ((IamApiException) exception).code())
                .isEqualTo("IAM_VERSION_CONFLICT");

        var temporary = asRoot(root, adminService.resetTemporaryPassword(
                created.user().id(), "credential recovery", actor, root
        ));
        assertThat(temporary).isNotNull();
        assertThat(temporary.temporaryPassword()).hasSize(24);
        assertThat(identities.findById(created.user().id()).block().mustChangePassword()).isTrue();

        asRoot(root, adminService.revokeSessions(created.user().id(), "session security test", actor));

        IamAdminDtos.RoleSummary editableUserRole = adminService.getRole(userRoleId).block();
        assertThat(editableUserRole).isNotNull();
        asRoot(root, adminService.replaceRolePermissions(
                userRoleId,
                new UpdateRolePermissionsRequest(
                        editableUserRole.permissions(), editableUserRole.version(), "role audit test"
                ),
                actor
        ));

        List<String> canonicalEventTypes = databaseClient.sql("""
                        SELECT event_type
                          FROM audit_events
                         WHERE (target_type = 'USER' AND target_id = :userId)
                            OR (target_type = 'ROLE' AND target_id = :roleId)
                         ORDER BY event_type
                        """)
                .bind("userId", created.user().id().toString())
                .bind("roleId", userRoleId.toString())
                .map((row, metadata) -> row.get("event_type", String.class))
                .all().collectList().block();
        assertThat(canonicalEventTypes).contains(
                "access.user.created",
                "access.user.profile_updated",
                "access.user.status_changed",
                "access.user.permissions_replaced",
                "access.user.temporary_password_reset",
                "access.user.sessions_revoked",
                "access.role.permissions_replaced"
        );
        String canonicalCorpus = databaseClient.sql("""
                        SELECT string_agg(canonical_payload, ' ' ORDER BY event_id) AS corpus
                          FROM audit_events
                         WHERE target_id IN (:userId, :roleId)
                        """)
                .bind("userId", created.user().id().toString())
                .bind("roleId", userRoleId.toString())
                .map((row, metadata) -> row.get("corpus", String.class))
                .one().block();
        assertThat(canonicalCorpus)
                .doesNotContain("managed@example.test", "managed.updated@example.test", "temporaryPassword");

        long auditEvents = databaseClient.sql("SELECT count(*) AS total FROM iam_security_audit_events")
                .map((row, metadata) -> row.get("total", Long.class)).one().block();
        assertThat(auditEvents).isGreaterThanOrEqualTo(5L);
    }

    @Test
    @Order(4)
    void criticalIamCanonicalEventIsVisibleOnTheFirstReadAfterTransactionCommit() throws Exception {
        IamUserPrincipal root = (IamUserPrincipal) detailsService.findByUsername("root.admin").block();
        assertThat(root).isNotNull();
        IamAdminService.Actor actor = new IamAdminService.Actor(
                root.userId(), root.getUsername(), "iam-freshness-test", "127.0.0.1"
        );

        var created = asRoot(root, adminService.createUser(
                new CreateUserRequest(
                        "freshness.user", "Freshness User", "freshness@example.test", "performance acceptance"
                ),
                actor
        ));
        Instant transactionCompletionObservedAt = Instant.now();

        // No retry, polling or projector run is allowed between the transaction completion
        // above and this first SELECT through a separate R2DBC connection.
        Map<String, Object> firstRead = databaseClient.sql("""
                        SELECT event.event_id::text AS event_id,
                               event.recorded_at,
                               EXISTS (
                                   SELECT 1
                                     FROM audit_event_outbox outbox
                                    WHERE outbox.event_id = event.event_id
                               ) AS via_outbox
                          FROM audit_events event
                         WHERE event.event_type = 'access.user.created'
                           AND event.target_id = :targetId
                        """)
                .bind("targetId", created.user().id().toString())
                .map((row, metadata) -> Map.<String, Object>of(
                        "eventId", row.get("event_id", String.class),
                        "recordedAt", row.get("recorded_at", java.time.OffsetDateTime.class).toInstant(),
                        "viaOutbox", Boolean.TRUE.equals(row.get("via_outbox", Boolean.class))
                ))
                .one()
                .block();
        Instant firstReadCompletedAt = Instant.now();

        assertThat(firstRead).as("PERF-006 first read after successful IAM commit").isNotNull();
        assertThat(firstRead.get("eventId")).isNotNull();
        assertThat(firstRead.get("viaOutbox"))
                .as("critical IAM writes use the synchronous canonical transaction path")
                .isEqualTo(false);

        Path reportDirectory = Path.of("build/reports/audit-outbox-performance");
        Files.createDirectories(reportDirectory);
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("evidenceType", "SYNTHETIC_CRITICAL_IAM_COMMIT_VISIBILITY");
        evidence.put("synthetic", true);
        evidence.put("productionMeasurement", false);
        evidence.put("requirement", "PERF-006");
        evidence.put("proofMode", "first SELECT after transaction completion; no polling, retry or projector");
        evidence.put("firstReadAfterCommitVisible", true);
        evidence.put("recordedAt", firstRead.get("recordedAt"));
        evidence.put("transactionCompletionObservedAt", transactionCompletionObservedAt);
        evidence.put("firstReadCompletedAt", firstReadCompletedAt);
        evidence.put("testHarnessFirstReadMillis", Math.max(0.0d,
                Duration.between(transactionCompletionObservedAt, firstReadCompletedAt).toNanos()
                        / 1_000_000.0d));
        evidence.put("limitation",
                "Testcontainers PostgreSQL acceptance evidence; not a production latency measurement.");
        new ObjectMapper().findAndRegisterModules().writerWithDefaultPrettyPrinter().writeValue(
                reportDirectory.resolve("iam-critical-freshness.json").toFile(), evidence
        );
    }

    @Test
    @Order(5)
    void auditRetentionBacklogCountsOnlyRowsPastTheConfiguredCutoff() {
        Instant now = Instant.now();
        IamAuditEvent expired = new IamAuditEvent(
                now.minus(120, java.time.temporal.ChronoUnit.DAYS),
                "RETENTION_METRIC_TEST", "SUCCESS", null, "retention-test", "SERVICE",
                "AUDIT", null, "aggregate-only", "metric verification",
                "retention-metric-test", null, Map.of("safe", true)
        );

        StepVerifier.create(auditRepository.append(expired)
                        .then(auditRepository.countOlderThan(now.minus(90, java.time.temporal.ChronoUnit.DAYS))))
                .expectNext(1L)
                .verifyComplete();
    }

    @Test
    @Order(6)
    void durableProjectMembershipIsIdempotentAuditedRevocableAndRevalidated() {
        IamUserPrincipal root = (IamUserPrincipal) detailsService
                .findByUsername("root.admin").block();
        assertThat(root).isNotNull();
        IamAdminService.Actor actor = new IamAdminService.Actor(
                root.userId(), root.getUsername(),
                "project-membership-test", "127.0.0.1"
        );
        IamAdminDtos.CreatedUser created = asRoot(root, adminService.createUser(
                new CreateUserRequest(
                        "project.member",
                        "Project Member",
                        "project.member@example.test",
                        "project membership test"
                ),
                actor
        ));
        assertThat(created).isNotNull();
        UUID memberId = created.user().id();
        long securityVersionBefore = identities.findById(memberId)
                .block().securityVersion();
        UUID projectId = UUID.randomUUID();
        databaseClient.sql("""
                        INSERT INTO test_case_projects (
                            id, name, status, created_by, created_at, updated_at
                        ) VALUES (
                            :id, :name, 'ACTIVE', 'different-owner', now(), now()
                        )
                        """)
                .bind("id", projectId)
                .bind("name", "Membership test " + projectId)
                .then()
                .block();

        AtomicReference<UUID> grantRevocation = new AtomicReference<>();
        Disposable grantSubscription = revocations.nextFor(memberId)
                .subscribe(grantRevocation::set);
        IamAdminDtos.ProjectMembershipMutation granted;
        try {
            granted = asRoot(root, adminService.grantProjectMembership(
                    projectId,
                    memberId,
                    new GrantProjectMembershipRequest("least privilege grant"),
                    actor,
                    root
            ));
        } finally {
            grantSubscription.dispose();
        }
        assertThat(granted).isNotNull();
        assertThat(granted.changed()).isTrue();
        assertThat(granted.membership().active()).isTrue();
        assertThat(granted.membership().revision()).isEqualTo(1L);
        assertThat(grantRevocation).hasValue(memberId);

        IamAdminDtos.ProjectMembershipMutation repeatedGrant = asRoot(
                root,
                adminService.grantProjectMembership(
                        projectId,
                        memberId,
                        new GrantProjectMembershipRequest("idempotent retry"),
                        actor,
                        root
                )
        );
        assertThat(repeatedGrant.changed()).isFalse();
        assertThat(repeatedGrant.membership().id())
                .isEqualTo(granted.membership().id());

        IamUserPrincipal memberAfterGrant = (IamUserPrincipal) detailsService
                .findByUsername("project.member").block();
        assertThat(memberAfterGrant).isNotNull();
        assertThat(memberAfterGrant.projectIds())
                .containsExactly(projectId.toString());
        assertThat(identities.hasProjectAccess(
                memberId, memberAfterGrant.getUsername(), false, projectId).block())
                .isTrue();

        BackgroundAuthorizationService background =
                new BackgroundAuthorizationService(
                        identities,
                        new IamSecurityProperties(),
                        org.mockito.Mockito.mock(IamSecurityMetrics.class),
                        revocations
                );
        BackgroundAuthorizationSnapshot queued = new BackgroundAuthorizationSnapshot(
                memberId,
                memberAfterGrant.authorizationStamp(),
                "PLATFORM_USE",
                AuthorizationResourceScope.project(projectId.toString()),
                Instant.now()
        );
        StepVerifier.create(background.revalidate(queued)).verifyComplete();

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
        Disposable revokeSubscription = revocations.nextFor(memberId)
                .subscribe(revokeSignal::set);
        IamAdminDtos.ProjectMembershipMutation revoked;
        try {
            revoked = asRoot(root, adminService.revokeProjectMembership(
                    projectId,
                    granted.membership().id(),
                    new RevokeProjectMembershipRequest(
                            granted.membership().revision(),
                            "access no longer required"
                    ),
                    actor,
                    root
            ));
        } finally {
            revokeSubscription.dispose();
        }
        assertThat(revoked).isNotNull();
        assertThat(revoked.changed()).isTrue();
        assertThat(revoked.membership().active()).isFalse();
        assertThat(revoked.membership().revision()).isEqualTo(2L);
        assertThat(revokeSignal).hasValue(memberId);

        StepVerifier.create(background.revalidate(queued))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();
        IamUserPrincipal memberAfterRevoke = (IamUserPrincipal) detailsService
                .findByUsername("project.member").block();
        assertThat(memberAfterRevoke).isNotNull();
        assertThat(memberAfterRevoke.projectIds()).isEmpty();
        assertThat(identities.findById(memberId).block().securityVersion())
                .isEqualTo(securityVersionBefore + 2);

        IamAdminDtos.ProjectMembershipMutation repeatedRevoke = asRoot(
                root,
                adminService.revokeProjectMembership(
                        projectId,
                        granted.membership().id(),
                        new RevokeProjectMembershipRequest(
                                granted.membership().revision(),
                                "access no longer required"
                        ),
                        actor,
                        root
                )
        );
        assertThat(repeatedRevoke.changed()).isFalse();

        assertThatThrownBy(() -> asRoot(
                root,
                adminService.revokeProjectMembership(
                        projectId,
                        granted.membership().id(),
                        new RevokeProjectMembershipRequest(
                                granted.membership().revision(),
                                "different retry"
                        ),
                        actor,
                        root
                )
        ))
                .isInstanceOf(IamApiException.class)
                .extracting(exception -> ((IamApiException) exception).code())
                .isEqualTo("IAM_PROJECT_MEMBERSHIP_VERSION_CONFLICT");

        List<String> membershipEvents = databaseClient.sql("""
                        SELECT event_type
                          FROM audit_events
                         WHERE target_type = 'PROJECT_MEMBERSHIP'
                           AND target_id = :membershipId
                         ORDER BY event_type
                        """)
                .bind("membershipId", granted.membership().id().toString())
                .map((row, metadata) -> row.get("event_type", String.class))
                .all().collectList().block();
        assertThat(membershipEvents).containsExactly(
                "access.project.membership_granted",
                "access.project.membership_revoked"
        );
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
    }

    @Test
    @Order(7)
    void projectPermissionMigrationBackfillsExistingDefaultRoleWithoutDelete() {
        Set<String> userProjectPermissions = databaseClient.sql("""
                        SELECT p.code
                          FROM iam_role_permissions rp
                          JOIN iam_roles r ON r.id = rp.role_id
                          JOIN iam_permissions p ON p.id = rp.permission_id
                         WHERE r.code = 'USER'
                           AND p.code LIKE 'PROJECT_%'
                        """)
                .map((row, metadata) -> row.get("code", String.class))
                .all()
                .collect(java.util.stream.Collectors.toSet())
                .block();

        assertThat(userProjectPermissions)
                .containsExactlyInAnyOrder(
                        "PROJECT_VIEW",
                        "PROJECT_CREATE",
                        "PROJECT_EDIT",
                        "PROJECT_ARCHIVE"
                )
                .doesNotContain("PROJECT_DELETE");
    }

    private static void installRejectingAuditTrigger() throws Exception {
        try (Connection connection = postgres.createConnection(""); Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE OR REPLACE FUNCTION iam_test_reject_audit()
                    RETURNS TRIGGER LANGUAGE plpgsql AS $$
                    BEGIN
                        RAISE EXCEPTION 'test audit failure';
                    END;
                    $$
                    """);
            statement.execute("""
                    CREATE TRIGGER trg_iam_test_reject_audit
                    BEFORE INSERT ON iam_security_audit_events
                    FOR EACH ROW EXECUTE FUNCTION iam_test_reject_audit()
                    """);
        }
    }

    private static void dropRejectingAuditTrigger() throws Exception {
        try (Connection connection = postgres.createConnection(""); Statement statement = connection.createStatement()) {
            statement.execute("DROP TRIGGER trg_iam_test_reject_audit ON iam_security_audit_events");
            statement.execute("DROP FUNCTION iam_test_reject_audit()");
        }
    }

    private static void installRejectingCanonicalAuditTrigger() throws Exception {
        try (Connection connection = postgres.createConnection(""); Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE OR REPLACE FUNCTION iam_test_reject_canonical_audit()
                    RETURNS TRIGGER LANGUAGE plpgsql AS $$
                    BEGIN
                        RAISE EXCEPTION 'canonical audit failure';
                    END;
                    $$
                    """);
            statement.execute("""
                    CREATE TRIGGER trg_iam_test_reject_canonical_audit
                    BEFORE INSERT ON audit_events
                    FOR EACH ROW EXECUTE FUNCTION iam_test_reject_canonical_audit()
                    """);
        }
    }

    private static void dropRejectingCanonicalAuditTrigger() throws Exception {
        try (Connection connection = postgres.createConnection(""); Statement statement = connection.createStatement()) {
            statement.execute("DROP TRIGGER trg_iam_test_reject_canonical_audit ON audit_events");
            statement.execute("DROP FUNCTION iam_test_reject_canonical_audit()");
        }
    }

    private static <T> T asRoot(IamUserPrincipal root, Mono<T> operation) {
        return asPrincipal(root, operation);
    }

    private static <T> T asPrincipal(IamUserPrincipal principal, Mono<T> operation) {
        RequestIdentity identity = RequestIdentity.authenticated(
                principal.getUsername(), principal.userId().toString(), principal.roles(),
                List.copyOf(principal.permissions()),
                List.of(), List.of()
        );
        return auditSecurityContext.runAs(identity, operation).block();
    }
}
