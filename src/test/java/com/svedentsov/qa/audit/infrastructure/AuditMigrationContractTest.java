package com.svedentsov.qa.audit.infrastructure;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AuditMigrationContractTest {

    @Test
    void canonicalFoundationIsAppendOnlyIdempotentAndPrivacyBounded() throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/V416__Create_canonical_audit_foundation.sql"
        ));

        assertThat(migration)
                .contains("CREATE TABLE audit_events")
                .contains("uq_audit_events_source_identity")
                .contains("CREATE TRIGGER trg_audit_events_append_only")
                .contains("audit_jsonb_contains_forbidden_key")
                .contains("ck_audit_canonical_hash_matches")
                .contains("CREATE TABLE audit_event_outbox")
                .contains("REVOKE UPDATE, DELETE, TRUNCATE ON TABLE audit_events FROM qa_runtime")
                .doesNotContain("REFERENCES iam_users", "ON DELETE CASCADE");
    }

    @Test
    void auditPermissionsAreSeededByAForwardMigration() throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/V417__Seed_audit_permission_catalog.sql"
        ));

        assertThat(migration)
                .contains("'AUDIT_VIEW'")
                .contains("'AUDIT_VIEW_SENSITIVE'")
                .contains("'AUDIT_EXPORT'")
                .contains("'AUDIT_ADMIN'")
                .contains("('AUDIT_ADMIN', 'AUDIT_EXPORT')")
                .contains("catalog_version = GREATEST(catalog_version, 2)");
    }

    @Test
    void exportCleanupLedgerIsBoundedCrashSafeAndBlocksPrematureMetadataPurge() throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/V420__Make_audit_export_trail_and_cleanup_crash_safe.sql"
        ));

        assertThat(migration)
                .contains("artifact_cleanup_pending BOOLEAN NOT NULL DEFAULT FALSE")
                .contains("ix_audit_export_artifact_cleanup")
                .contains("Terminal Audit export transition must schedule artifact cleanup")
                .doesNotContain("download_token_hash = NULL", "scope_snapshot = NULL");

        String repository = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/audit/export/PostgresAuditExportJobRepository.java"
        ));
        assertThat(repository)
                .contains("LIMIT :limit")
                .contains("AND artifact_cleanup_pending = FALSE");
    }

    @Test
    void flywayHeadSeparatesDurableChildRunAndExecutionCoordinates() throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V421__Separate_durable_delegation_child_run_coordinates.sql"
        ));

        assertThat(migration)
                .contains("chk_agent_async_delegations_child_run_coordinates")
                .contains("command_schema_version < 3")
                .contains("(command_json ->> 'childRunId')::UUID <> child_execution_id")
                .contains("(command_json ->> 'childRunId')::UUID <> parent_run_id")
                .contains("(NEW.result_json ->> 'childRunId')::UUID = NEW.child_run_id")
                .contains("durable delegation tables are missing after recorded V305");
    }

    @Test
    void flywayHeadIndexesEveryAuditRelatedCoordinate() throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/V422__Index_audit_related_coordinates.sql"
        ));

        assertThat(migration)
                .contains("CREATE INDEX ix_audit_events_tool_call")
                .contains("ON audit_events (tool_call_id, occurred_at DESC, event_id DESC)")
                .contains("CREATE INDEX ix_audit_events_parent_run")
                .contains("ON audit_events (parent_run_id, occurred_at DESC, event_id DESC)");
    }

    @Test
    void runtimeCompletenessLedgerUsesIndependentSourcesAndRegistrationTime() throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/V423__Create_audit_runtime_completeness_ledger.sql"
        ));
        String tableDefinition = migration.substring(
                migration.indexOf("CREATE TABLE audit_source_expectations"),
                migration.indexOf("\n);", migration.indexOf("CREATE TABLE audit_source_expectations"))
        );

        assertThat(migration)
                .contains("registered_at        TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()")
                .contains("ON audit_source_expectations (registered_at, producer_id)")
                .contains("AFTER INSERT ON iam_security_audit_events")
                .contains("AFTER INSERT ON schedule_audit_events")
                .contains("AFTER INSERT ON audit_retention_purge_runs")
                .contains("ELSE 'system.scheduler.job_failed'")
                .contains("IF NEW.id IS DISTINCT FROM OLD.id")
                .contains("BEFORE UPDATE OF id, action, created_at ON schedule_audit_events")
                .contains("CREATE TRIGGER trg_audit_source_expectations_append_only")
                .contains("REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON TABLE audit_source_expectations")
                .contains("Historical source rows are intentionally not backfilled")
                .doesNotContain("AFTER INSERT ON audit_events", "AFTER INSERT ON audit_event_outbox");
        assertThat(tableDefinition)
                .doesNotContain("actor_id", "target_id", "payload", "metadata", "summary");
    }

    @Test
    void exportRuntimeExpectationsFollowOnlyDurableProductionTransitions() throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V424__Register_audit_export_runtime_expectations.sql"
        ));

        assertThat(migration)
                .contains("'audit-export-service'")
                .contains("'audit-export', 'export_job', NEW.job_id::TEXT, 0")
                .contains("OLD.status = 'PROCESSING' AND NEW.status = 'COMPLETED'")
                .contains("'audit.export.completed', NEW.completed_at")
                .contains("OLD.status = 'PROCESSING' AND NEW.status = 'FAILED'")
                .contains("'audit.export.failed', NEW.updated_at")
                .contains("OLD.status = 'COMPLETED' AND NEW.status = 'DOWNLOADED'")
                .contains("'audit.export.downloaded', NEW.updated_at")
                .contains("AFTER INSERT ON audit_export_jobs")
                .contains("AFTER UPDATE OF status ON audit_export_jobs")
                .contains("WHEN (OLD.status IS DISTINCT FROM NEW.status)")
                .contains("Existing rows are intentionally not backfilled")
                .doesNotContain(
                        "AFTER INSERT ON audit_events",
                        "AFTER INSERT ON audit_event_outbox",
                        "OLD.status = 'PENDING' AND NEW.status = 'PROCESSING'",
                        "audit.export.cancelled",
                        "audit.export.expired"
                );
    }

    @Test
    void agentRuntimeExpectationsUseIndependentDurableSourcesAndCloseInsertOrderingRace()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V425__Register_agent_runtime_expectations.sql"
        ));
        String projectionRepository = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/audit/infrastructure/"
                        + "AgentRuntimeAuditProjectionRepository.java"
        ));

        assertThat(migration)
                .contains("'agent-runtime-projection'")
                .contains("'agent-runtime', 'agent_runtime_native_events'")
                .contains("'agentops', 'agentops_audit_events'")
                .contains("'legacy-agent-history', 'agent_execution_history'")
                .contains("AFTER INSERT ON agent_runtime_native_events")
                .contains("AFTER INSERT ON agentops_audit_events")
                .contains("AFTER INSERT ON agent_execution_history")
                .contains("AFTER UPDATE OF status, completed_at, started_at, created_at")
                .contains("DEFERRABLE INITIALLY DEFERRED")
                .contains("AFTER INSERT OR UPDATE OF")
                .contains("audit_register_agent_delegation_expectations")
                .contains("conflicting.child_run_id IS DISTINCT FROM durable.child_run_id")
                .contains("candidate.delegation_status IN")
                .contains("'agent.delegation.started'")
                .contains("'agent.delegation.completed'")
                .contains("'agent.delegation.failed'")
                .contains("'agent.approval.requested'")
                .contains("'agent.side_effect.completed'")
                .contains("'agent.side_effect.failed'")
                .contains("Historical rows are intentionally not backfilled")
                .doesNotContain("AFTER INSERT ON audit_events", "AFTER INSERT ON audit_event_outbox");
        assertThat(projectionRepository)
                .contains("decision.decision_type NOT IN ('CALL_AGENT', 'DELEGATE_TASK')")
                .contains("OR delegation.status IN (")
                .contains("'SUCCEEDED', 'FAILED', 'CANCELLED', 'REJECTED'");
    }

    @Test
    void remainingRuntimeReceiptsArePrivacyMinimalAppendOnlyAndCatalogClosed()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V426__Register_remaining_runtime_source_receipts.sql"
        ));
        String tableDefinition = migration.substring(
                migration.indexOf("CREATE TABLE audit_runtime_source_receipts"),
                migration.indexOf(");", migration.indexOf(
                        "CREATE TABLE audit_runtime_source_receipts"
                ))
        );
        String authBoundary = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/shared/security/auth/AuthController.java"
        ));
        String authorizationBoundary = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/iam/security/PermissionDecisionService.java"
        ));
        String settingsBoundary = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/shared/config/SystemSettingsService.java"
        ));
        String integrationBoundary = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/integrations/service/IntegrationService.java"
        ));
        String deliveryBoundary = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/integrations/scheduler/IntegrationSyncScheduler.java"
        ));
        String sensitiveBoundary = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/audit/application/AuditSensitiveViewService.java"
        ));

        assertThat(migration)
                .contains("CREATE TABLE audit_runtime_source_receipts")
                .contains("CREATE TRIGGER trg_audit_runtime_source_receipts_append_only")
                .contains("CREATE TRIGGER trg_audit_runtime_source_receipts_reject_truncate")
                .contains("AFTER INSERT ON audit_runtime_source_receipts")
                .contains("audit_register_source_expectation")
                .contains("'authentication-boundary'")
                .contains("'authorization-boundary'")
                .contains("'system-settings-boundary'")
                .contains("'integration-boundary'")
                .contains("'audit-sensitive-view-boundary'")
                .contains("'auth.login.succeeded'")
                .contains("'auth.login.failed'")
                .contains("'auth.login.throttled'")
                .contains("'auth.reauthentication.succeeded'")
                .contains("'auth.logout.completed'")
                .contains("'authorization.request.denied'")
                .contains("'system.settings.updated'")
                .contains("'integration.configuration.updated'")
                .contains("'integration.delivery.completed'")
                .contains("'integration.delivery.failed'")
                .contains("'audit.event.sensitive_viewed'")
                .contains("Historical operations are not backfilled")
                .doesNotContain("AFTER INSERT ON audit_events", "AFTER INSERT ON audit_event_outbox");
        assertThat(tableDefinition).doesNotContain(
                "actor", "target", "payload", "metadata", "username", "remote_address",
                "setting_value", "integration_type"
        );
        assertThat(authBoundary)
                .contains("runtimeReceipt(\"auth.login.succeeded\"")
                .contains(".then(canonicalAudit.loginSucceeded");
        assertThat(authorizationBoundary)
                .contains("runtimeReceipts.register(receipt)")
                .contains(".then(deniedAudit.authorizationDenied");
        assertThat(settingsBoundary)
                .contains("settingsReceipt(mutationId, occurredAt)")
                .contains(".then(canonicalAuditProducer.settingUpdated");
        assertThat(integrationBoundary)
                .contains("runtimeReceipts.register(new AuditRuntimeSourceReceipt")
                .contains(".then(canonicalAuditProducer.configurationUpdated");
        assertThat(deliveryBoundary)
                .contains("deliveryReceipt(attemptId, occurredAt")
                .contains(".then(canonicalAuditProducer.deliveryCompleted")
                .contains(".then(canonicalAuditProducer.deliveryFailed");
        assertThat(sensitiveBoundary)
                .contains("runtimeReceipts.register(receipt)")
                .contains("writer.append(draft, context)");
    }

    @Test
    void pushQualityBoundaryExtendsClosedRuntimeShapesAndApprovedRetention()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V471__Register_push_quality_audit_boundary.sql"
        ));

        assertThat(migration)
                .contains("'pushquality-boundary'")
                .contains("source_system = 'pushquality'")
                .contains("source_record_type = 'push_evaluation_lifecycle_event'")
                .contains("source_record_type = 'push_export_lifecycle_event'")
                .contains("source_sequence = 0")
                .contains(":UPLOAD_COMPLETED$")
                .contains(":PREFLIGHT_COMPLETED$")
                .contains(":PREFLIGHT_FAILED$")
                .contains(":EVALUATION_STARTED$")
                .contains(":EXPORT_REQUESTED$")
                .contains(":EXPORT_COMPLETED$")
                .contains("ck_audit_source_expectation_producer")
                .contains("ck_audit_source_expectation_contract")
                .contains("ck_audit_runtime_receipt_producer")
                .contains("ck_audit_runtime_receipt_contract")
                .contains("'PUSH_QUALITY_AUDIT'")
                .contains("INTERVAL '365 days'")
                .contains("TRUE")
                .contains("'PCQG-E0-08_APPROVED'")
                .contains("ON CONFLICT (retention_class) DO UPDATE")
                .doesNotContain(
                        "artifact_sha", "artifact_bytes", "artifact_locator",
                        "download_token", "filename", "user_id", "title", "description"
                );
    }
}
