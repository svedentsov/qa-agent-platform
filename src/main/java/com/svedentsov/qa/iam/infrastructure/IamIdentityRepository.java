package com.svedentsov.qa.iam.infrastructure;

import com.svedentsov.qa.iam.domain.EffectiveAccess;
import com.svedentsov.qa.iam.domain.EffectivePermissionResolver;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamRoleGrant;
import com.svedentsov.qa.iam.domain.IamUserRecord;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.domain.PermissionProvenance;
import com.svedentsov.qa.iam.domain.StoredPermissionGrant;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class IamIdentityRepository {

    private static final String USER_COLUMNS = """
            id, account_type, identity_source, username, normalized_username,
            email, normalized_email, display_name, password_hash, status,
            interactive_login_allowed, must_change_password,
            temporary_credential_expires_at, temporary_credential_used_at,
            security_version, credential_changed_at, last_login_at, last_activity_at,
            created_at, updated_at, version
            """;

    private final DatabaseClient databaseClient;
    private final EffectivePermissionResolver permissionResolver;

    public IamIdentityRepository(
            DatabaseClient databaseClient,
            EffectivePermissionResolver permissionResolver
    ) {
        this.databaseClient = databaseClient;
        this.permissionResolver = permissionResolver;
    }

    public Mono<IamUserRecord> findByLogin(String normalizedLogin) {
        return databaseClient.sql("SELECT " + USER_COLUMNS + " FROM iam_users "
                        + "WHERE normalized_username = :login OR normalized_email = :login LIMIT 1")
                .bind("login", normalizedLogin)
                .map((row, metadata) -> mapUser(row))
                .one();
    }

    public Mono<IamUserRecord> findByNormalizedUsername(String normalizedUsername) {
        return databaseClient.sql("SELECT " + USER_COLUMNS + " FROM iam_users "
                        + "WHERE normalized_username = :username")
                .bind("username", normalizedUsername)
                .map((row, metadata) -> mapUser(row))
                .one();
    }

    public Mono<IamUserRecord> findById(UUID userId) {
        return databaseClient.sql("SELECT " + USER_COLUMNS + " FROM iam_users WHERE id = :id")
                .bind("id", userId)
                .map((row, metadata) -> mapUser(row))
                .one();
    }

    public Mono<IamUserRecord> findByIdForUpdate(UUID userId) {
        return databaseClient.sql("SELECT " + USER_COLUMNS + " FROM iam_users WHERE id = :id FOR UPDATE")
                .bind("id", userId)
                .map((row, metadata) -> mapUser(row))
                .one();
    }

    public Flux<IamRoleGrant> findRoles(UUID userId) {
        return databaseClient.sql("""
                        SELECT r.id, r.code, r.name, r.is_system, r.is_editable, r.security_version
                          FROM iam_user_roles ur
                          JOIN iam_roles r ON r.id = ur.role_id
                         WHERE ur.user_id = :userId AND NOT r.is_archived
                         ORDER BY r.code
                        """)
                .bind("userId", userId)
                .map((row, metadata) -> new IamRoleGrant(
                        require(row, "id", UUID.class),
                        require(row, "code", String.class),
                        require(row, "name", String.class),
                        Boolean.TRUE.equals(row.get("is_system", Boolean.class)),
                        Boolean.TRUE.equals(row.get("is_editable", Boolean.class)),
                        require(row, "security_version", Long.class)
                ))
                .all();
    }

    public Flux<StoredPermissionGrant> findStoredPermissionGrants(UUID userId) {
        return databaseClient.sql("""
                        SELECT p.code AS permission_code,
                               'ROLE' AS source_type,
                               r.id AS source_id,
                               r.code AS source_code
                          FROM iam_user_roles ur
                          JOIN iam_roles r ON r.id = ur.role_id AND NOT r.is_archived
                          JOIN iam_role_permissions rp ON rp.role_id = r.id
                          JOIN iam_permissions p ON p.id = rp.permission_id AND p.enabled
                         WHERE ur.user_id = :userId
                        UNION ALL
                        SELECT p.code AS permission_code,
                               'DIRECT' AS source_type,
                               u.id AS source_id,
                               'DIRECT' AS source_code
                          FROM iam_user_permissions up
                          JOIN iam_users u ON u.id = up.user_id
                          JOIN iam_permissions p ON p.id = up.permission_id AND p.enabled
                         WHERE up.user_id = :userId
                        ORDER BY permission_code, source_type, source_code
                        """)
                .bind("userId", userId)
                .map((row, metadata) -> new StoredPermissionGrant(
                        require(row, "permission_code", String.class),
                        PermissionProvenance.Source.valueOf(require(row, "source_type", String.class)),
                        require(row, "source_id", UUID.class),
                        require(row, "source_code", String.class)
                ))
                .all();
    }

    public Mono<Long> catalogVersion() {
        return databaseClient.sql("""
                        SELECT catalog_version
                          FROM iam_authorization_state
                         WHERE singleton_id = 1
                        """)
                .map((row, metadata) -> require(row, "catalog_version", Long.class))
                .one();
    }

    public Mono<EffectiveAccess> loadEffectiveAccess(IamUserRecord user) {
        return Mono.zip(
                        findRoles(user.id()).collectList(),
                        findStoredPermissionGrants(user.id()).collectList(),
                        catalogVersion()
                )
                .map(tuple -> permissionResolver.resolve(
                        user, tuple.getT1(), tuple.getT2(), tuple.getT3()
                ));
    }

    public Mono<EffectiveAccess> loadEffectiveAccess(UUID userId) {
        return findById(userId).flatMap(this::loadEffectiveAccess);
    }

    /** Active durable local project grants loaded into a fresh session snapshot. */
    public Flux<UUID> findActiveProjectIds(UUID userId) {
        return databaseClient.sql("""
                        SELECT membership.project_id
                          FROM project_memberships membership
                          JOIN test_case_projects project
                            ON project.id = membership.project_id
                         WHERE membership.user_id = :userId
                           AND membership.revoked_at IS NULL
                         ORDER BY membership.project_id
                        """)
                .bind("userId", userId)
                .map((row, metadata) -> require(
                        row, "project_id", UUID.class
                ))
                .all();
    }

    /**
     * Revalidates a queued local actor directly from durable state. Captured
     * request claims are deliberately not consulted here.
     */
    public Mono<Boolean> hasProjectAccess(
            UUID userId,
            String username,
            boolean administrator,
            UUID projectId
    ) {
        return databaseClient.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM test_case_projects project
                             WHERE project.id = :projectId
                               AND (
                                   :administrator = TRUE
                                   OR lower(btrim(project.created_by)) =
                                      lower(btrim(:userId))
                                   OR lower(btrim(project.created_by)) =
                                      lower(btrim(:username))
                                   OR EXISTS (
                                       SELECT 1
                                         FROM project_memberships membership
                                        WHERE membership.project_id = project.id
                                          AND membership.user_id = :userUuid
                                          AND membership.revoked_at IS NULL
                                   )
                               )
                        ) AS allowed
                        """)
                .bind("projectId", projectId)
                .bind("administrator", administrator)
                .bind("userId", userId.toString())
                .bind("username", username)
                .bind("userUuid", userId)
                .map((row, metadata) -> Boolean.TRUE.equals(
                        row.get("allowed", Boolean.class)
                ))
                .one()
                .defaultIfEmpty(false);
    }

    public Mono<Long> countUsers() {
        return databaseClient.sql("SELECT count(*) AS user_count FROM iam_users")
                .map((row, metadata) -> require(row, "user_count", Long.class))
                .one();
    }

    public Mono<Void> acquireBootstrapLock() {
        return databaseClient.sql("SELECT pg_advisory_xact_lock(hashtext('iam:bootstrap'))")
                .then();
    }

    public Mono<UUID> insertLocalHuman(
            String username,
            String normalizedUsername,
            String email,
            String normalizedEmail,
            String displayName,
            String passwordHash,
            boolean mustChangePassword,
            Instant temporaryCredentialExpiresAt,
            UUID actorId
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO iam_users (
                            account_type, identity_source, username, normalized_username,
                            email, normalized_email, display_name, password_hash, status,
                            interactive_login_allowed, must_change_password,
                            temporary_credential_expires_at, credential_changed_at,
                            created_by, updated_by
                        ) VALUES (
                            'HUMAN', 'LOCAL', :username, :normalizedUsername,
                            :email, :normalizedEmail, :displayName, :passwordHash, 'ACTIVE',
                            TRUE, :mustChangePassword, :temporaryExpiresAt, now(), :actorId, :actorId
                        )
                        RETURNING id
                        """)
                .bind("username", username)
                .bind("normalizedUsername", normalizedUsername)
                .bind("displayName", displayName)
                .bind("passwordHash", passwordHash)
                .bind("mustChangePassword", mustChangePassword);
        spec = bindNullable(spec, "email", email, String.class);
        spec = bindNullable(spec, "normalizedEmail", normalizedEmail, String.class);
        spec = bindNullable(spec, "temporaryExpiresAt", offset(temporaryCredentialExpiresAt), OffsetDateTime.class);
        spec = bindNullable(spec, "actorId", actorId, UUID.class);
        return spec.map((row, metadata) -> require(row, "id", UUID.class)).one();
    }

    public Mono<Void> assignRole(UUID userId, String roleCode, UUID actorId, String reason) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO iam_user_roles (user_id, role_id, assigned_by, reason)
                        SELECT :userId, id, :actorId, :reason
                          FROM iam_roles
                         WHERE code = :roleCode AND NOT is_archived
                        ON CONFLICT (user_id, role_id) DO NOTHING
                        """)
                .bind("userId", userId)
                .bind("roleCode", roleCode);
        spec = bindNullable(spec, "actorId", actorId, UUID.class);
        spec = bindNullable(spec, "reason", reason, String.class);
        return spec.then()
                .then(hasRole(userId, roleCode)
                        .filter(Boolean::booleanValue)
                        .switchIfEmpty(Mono.error(() -> new IllegalStateException("Role is missing: " + roleCode)))
                        .then());
    }

    public Mono<Boolean> hasRole(UUID userId, String roleCode) {
        return databaseClient.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM iam_user_roles ur
                              JOIN iam_roles r ON r.id = ur.role_id
                             WHERE ur.user_id = :userId
                               AND r.code = :roleCode
                               AND NOT r.is_archived
                        ) AS has_role
                        """)
                .bind("userId", userId)
                .bind("roleCode", roleCode)
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("has_role", Boolean.class)))
                .one();
    }

    public Mono<Void> recoverLocalHuman(
            UUID userId,
            String displayName,
            String email,
            String normalizedEmail,
            String passwordHash,
            Instant temporaryCredentialExpiresAt
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        UPDATE iam_users
                           SET display_name = :displayName,
                               email = :email,
                               normalized_email = :normalizedEmail,
                               password_hash = :passwordHash,
                               status = 'ACTIVE',
                               interactive_login_allowed = TRUE,
                               must_change_password = TRUE,
                               temporary_credential_expires_at = :temporaryExpiresAt,
                               temporary_credential_used_at = NULL,
                               credential_changed_at = now(),
                               updated_by = NULL
                         WHERE id = :userId
                           AND account_type = 'HUMAN'
                           AND identity_source = 'LOCAL'
                        """)
                .bind("userId", userId)
                .bind("displayName", displayName)
                .bind("passwordHash", passwordHash)
                .bind("temporaryExpiresAt", offset(temporaryCredentialExpiresAt));
        spec = bindNullable(spec, "email", email, String.class);
        spec = bindNullable(spec, "normalizedEmail", normalizedEmail, String.class);
        return spec.fetch().rowsUpdated()
                .filter(updated -> updated == 1)
                .switchIfEmpty(Mono.error(() -> new IllegalStateException(
                        "Recovery target must be an existing LOCAL HUMAN"
                )))
                .then();
    }

    public Mono<Boolean> consumeTemporaryCredential(UUID userId, Instant now) {
        return databaseClient.sql("""
                        UPDATE iam_users
                           SET temporary_credential_used_at = :now,
                               last_login_at = :now,
                               last_activity_at = :now
                         WHERE id = :userId
                           AND must_change_password
                           AND temporary_credential_used_at IS NULL
                           AND temporary_credential_expires_at > :now
                        """)
                .bind("userId", userId)
                .bind("now", offset(now))
                .fetch().rowsUpdated()
                .map(updated -> updated == 1);
    }

    public Mono<Void> recordSuccessfulLogin(UUID userId, Instant now) {
        return databaseClient.sql("""
                        UPDATE iam_users
                           SET last_login_at = :now,
                               last_activity_at = :now
                         WHERE id = :userId
                        """)
                .bind("userId", userId)
                .bind("now", offset(now))
                .then();
    }

    public Mono<Void> recordActivity(UUID userId, Instant now, Instant threshold) {
        return databaseClient.sql("""
                        UPDATE iam_users
                           SET last_activity_at = :now
                         WHERE id = :userId
                           AND (last_activity_at IS NULL OR last_activity_at < :threshold)
                        """)
                .bind("userId", userId)
                .bind("now", offset(now))
                .bind("threshold", offset(threshold))
                .then();
    }

    public Mono<Boolean> updateOwnDisplayName(UUID userId, String displayName) {
        return databaseClient.sql("""
                        UPDATE iam_users
                           SET display_name = :displayName,
                               updated_by = :userId
                         WHERE id = :userId
                           AND account_type = 'HUMAN'
                           AND status = 'ACTIVE'
                           AND interactive_login_allowed
                        """)
                .bind("userId", userId)
                .bind("displayName", displayName)
                .fetch().rowsUpdated()
                .map(updated -> updated == 1);
    }

    public Mono<Boolean> replacePassword(
            UUID userId,
            String expectedPasswordHash,
            String newPasswordHash,
            boolean clearTemporaryCredential
    ) {
        String temporaryUpdate = clearTemporaryCredential
                ? """
                  , must_change_password = FALSE
                  , temporary_credential_expires_at = NULL
                  , temporary_credential_used_at = NULL
                  """
                : "";
        return databaseClient.sql("""
                        UPDATE iam_users
                           SET password_hash = :newPasswordHash,
                               credential_changed_at = now()
                        """ + temporaryUpdate + """
                         WHERE id = :userId
                           AND password_hash = :expectedPasswordHash
                        """)
                .bind("userId", userId)
                .bind("expectedPasswordHash", expectedPasswordHash)
                .bind("newPasswordHash", newPasswordHash)
                .fetch().rowsUpdated()
                .map(updated -> updated == 1);
    }

    public Mono<Void> revokeSessions(UUID userId) {
        return databaseClient.sql("""
                        UPDATE iam_users
                           SET security_version = security_version + 1
                         WHERE id = :userId
                        """)
                .bind("userId", userId)
                .then();
    }

    private IamUserRecord mapUser(Row row) {
        return new IamUserRecord(
                require(row, "id", UUID.class),
                IamAccountType.valueOf(require(row, "account_type", String.class)),
                IamIdentitySource.valueOf(require(row, "identity_source", String.class)),
                require(row, "username", String.class),
                require(row, "normalized_username", String.class),
                row.get("email", String.class),
                row.get("normalized_email", String.class),
                require(row, "display_name", String.class),
                row.get("password_hash", String.class),
                IamUserStatus.valueOf(require(row, "status", String.class)),
                Boolean.TRUE.equals(row.get("interactive_login_allowed", Boolean.class)),
                Boolean.TRUE.equals(row.get("must_change_password", Boolean.class)),
                instant(row.get("temporary_credential_expires_at", OffsetDateTime.class)),
                instant(row.get("temporary_credential_used_at", OffsetDateTime.class)),
                require(row, "security_version", Long.class),
                instant(row.get("credential_changed_at", OffsetDateTime.class)),
                instant(row.get("last_login_at", OffsetDateTime.class)),
                instant(row.get("last_activity_at", OffsetDateTime.class)),
                instant(require(row, "created_at", OffsetDateTime.class)),
                instant(require(row, "updated_at", OffsetDateTime.class)),
                require(row, "version", Long.class)
        );
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime offset(Instant value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }

    private static <T> T require(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), () -> column + " must not be null");
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }
}
