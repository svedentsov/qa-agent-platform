package com.svedentsov.qa.audit.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AuditRetentionMigrationContractTest {

    @Test
    void migrationAndRoleBootstrapExposeOnlyManifestBoundedRetention() throws Exception {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/V418__Harden_audit_retention_operations.sql"
        ), StandardCharsets.UTF_8).toLowerCase();
        String roleBootstrap = Files.readString(Path.of(
                "scripts/postgres/init/001-create-application-roles.sh"
        ), StandardCharsets.UTF_8).toLowerCase();
        String compose = Files.readString(Path.of("docker-compose.yml"), StandardCharsets.UTF_8)
                .toLowerCase();

        assertThat(migration).contains(
                "audit_retention_manifests",
                "audit_retention_manifest_items",
                "audit_retention_purge_runs",
                "audit_retention_prepare_manifest",
                "audit_retention_apply_manifest",
                "security definer",
                "session_user <> 'qa_audit_retention_operator'",
                "revoke delete, truncate on table audit_events from qa_audit_retention",
                "revoke all on table audit_retention_manifests, audit_retention_manifest_items",
                "revoke all on function audit_retention_prepare_manifest",
                "grant execute on function audit_retention_prepare_manifest",
                "app.audit_retention.manifest_id",
                "policy_version",
                "manifest_digest",
                "candidate_count",
                "dec-aud-07_unapproved_baseline",
                "('security_access', interval '365 days', false",
                "('control_plane', interval '365 days', false",
                "('user_activity', interval '180 days', false",
                "('agent_lifecycle', interval '90 days', false",
                "('system_operation', interval '90 days', false"
        );
        assertThat(roleBootstrap).contains(
                "app_db_audit_retention_password",
                "qa_audit_retention_operator login password",
                "nobypassrls"
        );
        assertThat(compose).contains("app_db_audit_retention_password");
        assertThat(migration).doesNotContain(
                "grant delete on table audit_events to qa_audit_retention_operator",
                "grant select on table audit_events to qa_audit_retention_operator"
        );
    }
}
