package com.svedentsov.qa.iam.infrastructure;

import com.svedentsov.qa.iam.api.IamAdminDtos;
import com.svedentsov.qa.iam.domain.IamRoleGrant;
import com.svedentsov.qa.iam.domain.PermissionAudience;
import com.svedentsov.qa.iam.domain.PermissionGrantPolicy;
import com.svedentsov.qa.iam.domain.PermissionRiskLevel;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Repository
public class IamAdminRepository {

    private static final Set<String> USER_SORT_FIELDS = Set.of(
            "username", "display_name", "status", "last_login_at", "last_activity_at", "created_at"
    );

    private final DatabaseClient databaseClient;

    public IamAdminRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    public Mono<IamAdminDtos.UserPage> findUsers(UserQuery query) {
        String sort = USER_SORT_FIELDS.contains(query.sort()) ? query.sort() : "username";
        String direction = "desc".equalsIgnoreCase(query.direction()) ? "DESC" : "ASC";
        String where = userWhere(query);
        DatabaseClient.GenericExecuteSpec rows = databaseClient.sql("""
                SELECT u.id, u.username, u.display_name, u.email, u.status, u.must_change_password,
                       u.last_login_at, u.last_activity_at, u.version,
                       COALESCE(string_agg(DISTINCT r.code, ',' ORDER BY r.code), '') AS role_codes,
                       (SELECT count(*) FROM iam_user_permissions dup
                         WHERE dup.user_id = u.id) AS direct_permission_count,
                       CASE WHEN bool_or(r.code = 'ADMIN')
                            THEN (SELECT count(*) FROM iam_permissions ap
                                   WHERE ap.enabled AND ap.audience = 'HUMAN')
                            ELSE (WITH RECURSIVE effective(permission_id) AS (
                                      SELECT grant_set.permission_id
                                        FROM (
                                            SELECT up.permission_id
                                              FROM iam_user_permissions up
                                             WHERE up.user_id = u.id
                                            UNION
                                            SELECT rp.permission_id
                                              FROM iam_user_roles eur
                                              JOIN iam_roles er ON er.id = eur.role_id AND NOT er.is_archived
                                              JOIN iam_role_permissions rp ON rp.role_id = er.id
                                             WHERE eur.user_id = u.id
                                        ) grant_set
                                      UNION
                                      SELECT dependency.required_permission_id
                                        FROM iam_permission_dependencies dependency
                                        JOIN effective inherited
                                          ON inherited.permission_id = dependency.permission_id
                                  )
                                  SELECT count(DISTINCT effective.permission_id)
                                    FROM effective
                                    JOIN iam_permissions ep ON ep.id = effective.permission_id
                                   WHERE ep.enabled AND ep.audience = 'HUMAN')
                       END AS effective_permission_count
                  FROM iam_users u
                  LEFT JOIN iam_user_roles ur ON ur.user_id = u.id
                  LEFT JOIN iam_roles r ON r.id = ur.role_id AND NOT r.is_archived
                """ + where + """
                 GROUP BY u.id
                 ORDER BY u.""" + sort + " " + direction + ", u.id ASC " + """
                 LIMIT :limit OFFSET :offset
                """)
                .bind("limit", query.size())
                .bind("offset", (long) query.page() * query.size());
        rows = bindUserQuery(rows, query);

        DatabaseClient.GenericExecuteSpec count = databaseClient.sql(
                "SELECT count(*) AS total FROM iam_users u " + where
        );
        count = bindUserQuery(count, query);

        Mono<List<IamAdminDtos.UserSummary>> items = rows
                .map((row, metadata) -> mapUserSummary(row))
                .all().collectList();
        Mono<Long> total = count.map((row, metadata) -> require(row, "total", Long.class)).one();
        return Mono.zip(items, total).map(tuple -> new IamAdminDtos.UserPage(
                tuple.getT1(), query.page(), query.size(), tuple.getT2(),
                tuple.getT2() == 0 ? 0 : (int) Math.ceil((double) tuple.getT2() / query.size())
        ));
    }

    public Flux<String> findDirectPermissionCodes(UUID userId) {
        return databaseClient.sql("""
                        SELECT p.code
                          FROM iam_user_permissions up
                          JOIN iam_permissions p ON p.id = up.permission_id
                         WHERE up.user_id = :userId AND p.enabled
                         ORDER BY p.display_order, p.code
                        """)
                .bind("userId", userId)
                .map((row, metadata) -> require(row, "code", String.class))
                .all();
    }

    public Mono<Boolean> projectExists(UUID projectId) {
        return databaseClient.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM test_case_projects project
                             WHERE project.id = :projectId
                        ) AS present
                        """)
                .bind("projectId", projectId)
                .map((row, metadata) -> Boolean.TRUE.equals(
                        row.get("present", Boolean.class)
                ))
                .one()
                .defaultIfEmpty(false);
    }

    public Flux<IamAdminDtos.ProjectMembership> findProjectMemberships(
            UUID projectId,
            boolean includeRevoked
    ) {
        return databaseClient.sql("""
                        SELECT membership.id,
                               membership.project_id,
                               membership.user_id,
                               member.username,
                               member.display_name,
                               membership.granted_by,
                               membership.grant_reason,
                               membership.granted_at,
                               membership.revoked_at,
                               membership.revoked_by,
                               membership.revocation_reason,
                               membership.revision
                          FROM project_memberships membership
                          JOIN iam_users member ON member.id = membership.user_id
                         WHERE membership.project_id = :projectId
                           AND (:includeRevoked = TRUE OR membership.revoked_at IS NULL)
                         ORDER BY membership.revoked_at NULLS FIRST,
                                  lower(member.username),
                                  membership.granted_at DESC,
                                  membership.id
                        """)
                .bind("projectId", projectId)
                .bind("includeRevoked", includeRevoked)
                .map((row, metadata) -> mapProjectMembership(row))
                .all();
    }

    public Mono<IamAdminDtos.ProjectMembershipMutation> grantProjectMembership(
            UUID projectId,
            UUID userId,
            UUID actorId,
            String reason,
            Instant now
    ) {
        return databaseClient.sql("""
                        WITH inserted AS (
                            INSERT INTO project_memberships (
                                id, project_id, user_id, granted_by,
                                grant_reason, granted_at
                            )
                            SELECT gen_random_uuid(), project.id, member.id,
                                   :actorId, :reason, :now
                              FROM test_case_projects project
                              JOIN iam_users member ON member.id = :userId
                             WHERE project.id = :projectId
                               AND project.status = 'ACTIVE'
                               AND member.account_type = 'HUMAN'
                               AND member.identity_source = 'LOCAL'
                               AND member.status = 'ACTIVE'
                               AND member.interactive_login_allowed
                            ON CONFLICT (project_id, user_id)
                                WHERE revoked_at IS NULL
                            DO NOTHING
                            RETURNING *, TRUE AS changed
                        ), selected AS (
                            SELECT * FROM inserted
                            UNION ALL
                            SELECT existing.*, FALSE AS changed
                              FROM project_memberships existing
                             WHERE existing.project_id = :projectId
                               AND existing.user_id = :userId
                               AND existing.revoked_at IS NULL
                               AND NOT EXISTS (SELECT 1 FROM inserted)
                            LIMIT 1
                        )
                        SELECT selected.id,
                               selected.project_id,
                               selected.user_id,
                               member.username,
                               member.display_name,
                               selected.granted_by,
                               selected.grant_reason,
                               selected.granted_at,
                               selected.revoked_at,
                               selected.revoked_by,
                               selected.revocation_reason,
                               selected.revision,
                               selected.changed
                          FROM selected
                          JOIN iam_users member ON member.id = selected.user_id
                        """)
                .bind("projectId", projectId)
                .bind("userId", userId)
                .bind("actorId", actorId)
                .bind("reason", reason)
                .bind("now", now.atOffset(ZoneOffset.UTC))
                .map((row, metadata) -> new IamAdminDtos.ProjectMembershipMutation(
                        mapProjectMembership(row),
                        Boolean.TRUE.equals(row.get("changed", Boolean.class))
                ))
                .one();
    }

    public Mono<IamAdminDtos.ProjectMembershipMutation> revokeProjectMembership(
            UUID projectId,
            UUID membershipId,
            long expectedRevision,
            UUID actorId,
            String reason,
            Instant now
    ) {
        return databaseClient.sql("""
                        WITH updated AS (
                            UPDATE project_memberships membership
                               SET revoked_at = :now,
                                   revoked_by = :actorId,
                                   revocation_reason = :reason,
                                   revision = membership.revision + 1
                             WHERE membership.id = :membershipId
                               AND membership.project_id = :projectId
                               AND membership.revoked_at IS NULL
                               AND membership.revision = :expectedRevision
                            RETURNING membership.*, TRUE AS changed
                        ), selected AS (
                            SELECT * FROM updated
                            UNION ALL
                            SELECT existing.*, FALSE AS changed
                              FROM project_memberships existing
                             WHERE existing.id = :membershipId
                               AND existing.project_id = :projectId
                               AND existing.revoked_at IS NOT NULL
                               AND existing.revision = :expectedRevision + 1
                               AND existing.revoked_by = :actorId
                               AND existing.revocation_reason = :reason
                               AND NOT EXISTS (SELECT 1 FROM updated)
                            LIMIT 1
                        )
                        SELECT selected.id,
                               selected.project_id,
                               selected.user_id,
                               member.username,
                               member.display_name,
                               selected.granted_by,
                               selected.grant_reason,
                               selected.granted_at,
                               selected.revoked_at,
                               selected.revoked_by,
                               selected.revocation_reason,
                               selected.revision,
                               selected.changed
                          FROM selected
                          JOIN iam_users member ON member.id = selected.user_id
                        """)
                .bind("projectId", projectId)
                .bind("membershipId", membershipId)
                .bind("expectedRevision", expectedRevision)
                .bind("actorId", actorId)
                .bind("reason", reason)
                .bind("now", now.atOffset(ZoneOffset.UTC))
                .map((row, metadata) -> new IamAdminDtos.ProjectMembershipMutation(
                        mapProjectMembership(row),
                        Boolean.TRUE.equals(row.get("changed", Boolean.class))
                ))
                .one();
    }

    public Flux<IamAdminDtos.RoleSummary> findRoles() {
        return databaseClient.sql("""
                        SELECT r.id, r.code, r.name, r.description, r.is_system, r.is_default,
                               r.is_editable, r.is_archived, r.security_version, r.version,
                               count(DISTINCT ur.user_id) AS user_count,
                               COALESCE(string_agg(DISTINCT p.code, ',' ORDER BY p.code), '') AS permission_codes
                          FROM iam_roles r
                          LEFT JOIN iam_user_roles ur ON ur.role_id = r.id
                          LEFT JOIN iam_role_permissions rp ON rp.role_id = r.id
                          LEFT JOIN iam_permissions p ON p.id = rp.permission_id AND p.enabled
                         GROUP BY r.id
                         ORDER BY r.is_system DESC, r.code
                        """)
                .map((row, metadata) -> mapRoleSummary(row))
                .all();
    }

    public Mono<IamAdminDtos.RoleSummary> findRole(UUID roleId) {
        return databaseClient.sql("""
                        SELECT r.id, r.code, r.name, r.description, r.is_system, r.is_default,
                               r.is_editable, r.is_archived, r.security_version, r.version,
                               count(DISTINCT ur.user_id) AS user_count,
                               COALESCE(string_agg(DISTINCT p.code, ',' ORDER BY p.code), '') AS permission_codes
                          FROM iam_roles r
                          LEFT JOIN iam_user_roles ur ON ur.role_id = r.id
                          LEFT JOIN iam_role_permissions rp ON rp.role_id = r.id
                          LEFT JOIN iam_permissions p ON p.id = rp.permission_id AND p.enabled
                         WHERE r.id = :roleId
                         GROUP BY r.id
                        """)
                .bind("roleId", roleId)
                .map((row, metadata) -> mapRoleSummary(row))
                .one();
    }

    public Flux<IamAdminDtos.PermissionItem> findPermissions() {
        return databaseClient.sql("""
                        SELECT p.id, p.code, p.category, p.name, p.description, p.risk_level,
                               p.audience, p.grant_policy, p.direct_grant_allowed,
                               p.display_order, p.enabled,
                               COALESCE(string_agg(d.code, ',' ORDER BY d.code), '') AS dependencies
                          FROM iam_permissions p
                          LEFT JOIN iam_permission_dependencies edge ON edge.permission_id = p.id
                          LEFT JOIN iam_permissions d ON d.id = edge.required_permission_id
                         GROUP BY p.id
                         ORDER BY p.display_order, p.code
                        """)
                .map((row, metadata) -> new IamAdminDtos.PermissionItem(
                        require(row, "id", UUID.class),
                        require(row, "code", String.class),
                        require(row, "category", String.class),
                        require(row, "name", String.class),
                        row.get("description", String.class),
                        PermissionRiskLevel.valueOf(require(row, "risk_level", String.class)),
                        PermissionAudience.valueOf(require(row, "audience", String.class)),
                        PermissionGrantPolicy.valueOf(require(row, "grant_policy", String.class)),
                        Boolean.TRUE.equals(row.get("direct_grant_allowed", Boolean.class)),
                        require(row, "display_order", Integer.class),
                        Boolean.TRUE.equals(row.get("enabled", Boolean.class)),
                        split(require(row, "dependencies", String.class))
                ))
                .all();
    }

    public Mono<Long> lockUserAndGetVersion(UUID userId) {
        return databaseClient.sql("SELECT version FROM iam_users WHERE id = :id FOR UPDATE")
                .bind("id", userId)
                .map((row, metadata) -> require(row, "version", Long.class))
                .one();
    }

    public Mono<IamAdminDtos.RoleSummary> lockRole(UUID roleId) {
        return databaseClient.sql("""
                        SELECT r.id, r.code, r.name, r.description, r.is_system, r.is_default,
                               r.is_editable, r.is_archived, r.security_version, r.version,
                               (SELECT count(*) FROM iam_user_roles ur WHERE ur.role_id = r.id) AS user_count,
                               COALESCE((SELECT string_agg(p.code, ',' ORDER BY p.code)
                                   FROM iam_role_permissions rp
                                   JOIN iam_permissions p ON p.id = rp.permission_id
                                  WHERE rp.role_id = r.id), '') AS permission_codes
                          FROM iam_roles r
                         WHERE r.id = :roleId
                         FOR UPDATE
                        """)
                .bind("roleId", roleId)
                .map((row, metadata) -> mapRoleSummary(row))
                .one();
    }

    public Mono<Void> updateUserProfile(
            UUID userId,
            long expectedVersion,
            String displayName,
            String email,
            String normalizedEmail,
            String status,
            UUID actorId
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        UPDATE iam_users
                           SET display_name = :displayName,
                               email = :email,
                               normalized_email = :normalizedEmail,
                               status = :status,
                               updated_by = :actorId
                         WHERE id = :userId AND version = :expectedVersion
                        """)
                .bind("userId", userId)
                .bind("expectedVersion", expectedVersion)
                .bind("displayName", displayName)
                .bind("status", status)
                .bind("actorId", actorId);
        spec = bindNullable(spec, "email", email, String.class);
        spec = bindNullable(spec, "normalizedEmail", normalizedEmail, String.class);
        return exactlyOne(spec, "IAM_VERSION_CONFLICT");
    }

    public Mono<Void> tombstoneUser(UUID userId, long expectedVersion, UUID actorId) {
        String tombstoneUsername = "deleted-" + userId;
        return exactlyOne(databaseClient.sql("""
                        UPDATE iam_users
                           SET username = :username,
                               normalized_username = :username,
                               email = NULL,
                               normalized_email = NULL,
                               display_name = 'Удалённый пользователь',
                               status = 'DISABLED',
                               interactive_login_allowed = FALSE,
                               must_change_password = FALSE,
                               temporary_credential_expires_at = NULL,
                               temporary_credential_used_at = NULL,
                               updated_by = :actorId
                         WHERE id = :userId
                           AND version = :expectedVersion
                           AND account_type = 'HUMAN'
                           AND NOT (
                               status = 'DISABLED'
                               AND NOT interactive_login_allowed
                               AND normalized_username = :username
                           )
                        """)
                .bind("userId", userId)
                .bind("expectedVersion", expectedVersion)
                .bind("username", tombstoneUsername)
                .bind("actorId", actorId), "IAM_VERSION_CONFLICT");
    }

    public Mono<Void> replaceUserRoles(UUID userId, Set<UUID> roleIds, UUID actorId, String reason) {
        if (roleIds.isEmpty()) {
            return databaseClient.sql("DELETE FROM iam_user_roles WHERE user_id = :userId")
                    .bind("userId", userId)
                    .then();
        }
        String placeholders = placeholders("role", roleIds.size());
        DatabaseClient.GenericExecuteSpec delete = databaseClient.sql("""
                        DELETE FROM iam_user_roles
                         WHERE user_id = :userId
                           AND role_id NOT IN (""" + placeholders + ")")
                .bind("userId", userId);
        delete = bindUuids(delete, "role", roleIds);
        Mono<Void> inserts = Flux.fromIterable(roleIds)
                .concatMap(roleId -> {
                    DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                                    INSERT INTO iam_user_roles (user_id, role_id, assigned_by, reason)
                                    VALUES (:userId, :roleId, :actorId, :reason)
                                    ON CONFLICT (user_id, role_id) DO NOTHING
                                    """)
                            .bind("userId", userId)
                            .bind("roleId", roleId)
                            .bind("actorId", actorId);
                    spec = bindNullable(spec, "reason", reason, String.class);
                    return spec.then();
                }).then();
        return delete.then().then(inserts);
    }

    public Mono<Void> replaceDirectPermissions(
            UUID userId,
            Set<String> permissionCodes,
            UUID actorId,
            String reason
    ) {
        Mono<Void> delete;
        if (permissionCodes.isEmpty()) {
            delete = databaseClient.sql("DELETE FROM iam_user_permissions WHERE user_id = :userId")
                    .bind("userId", userId).then();
        } else {
            String placeholders = placeholders("permission", permissionCodes.size());
            DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                            DELETE FROM iam_user_permissions up
                             USING iam_permissions p
                             WHERE up.user_id = :userId
                               AND p.id = up.permission_id
                               AND p.code NOT IN (""" + placeholders + ")")
                    .bind("userId", userId);
            spec = bindStrings(spec, "permission", permissionCodes);
            delete = spec.then();
        }
        Mono<Void> inserts = Flux.fromIterable(permissionCodes)
                .concatMap(code -> {
                    DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                                    INSERT INTO iam_user_permissions (
                                        user_id, permission_id, assigned_by, reason
                                    )
                                    SELECT :userId, id, :actorId, :reason
                                      FROM iam_permissions
                                     WHERE code = :code
                                    ON CONFLICT (user_id, permission_id) DO NOTHING
                                    """)
                            .bind("userId", userId)
                            .bind("actorId", actorId)
                            .bind("code", code);
                    spec = bindNullable(spec, "reason", reason, String.class);
                    return spec.then();
                }).then();
        return delete.then(inserts);
    }

    public Mono<Set<String>> findRoleCodes(Set<UUID> roleIds) {
        if (roleIds.isEmpty()) {
            return Mono.just(Set.of());
        }
        String placeholders = placeholders("role", roleIds.size());
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(
                "SELECT code FROM iam_roles WHERE NOT is_archived AND id IN (" + placeholders + ")"
        );
        spec = bindUuids(spec, "role", roleIds);
        return spec.map((row, metadata) -> require(row, "code", String.class))
                .all().collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    public Mono<Void> replaceRolePermissions(
            UUID roleId,
            Set<String> permissionCodes,
            UUID actorId,
            String reason
    ) {
        Set<String> retained = new LinkedHashSet<>(permissionCodes);
        retained.add("PLATFORM_USE");
        String placeholders = placeholders("permission", retained.size());
        DatabaseClient.GenericExecuteSpec delete = databaseClient.sql("""
                        DELETE FROM iam_role_permissions rp
                         USING iam_permissions p
                         WHERE rp.role_id = :roleId
                           AND p.id = rp.permission_id
                           AND p.code NOT IN (""" + placeholders + ")")
                .bind("roleId", roleId);
        delete = bindStrings(delete, "permission", retained);
        Mono<Void> inserts = Flux.fromIterable(permissionCodes)
                .concatMap(code -> {
                    DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                                    INSERT INTO iam_role_permissions (role_id, permission_id, assigned_by, reason)
                                    SELECT :roleId, id, :actorId, :reason
                                      FROM iam_permissions WHERE code = :code
                                    ON CONFLICT (role_id, permission_id) DO NOTHING
                                    """)
                            .bind("roleId", roleId)
                            .bind("actorId", actorId)
                            .bind("code", code);
                    spec = bindNullable(spec, "reason", reason, String.class);
                    return spec.then();
                }).then();
        return delete.then().then(inserts);
    }

    public Mono<Boolean> resetTemporaryPassword(
            UUID userId,
            String passwordHash,
            Instant expiresAt,
            UUID actorId
    ) {
        return databaseClient.sql("""
                        UPDATE iam_users
                           SET password_hash = :passwordHash,
                               must_change_password = TRUE,
                               temporary_credential_expires_at = :expiresAt,
                               temporary_credential_used_at = NULL,
                               credential_changed_at = now(),
                               updated_by = :actorId
                         WHERE id = :userId
                           AND account_type = 'HUMAN'
                           AND identity_source = 'LOCAL'
                        """)
                .bind("userId", userId)
                .bind("passwordHash", passwordHash)
                .bind("expiresAt", expiresAt.atOffset(ZoneOffset.UTC))
                .bind("actorId", actorId)
                .fetch().rowsUpdated().map(updated -> updated == 1);
    }

    private String userWhere(UserQuery query) {
        StringBuilder where = new StringBuilder("""
                 WHERE u.account_type = 'HUMAN'
                   AND NOT (
                       u.status = 'DISABLED'
                       AND NOT u.interactive_login_allowed
                       AND u.normalized_username = 'deleted-' || u.id::text
                   )
                """);
        if (hasText(query.search())) {
            where.append(" AND (u.normalized_username LIKE :search OR lower(u.display_name) LIKE :search "
                    + "OR u.normalized_email LIKE :search) ");
        }
        if (hasText(query.status())) {
            where.append(" AND u.status = :status ");
        }
        if (hasText(query.role())) {
            where.append(" AND EXISTS (SELECT 1 FROM iam_user_roles fur "
                    + "JOIN iam_roles fr ON fr.id = fur.role_id "
                    + "WHERE fur.user_id = u.id AND fr.code = :role AND NOT fr.is_archived) ");
        }
        return where.toString();
    }

    private DatabaseClient.GenericExecuteSpec bindUserQuery(
            DatabaseClient.GenericExecuteSpec spec,
            UserQuery query
    ) {
        if (hasText(query.search())) {
            spec = spec.bind("search", "%" + query.search().trim().toLowerCase(Locale.ROOT) + "%");
        }
        if (hasText(query.status())) {
            spec = spec.bind("status", query.status().trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(query.role())) {
            spec = spec.bind("role", query.role().trim().toUpperCase(Locale.ROOT));
        }
        return spec;
    }

    private IamAdminDtos.UserSummary mapUserSummary(Row row) {
        return new IamAdminDtos.UserSummary(
                require(row, "id", UUID.class), require(row, "username", String.class),
                require(row, "display_name", String.class), row.get("email", String.class),
                require(row, "status", String.class),
                Boolean.TRUE.equals(row.get("must_change_password", Boolean.class)),
                List.copyOf(split(require(row, "role_codes", String.class))),
                require(row, "direct_permission_count", Long.class),
                require(row, "effective_permission_count", Long.class),
                instant(row.get("last_login_at", OffsetDateTime.class)),
                instant(row.get("last_activity_at", OffsetDateTime.class)),
                require(row, "version", Long.class)
        );
    }

    private IamAdminDtos.RoleSummary mapRoleSummary(Row row) {
        return new IamAdminDtos.RoleSummary(
                require(row, "id", UUID.class), require(row, "code", String.class),
                require(row, "name", String.class), row.get("description", String.class),
                Boolean.TRUE.equals(row.get("is_system", Boolean.class)),
                Boolean.TRUE.equals(row.get("is_default", Boolean.class)),
                Boolean.TRUE.equals(row.get("is_editable", Boolean.class)),
                Boolean.TRUE.equals(row.get("is_archived", Boolean.class)),
                split(require(row, "permission_codes", String.class)),
                require(row, "user_count", Long.class),
                require(row, "security_version", Long.class), require(row, "version", Long.class)
        );
    }

    private IamAdminDtos.ProjectMembership mapProjectMembership(Row row) {
        return new IamAdminDtos.ProjectMembership(
                require(row, "id", UUID.class),
                require(row, "project_id", UUID.class),
                require(row, "user_id", UUID.class),
                require(row, "username", String.class),
                require(row, "display_name", String.class),
                require(row, "granted_by", UUID.class),
                require(row, "grant_reason", String.class),
                instant(require(row, "granted_at", OffsetDateTime.class)),
                instant(row.get("revoked_at", OffsetDateTime.class)),
                row.get("revoked_by", UUID.class),
                row.get("revocation_reason", String.class),
                require(row, "revision", Long.class)
        );
    }

    private Mono<Void> exactlyOne(DatabaseClient.GenericExecuteSpec spec, String errorCode) {
        return spec.fetch().rowsUpdated()
                .filter(updated -> updated == 1)
                .switchIfEmpty(Mono.error(() -> new IamRepositoryConflictException(errorCode)))
                .then();
    }

    private String placeholders(String prefix, int count) {
        if (count <= 0) {
            throw new IllegalArgumentException("At least one value is required");
        }
        return java.util.stream.IntStream.range(0, count)
                .mapToObj(index -> ":" + prefix + index)
                .collect(java.util.stream.Collectors.joining(","));
    }

    private DatabaseClient.GenericExecuteSpec bindUuids(
            DatabaseClient.GenericExecuteSpec spec,
            String prefix,
            Set<UUID> values
    ) {
        int index = 0;
        for (UUID value : values) {
            spec = spec.bind(prefix + index++, value);
        }
        return spec;
    }

    private DatabaseClient.GenericExecuteSpec bindStrings(
            DatabaseClient.GenericExecuteSpec spec,
            String prefix,
            Set<String> values
    ) {
        int index = 0;
        for (String value : values) {
            spec = spec.bind(prefix + index++, value);
        }
        return spec;
    }

    private static Set<String> split(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(value.split(","))
                .map(String::trim).filter(item -> !item.isBlank())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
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

    public record UserQuery(
            String search,
            String status,
            String role,
            int page,
            int size,
            String sort,
            String direction
    ) {
    }

    public static final class IamRepositoryConflictException extends RuntimeException {
        private final String code;

        public IamRepositoryConflictException(String code) {
            super(code);
            this.code = code;
        }

        public String code() { return code; }
    }
}
