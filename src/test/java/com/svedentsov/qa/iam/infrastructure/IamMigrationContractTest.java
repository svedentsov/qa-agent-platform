package com.svedentsov.qa.iam.infrastructure;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class IamMigrationContractTest {

    private static final Pattern VERSIONED_MIGRATION = Pattern.compile("V(\\d+)__.+\\.sql");

    @Test
    void iamMigrationsUseReservedUniqueVersionsAndContainSecurityGuards() throws IOException {
        Path migrations = Path.of("src/main/resources/db/migration");
        List<Path> files;
        try (Stream<Path> stream = Files.list(migrations)) {
            files = stream.filter(Files::isRegularFile).toList();
        }

        Map<Integer, List<String>> byVersion = files.stream()
                .map(path -> path.getFileName().toString())
                .map(this::versioned)
                .filter(VersionedFile::versioned)
                .collect(Collectors.groupingBy(
                        VersionedFile::version,
                        Collectors.mapping(VersionedFile::name, Collectors.toList())
                ));

        assertThat(byVersion.entrySet())
                .filteredOn(entry -> entry.getValue().size() > 1)
                .as("Flyway version numbers must be unique")
                .isEmpty();
        assertThat(byVersion).containsKeys(411, 412, 413, 414, 415);
        assertThat(byVersion.keySet()).allMatch(version -> version > 0);

        String ddl = Files.readString(migrations.resolve("V411__Create_iam_schema.sql"));
        assertThat(ddl)
                .contains("CREATE TABLE iam_users")
                .contains("CREATE TABLE iam_roles")
                .contains("CREATE TABLE iam_permissions")
                .contains("CREATE TABLE iam_security_audit_events")
                .contains("trg_iam_audit_append_only")
                .contains("trg_iam_user_roles_guard_last_admin")
                .contains("trg_iam_users_require_active_role")
                .contains("trg_iam_user_roles_require_active_role")
                .contains("trg_iam_roles_guard_active_assignments")
                .contains("trg_iam_users_login_identifier_namespace")
                .contains("trg_iam_user_permissions_validate");

        String seed = Files.readString(migrations.resolve(
                "V412__Seed_iam_permission_catalog_and_system_roles.sql"
        ));
        assertThat(seed)
                .contains("'ADMIN'")
                .contains("'USER'")
                .contains("'PLATFORM_USE'")
                .doesNotContainIgnoringCase("password_hash");

        String privileges = Files.readString(migrations.resolve(
                "V413__Configure_runtime_database_privileges.sql"
        ));
        assertThat(privileges)
                .contains("qa_runtime")
                .contains("qa_audit_retention")
                .contains("REVOKE ALL ON TABLE flyway_schema_history")
                .contains("REVOKE UPDATE, DELETE, TRUNCATE ON TABLE iam_security_audit_events")
                .contains("current_user = 'qa_audit_retention'")
                .contains("agent_j6_local_encryption_keys");

        String queuedAuthorization = Files.readString(migrations.resolve(
                "V414__Persist_queued_task_authorization_snapshot.sql"
        ));
        assertThat(queuedAuthorization)
                .contains("actor_user_id")
                .contains("authorization_stamp")
                .contains("required_permission")
                .contains("resource_scope_type")
                .contains("authorization_captured_at")
                .contains("chk_async_tasks_authorization_snapshot_complete");

        String legacyMapping = Files.readString(migrations.resolve(
                "V415__Create_legacy_identity_mapping_registry.sql"
        ));
        assertThat(legacyMapping)
                .contains("CREATE TABLE iam_legacy_identity_mappings")
                .contains("normalized_legacy_identity")
                .contains("approved_by")
                .contains("REVOKE ALL ON TABLE iam_legacy_identity_mappings FROM qa_runtime");

        String projectMembership = Files.readString(migrations.resolve(
                "V751__Add_durable_project_memberships.sql"
        ));
        assertThat(projectMembership)
                .contains("CREATE TABLE project_memberships")
                .contains("CREATE UNIQUE INDEX uq_project_memberships_active")
                .contains("WHERE revoked_at IS NULL")
                .contains("trg_project_membership_target")
                .contains("trg_project_membership_guard")
                .contains("trg_project_membership_delete_guard")
                .contains("trg_project_membership_bump_security")
                .contains("iam_bump_project_membership_security_version()")
                .contains("PROJECT_MEMBERSHIP_GRANTED")
                .contains("access.project.membership_granted")
                .contains("PROJECT_MEMBERSHIP_REVOKED")
                .contains("access.project.membership_revoked")
                .contains("REVOKE ALL ON TABLE project_memberships FROM qa_runtime")
                .contains("GRANT SELECT, INSERT ON TABLE project_memberships TO qa_runtime")
                .contains("GRANT UPDATE (")
                .doesNotContain("GRANT UPDATE, DELETE");

        String projectPermissions = Files.readString(migrations.resolve(
                "V884__Seed_project_permissions_and_backfill_existing_roles.sql"
        ));
        String projectRoleBackfill = projectPermissions.substring(
                projectPermissions.indexOf("INSERT INTO iam_role_permissions")
        );
        assertThat(projectPermissions)
                .contains("'PROJECT_VIEW'", "'PROJECT_CREATE'", "'PROJECT_EDIT'",
                        "'PROJECT_ARCHIVE'", "'PROJECT_DELETE'")
                .contains("platform_use.code = 'PLATFORM_USE'");
        assertThat(projectRoleBackfill)
                .contains("JOIN iam_role_permissions platform_use_grant")
                .doesNotContain("role.code = 'USER'", "'PROJECT_DELETE'");

        String legacyReport = Files.readString(Path.of(
                "scripts/postgres/maintenance/report-legacy-identities.sql"
        ));
        String legacyApply = Files.readString(Path.of(
                "scripts/postgres/maintenance/apply-legacy-identity-backfill.sql"
        ));
        assertThat(legacyReport)
                .contains("iam_legacy_identity_backfill_report")
                .contains("EXPLICIT_MAPPING")
                .contains("AMBIGUOUS")
                .doesNotContain("DEFAULT_USER", "first-admin");
        assertThat(legacyApply)
                .contains("status <> 'RESOLVED'")
                .contains("legacy identity backfill blocked")
                .contains("resolved_user_id::text");

        String roleBootstrap = Files.readString(Path.of(
                "scripts/postgres/init/001-create-application-roles.sh"
        ));
        String retentionPurge = Files.readString(Path.of(
                "scripts/postgres/maintenance/purge-iam-audit.sql"
        ));
        assertThat(roleBootstrap)
                .contains("ALTER ROLE qa_audit_retention")
                .contains("NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS")
                .contains("GRANT qa_audit_retention TO qa_audit_retention_operator WITH INHERIT FALSE")
                .contains("GRANT qa_audit_retention TO qa_audit_retention_operator WITH SET TRUE")
                .contains("GRANT qa_audit_retention TO qa_audit_retention_operator WITH ADMIN FALSE")
                .contains("$retention_privilege_convergence$");
        assertThat(retentionPurge)
                .contains("\\set ON_ERROR_STOP on")
                .contains(":'retention_days'")
                .contains("~ '^[0-9]+$'")
                .contains("BETWEEN 1 AND 365")
                .contains("set_config(")
                .contains("'qa.iam_audit_retention_days'")
                .contains("RAISE EXCEPTION")
                .contains("USING ERRCODE = '22023'")
                .contains("pg_has_role(session_user, 'qa_audit_retention', 'SET')")
                .contains("has_table_privilege(")
                .contains("has_function_privilege(")
                .contains("SET LOCAL ROLE qa_audit_retention")
                .contains("current_setting('qa.iam_audit_retention_days')::integer")
                .doesNotContain("make_interval(days => :retention_days)");
        assertThat(retentionPurge.indexOf("retention_days_is_decimal"))
                .isLessThan(retentionPurge.indexOf("BEGIN;"));
        assertThat(retentionPurge.indexOf("retention_days_is_in_range"))
                .isLessThan(retentionPurge.indexOf("BEGIN;"));
    }

    private VersionedFile versioned(String name) {
        Matcher matcher = VERSIONED_MIGRATION.matcher(name);
        return matcher.matches()
                ? new VersionedFile(name, Integer.parseInt(matcher.group(1)), true)
                : new VersionedFile(name, -1, false);
    }

    private record VersionedFile(String name, int version, boolean versioned) {
    }
}
