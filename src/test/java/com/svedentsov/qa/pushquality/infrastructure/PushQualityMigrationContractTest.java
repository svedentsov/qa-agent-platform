package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V467__Create_push_quality_gate_schema.sql"
    );

    private static final List<String> CANONICAL_TABLES = List.of(
            "push_evaluation_profiles",
            "push_evaluation_runs",
            "push_content_revisions",
            "push_evaluation_rows",
            "push_row_evaluations",
            "push_row_evaluation_attempts",
            "push_semantic_stage_attempts",
            "push_evaluation_findings",
            "push_row_review_decisions",
            "push_row_review_projections",
            "push_evaluation_clusters",
            "push_row_metric_results",
            "push_dashboard_snapshots",
            "push_evaluation_state_events",
            "push_evaluation_jobs",
            "push_evaluation_exports",
            "push_evaluation_export_selections",
            "push_semantic_execution_approvals"
    );

    @Test
    void migrationCreatesCanonicalProjectScopedSchemaAndLineage() throws IOException {
        String ddl = Files.readString(MIGRATION);
        String approvals = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V468__Create_push_semantic_execution_approvals.sql"
        ));
        String warnVerdict = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V469__Allow_push_quality_warn_verdict.sql"
        ));
        String exportJobs = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V470__Harden_push_quality_export_jobs.sql"
        ));

        assertThat(CANONICAL_TABLES)
                .allSatisfy(table -> assertThat(ddl + approvals).contains("CREATE TABLE " + table));
        assertThat(ddl)
                .contains("REFERENCES test_case_projects(id) ON DELETE RESTRICT")
                .contains("uq_push_row_evaluations_revision")
                .contains("root_run_id")
                .contains("origin_row_id")
                .contains("parent_row_evaluation_id")
                .contains("initial_row_evaluation_id")
                .contains("latest_row_evaluation_id")
                .contains("contributes_to_batch_verdict")
                .contains("opaque_token_hash")
                .contains("metric_definition_version")
                .contains("idempotency_key_hash");
        assertThat(approvals)
                .contains("input_snapshot_json")
                .contains("PUSHQUALITY_SEMANTIC_EVALUATE")
                .contains("PUSHQUALITY_SEMANTIC_BATCH_READ")
                .contains("PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE")
                .doesNotContain("PUSHQUALITY_SEMANTIC_FINDINGS_WRITE");
        assertThat(warnVerdict)
                .contains("('PASS', 'WARN', 'REVIEW', 'BLOCK')")
                .contains("chk_push_evaluation_runs_verdict")
                .contains("chk_push_row_evaluations_verdict");
        assertThat(exportJobs)
                .contains("lease_token UUID")
                .contains("guard_terminal_push_evaluation_export")
                .contains("OLD.status IN ('COMPLETED', 'EXPIRED')")
                .contains("expired push evaluation export is immutable")
                .contains("to_jsonb(NEW) - ARRAY['status', 'updated_at']")
                .contains("manifest_metadata_json JSONB")
                .contains("artifact_bytes BIGINT")
                .contains("row_count INTEGER");
    }

    @Test
    void migrationProtectsLifecycleImmutableFactsAndRuntimePrivileges() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("chk_push_evaluation_runs_lifecycle")
                .contains("trg_push_evaluation_runs_snapshot_immutable")
                .contains("trg_push_row_evaluations_terminal_immutable")
                .contains("trg_push_content_revisions_immutable")
                .contains("trg_push_row_review_decisions_append_only")
                .contains("trg_push_evaluation_state_events_append_only")
                .contains("REVOKE ALL ON TABLE")
                .contains("FROM PUBLIC")
                .contains("qa_runtime")
                .contains("GRANT UPDATE (content_visibility)");
    }

    @Test
    void emptyGlobalEvaluatorDraftDeletionGrantsOnlyRequiredRuntimePrivilege()
            throws IOException {
        String deletion = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V725__Allow_empty_global_evaluator_draft_deletion.sql"
        ));

        assertThat(deletion)
                .contains("IF EXISTS (SELECT 1 FROM pg_roles "
                        + "WHERE rolname = 'qa_runtime')")
                .contains("GRANT DELETE ON TABLE "
                        + "push_evaluator_template_definitions")
                .contains("TO qa_runtime")
                .doesNotContain("GRANT DELETE ON TABLE "
                        + "push_evaluator_template_versions")
                .doesNotContain("GRANT TRUNCATE");
    }

    @Test
    void migrationDoesNotPersistRawRecipientOrPushContentOrModelReasoning() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("user_id_hmac")
                .contains("encrypted_artifact_locator")
                .contains("full model responses and chain-of-thought are prohibited");
        assertThat(Pattern.compile("(?im)^\\s*user_id\\s+").matcher(ddl).find()).isFalse();
        assertThat(Pattern.compile("(?im)^\\s*(title|body|raw_content|model_response|reasoning)\\s+")
                .matcher(ddl).find()).isFalse();
    }

    @Test
    void auditBoundaryMigrationUsesCanonicalPreflightAndEventSpecificPrivateCoordinates()
            throws IOException {
        String auditBoundary = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V471__Register_push_quality_audit_boundary.sql"
        ));

        assertThat(auditBoundary)
                .contains("WHEN 'PASSED' THEN 'READY'")
                .contains("WHEN 'FAILED' THEN 'NEEDS_MAPPING'")
                .contains("CHECK (preflight_status IN ('READY', 'NEEDS_MAPPING'))")
                .contains("'pushquality-boundary'")
                .contains("source_system = 'pushquality'")
                .contains("source_record_type = 'push_evaluation_lifecycle_event'")
                .contains("source_record_type = 'push_export_lifecycle_event'")
                .contains("source_sequence = 0")
                .contains("'pushquality.upload.completed'")
                .contains("'pushquality.preflight.completed'")
                .contains("'pushquality.preflight.failed'")
                .contains("'pushquality.evaluation.started'")
                .contains("'pushquality.export.requested'")
                .contains("'pushquality.export.completed'")
                .contains(":UPLOAD_COMPLETED$")
                .contains(":PREFLIGHT_COMPLETED$")
                .contains(":PREFLIGHT_FAILED$")
                .contains(":EVALUATION_STARTED$")
                .contains(":EXPORT_REQUESTED$")
                .contains(":EXPORT_COMPLETED$")
                .contains("'PUSH_QUALITY_AUDIT'")
                .contains("INTERVAL '365 days'")
                .contains("'PCQG-E0-08_APPROVED'")
                .contains("ON CONFLICT (retention_class) DO UPDATE")
                .contains("to_regclass('public.audit_source_expectations')")
                .contains("to_regclass('public.audit_runtime_source_receipts')")
                .contains("position('pushquality-boundary' IN current_definition) = 0");
    }

    @Test
    void runCommandMigrationEnforcesStrictLeasesAndAppendOnlyIdempotency()
            throws IOException {
        String commands = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V472__Harden_push_quality_run_commands.sql"
        ));

        assertThat(commands)
                .contains("CREATE TABLE push_evaluation_run_commands")
                .contains("status <> 'CLAIMED'")
                .contains("lease_owner IS NULL")
                .contains("lease_token IS NULL")
                .contains("lease_expires_at IS NULL")
                .contains("uq_push_evaluation_run_commands_idempotency")
                .contains("TECHNICAL_RETRY")
                .contains("previous_job_status = 'RETRY_WAIT'")
                .contains("result_job_status = 'QUEUED'")
                .contains("trg_push_evaluation_run_commands_append_only")
                .contains("GRANT SELECT, INSERT ON TABLE push_evaluation_run_commands")
                .doesNotContain("GRANT SELECT, INSERT, UPDATE")
                .doesNotContain("raw_idempotency_key");
    }

    @Test
    void retentionMigrationSeparatesDeadlinesAndCreatesFencedBoundedWork()
            throws IOException {
        String retention = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V473__Create_push_quality_retention_work.sql"
        ));

        assertThat(retention)
                .contains("retention_policy_version")
                .contains("'push-retention-v1'")
                .contains("draft_expires_at")
                .contains("source_expires_at")
                .contains("metadata_expires_at")
                .contains("ALTER COLUMN retention_deadline DROP NOT NULL")
                .contains("finalize_push_content_revision_retention")
                .contains("trg_push_content_revision_retention_finalized")
                .contains("SECURITY DEFINER")
                .contains("COALESCE(source_run.root_run_id, source_run.id)")
                .contains("CREATE SEQUENCE push_retention_sync_ticket_seq")
                .contains(
                        "REVOKE ALL ON SEQUENCE "
                                + "push_retention_sync_ticket_seq FROM PUBLIC"
                )
                .contains("CREATE TABLE push_retention_work")
                .contains("'DRAFT_SOURCE', 'TERMINAL_SOURCE', 'EXPORT_ARTIFACT'")
                .contains("'RUN_METADATA', 'EXPORT_METADATA'")
                .contains("uq_push_retention_work_resource")
                .contains("idx_push_retention_work_claim")
                .contains("completion_token")
                .contains("lease_expires_at")
                .contains("REVOKE ALL ON TABLE push_retention_work FROM PUBLIC")
                .doesNotContain("raw_content")
                .doesNotContain("user_id ");
    }

    @Test
    void retentionFinalizationHasIndexesForBothBoundedLookupDirections()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V480__Bound_push_content_retention_finalization.sql"
        )).replace("\r\n", "\n").replace('\r', '\n');

        assertThat(migration)
                .contains("idx_push_row_eval_retention_source_revision")
                .contains(
                        "project_id,\n"
                                + "        source_run_id,\n"
                                + "        content_revision_id"
                )
                .contains("idx_push_row_eval_retention_revision_root")
                .contains(
                        "project_id,\n"
                                + "        content_revision_id,\n"
                                + "        root_run_id"
                )
                .contains("idx_push_rows_retention_run_content")
                .contains(
                        "project_id,\n"
                                + "        run_id,\n"
                                + "        origin_row_id,\n"
                                + "        content_hash"
                )
                .contains("idx_push_rows_retention_content_run")
                .doesNotContain("user_id")
                .doesNotContain("title")
                .doesNotContain("description");
    }

    @Test
    void retentionFinalizationIsSetBasedAndKeepsRuntimeFailClosed()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V481__Set_based_push_content_retention_finalization.sql"
        ));

        assertThat(migration)
                .contains("CREATE OR REPLACE FUNCTION "
                        + "finalize_push_content_revision_retention()")
                .contains("target_revision_ids AS MATERIALIZED")
                .contains("linked_root_deadlines AS")
                .contains("MIN(linked.source_expires_at)")
                .contains("current_user = pg_get_userbyid")
                .contains("relation.oid = TG_RELID")
                .contains("NEW.retention_deadline = "
                        + "resolve_push_content_revision_retention")
                .contains("canonical content retention deadline cannot be extended")
                .contains("SECURITY DEFINER")
                .contains("REVOKE ALL ON FUNCTION "
                        + "finalize_push_content_revision_retention()")
                .doesNotContain("user_id")
                .doesNotContain("title TEXT")
                .doesNotContain("description TEXT");
    }

    @Test
    void initialRetentionFinalizationUsesTheBoundedIndexedPath()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V538__Bound_initial_push_content_retention_finalization.sql"
        ));

        assertThat(migration)
                .contains("CREATE OR REPLACE FUNCTION "
                        + "finalize_push_content_revision_retention()")
                .contains("IF OLD.source_expires_at IS NULL THEN")
                .contains("FROM push_row_evaluations evaluation")
                .contains("evaluation.source_run_id = NEW.id")
                .contains("FROM push_evaluation_rows evaluation_row")
                .contains("NEW.source_expires_at < revision.retention_deadline")
                .contains("canonical content retention deadline cannot be extended")
                .contains("SECURITY DEFINER")
                .contains("REVOKE ALL ON FUNCTION "
                        + "finalize_push_content_revision_retention()")
                .doesNotContain("user_id")
                .doesNotContain("title TEXT")
                .doesNotContain("description TEXT");
    }

    @Test
    void activeLegacyContentDeadlinesAreBackfilledOutsideTheWorker()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V539__Backfill_active_push_content_retention_deadlines.sql"
        ));

        assertThat(migration)
                .contains("active_revision_deadlines AS MATERIALIZED")
                .contains("FROM push_row_evaluations evaluation")
                .contains("run.id = evaluation.source_run_id")
                .contains("'VALIDATING', 'EVALUATING', 'AGGREGATING'")
                .contains("run.uploaded_at + interval '7 days'")
                .contains("revision.retention_deadline IS NULL")
                .doesNotContain("user_id")
                .doesNotContain("title TEXT")
                .doesNotContain("description TEXT");
    }

    @Test
    void activeLegacyClusteringDeadlinesAreBackfilledBeforeWorkerRecovery()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V540__Backfill_active_push_clustering_retention_deadlines.sql"
        ));

        assertThat(migration)
                .contains("CREATE OR REPLACE FUNCTION "
                        + "guard_push_semantic_clustering_run_mutation()")
                .contains("CREATE OR REPLACE FUNCTION "
                        + "guard_push_semantic_source_derived_mutation()")
                .contains("UPDATE push_evaluation_runs run")
                .contains("run.uploaded_at + interval '7 days'")
                .contains("UPDATE push_semantic_clustering_runs receipt")
                .contains("receipt.retention_deadline IS NULL")
                .contains("UPDATE push_semantic_content_embeddings embedding")
                .contains("embedding.retention_deadline IS NULL")
                .contains("'VALIDATING', 'EVALUATING', 'AGGREGATING'")
                .doesNotContain("user_id")
                .doesNotContain("title TEXT")
                .doesNotContain("description TEXT");
    }

    @Test
    void pushQualityRetentionHelperExtendsTheGlobalSecurityDefinerAllowlist()
            throws IOException {
        String bootstrap = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V478_1__Bootstrap_security_definer_reconciler_for_modular_install.sql"
        ));
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V479__Reconcile_push_quality_security_definer_privileges.sql"
        ));

        assertThat(bootstrap)
                .contains(
                        "IF to_regprocedure(",
                        "SECURITY INVOKER",
                        "REVOKE ALL ON FUNCTION",
                        "FROM PUBLIC"
                )
                .doesNotContain("SECURITY DEFINER");
        assertThat(migration)
                .contains(
                        "ALTER FUNCTION reconcile_application_security_definer_privileges()",
                        "reconcile_application_security_definer_privileges_v464",
                        "public.resolve_push_content_revision_retention(uuid,uuid)",
                        "REVOKE ALL ON FUNCTION",
                        "FROM PUBLIC",
                        "GRANT EXECUTE ON FUNCTION"
                )
                .doesNotContain(
                        "GRANT EXECUTE ON ALL FUNCTIONS",
                        "ALTER DEFAULT PRIVILEGES"
                );
    }

    @Test
    void orphanScanMigrationPersistsOneFencedOpaqueContinuation()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V474__Create_push_quality_orphan_scan_cursor.sql"
        ));

        assertThat(migration)
                .contains("CREATE TABLE push_retention_orphan_scan")
                .contains("scan_key VARCHAR(80) PRIMARY KEY")
                .contains("cursor_key VARCHAR(112)")
                .contains("lease_token UUID")
                .contains("lease_expires_at TIMESTAMPTZ")
                .contains("push-filesystem-orphans-v1")
                .contains(
                        "REVOKE ALL ON TABLE push_retention_orphan_scan "
                                + "FROM PUBLIC"
                )
                .doesNotContain("artifact_path")
                .doesNotContain("raw_content");
    }

    @Test
    void rowReviewMigrationUsesApprovedActionsAndRebuildableProjection()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V475__Complete_push_row_review_model.sql"
        ));

        assertThat(migration)
                .contains("'ACCEPT_FINDING', 'DISMISS_FINDING'")
                .contains("'APPROVE_ROW', 'BLOCK_ROW'")
                .contains("manual_draft_hash VARCHAR(64)")
                .contains("INSERT INTO push_row_review_projections")
                .contains("ON CONFLICT (row_evaluation_id) DO NOTHING")
                .contains("idx_push_row_review_decisions_finding")
                .doesNotContain("user_id ")
                .doesNotContain("raw_content")
                .doesNotContain("title TEXT")
                .doesNotContain("body TEXT");
    }

    @Test
    void metricSnapshotMigrationAddsIndexedBoundedImmutableReadModel()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V476__Create_push_metric_snapshot_read_model.sql"
        ));

        assertThat(migration)
                .contains("last_accessed_at")
                .contains("protect_push_dashboard_snapshot")
                .contains("push dashboard snapshot facts are immutable")
                .contains("push_dashboard_snapshot_tokens")
                .contains(
                        "active push dashboard snapshot token cannot be deleted"
                )
                .contains("idx_push_dashboard_snapshots_bounded_cache")
                .contains("idx_push_evaluation_rows_metric_facets")
                .contains("idx_push_row_review_decisions_cutoff")
                .contains("idx_push_row_metric_results_numeric")
                .contains("idx_push_row_metric_results_text")
                .contains("idx_push_row_metric_results_boolean")
                .doesNotContain("user_id ")
                .doesNotContain("raw_content")
                .doesNotContain("title TEXT")
                .doesNotContain("description TEXT");
    }

    @Test
    void remediationMigrationEnforcesApprovedStructuredContract()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V477__Harden_push_remediation_contract.sql"
        ));

        assertThat(migration)
                .contains("push-remediation-v1")
                .contains("chk_push_evaluation_findings_remediation_contract")
                .contains("'AVAILABLE'")
                .contains("'NEEDS_CONTEXT'")
                .contains("'NOT_AVAILABLE'")
                .contains("'NOT_APPLICABLE'")
                .contains("'REFERENCE_SOURCE_MISSING'")
                .contains("'CONFLICTING_REMEDIATIONS'")
                .contains("\"DO_NOT_AUTO_APPLY\"")
                .contains("'SHORTEN_TO_PROVIDER_LIMIT'")
                .contains("'FIX_LANGUAGE_OR_GRAMMAR'")
                .contains("trg_push_evaluation_findings_append_only")
                .contains("chk_push_row_evaluations_remediation_plan")
                .contains("generatedRewriteAvailable")
                .contains("orderedFindingIds")
                .contains("trg_push_row_evaluations_terminal_immutable")
                .doesNotContain("generated_title")
                .doesNotContain("generated_body")
                .doesNotContain("auto_apply");
    }

    @Test
    void privateSemanticBatchMigrationSeparatesAgentResultsFromFindings()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V478__Create_private_push_semantic_batches.sql"
        ));

        assertThat(migration)
                .contains("CREATE TABLE push_semantic_batches")
                .contains("CREATE TABLE push_semantic_stage_results")
                .contains("CREATE TABLE push_semantic_finding_lineage")
                .contains("expected_references_json")
                .contains("artifact_plaintext_sha256")
                .contains("trg_push_semantic_stage_results_append_only")
                .contains("trg_push_semantic_finding_lineage_append_only")
                .contains("Backend reducer provenance")
                .doesNotContain("user_id ")
                .doesNotContain("title TEXT")
                .doesNotContain("description TEXT")
                .doesNotContain("model_response")
                .doesNotContain("chain_of_thought");
    }

    @Test
    void individualReevaluationMigrationIsIdempotentDurableAndFenced()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V482__Create_push_individual_reevaluation_work.sql"
        ));

        assertThat(migration)
                .contains("request_fingerprint ~ '^[0-9a-f]{64}$'")
                .contains("jsonb_typeof(display_metrics_json) = 'object'")
                .contains("CREATE TABLE push_row_evaluation_commands")
                .contains("UNIQUE (project_id, idempotency_key_hash)")
                .contains("trg_push_row_evaluation_commands_append_only")
                .contains("CREATE TABLE push_row_evaluation_jobs")
                .contains("'READY', 'RUNNING', 'RETRY_WAIT', 'COMPLETED', 'FAILED'")
                .contains("trg_push_row_evaluation_jobs_fenced")
                .contains("uq_push_row_evaluations_active_origin")
                .contains("command.command_type = 'TECHNICAL_RETRY'")
                .contains("job.status = 'READY'")
                .contains("REVOKE ALL ON TABLE")
                .doesNotContain("raw_idempotency_key");
    }

    @Test
    void individualAuditMigrationExtendsOnlyClosedCommandAndAttemptShapes()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V484__Register_push_individual_audit_lifecycle.sql"
        ));

        assertThat(migration)
                .contains("producer_id = 'pushquality-boundary'")
                .contains("source_system = 'pushquality'")
                .contains("source_sequence = 0")
                .contains(
                        "source_record_type = "
                                + "'push_row_evaluation_command'"
                )
                .contains(
                        "source_record_type = "
                                + "'push_row_evaluation_attempt'"
                )
                .contains("'pushquality.row_evaluation.started'")
                .contains(
                        "'pushquality.row_evaluation.retry_requested'"
                )
                .contains("'pushquality.row_evaluation.completed'")
                .contains("'pushquality.row_evaluation.failed'")
                .contains(":ROW_EVALUATION_STARTED$")
                .contains(":ROW_EVALUATION_RETRY_REQUESTED$")
                .contains(":ROW_EVALUATION_COMPLETED$")
                .contains(":ROW_EVALUATION_FAILED$")
                .contains("ck_audit_source_expectation_contract")
                .contains("ck_audit_runtime_receipt_contract")
                .doesNotContain(
                        "idempotency_key", "actor_id", "reason ",
                        "title", "description", "artifact_locator",
                        "model_output", "exception", "stack"
                );
    }

    @Test
    void semanticClusteringRetentionIsProvisionalThenFinalizedExactly()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V500__Finalize_push_semantic_clustering_retention.sql"
        ));

        assertThat(migration)
                .contains(
                        "push_semantic_clustering_runs",
                        "push_semantic_content_embeddings",
                        "ALTER COLUMN retention_deadline DROP NOT NULL",
                        "OLD.retention_deadline IS NULL",
                        "run.source_expires_at = NEW.retention_deadline",
                        "finalize_push_semantic_clustering_retention()",
                        "SECURITY DEFINER",
                        "REVOKE ALL ON FUNCTION"
                )
                .doesNotContain(
                        "interval '7 days'",
                        "started_at +",
                        "user_id",
                        "title TEXT",
                        "description TEXT"
                );
    }

    @Test
    void userDeletionShortensAllSemanticRetentionDeadlinesAtomically()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V502__Allow_push_semantic_retention_shortening_on_user_deletion.sql"
        ));

        assertThat(migration)
                .contains(
                        "NEW.deleted_at IS NOT NULL",
                        "OLD.deleted_at IS NULL",
                        "NEW.retention_deadline < OLD.retention_deadline",
                        "push_semantic_clustering_runs",
                        "push_semantic_content_embeddings",
                        "IS DISTINCT FROM NEW.source_expires_at",
                        "SECURITY DEFINER",
                        "REVOKE ALL ON FUNCTION"
                )
                .doesNotContain(
                        "interval '7 days'",
                        "user_id",
                        "title TEXT",
                        "description TEXT"
                );
    }

    @Test
    void semanticArtifactLifecycleMigrationIsDurableFencedAndDiscoverable()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V505__Add_push_semantic_artifact_lifecycle.sql"
        ));

        assertThat(migration)
                .contains(
                        "CREATE TABLE push_semantic_artifact_manifests",
                        "'RESERVED', 'AVAILABLE', 'EXPIRED'",
                        "'DELETE_PENDING'",
                        "'ORPHAN_FENCED'",
                        "write_lease_expires_at",
                        "metadata_committed_at",
                        "protect_push_semantic_artifact_manifest()",
                        "SEMANTIC_BATCH_INPUT",
                        "SEMANTIC_STAGE_RESULT",
                        "push-semantic-filesystem-orphans-v1",
                        "ON CONFLICT (scan_key) DO NOTHING",
                        "REVOKE ALL ON TABLE",
                        "REVOKE ALL ON FUNCTION protect_push_semantic_batch()",
                        "REVOKE DELETE, TRUNCATE"
                )
                .doesNotContain(
                        "user_id",
                        "title TEXT",
                        "description TEXT",
                        "model_response",
                        "chain_of_thought"
                );
    }

    @Test
    void semanticScopeHardeningUsesExpandAuditEnforceValidateContract()
            throws IOException {
        String expand = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V506__Expand_and_audit_push_semantic_scope.sql"
        ));
        String indexes = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V507__Create_push_semantic_scope_indexes.sql"
        ));
        String enforce = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V508__Enforce_push_semantic_scope_not_valid.sql"
        ));
        String contract = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V509__Validate_and_contract_push_semantic_scope.sql"
        ));

        assertThat(expand)
                .contains(
                        "ADD COLUMN project_id UUID",
                        "ADD COLUMN run_id UUID",
                        "bind_push_semantic_stage_attempt_scope()",
                        "PCQG_REF06_AUDIT_BATCH_SCOPE",
                        "PCQG_REF06_AUDIT_STAGE_ATTEMPT_SCOPE",
                        "PCQG_REF06_AUDIT_STAGE_RESULT_SCOPE",
                        "PCQG_REF06_AUDIT_FINDING_LINEAGE_SCOPE",
                        "/semantic/batches/' || batch.artifact_id::text",
                        "/semantic/results/' || result.artifact_id::text"
                );
        assertThat(indexes)
                .contains(
                        "SET LOCAL lock_timeout = '2s'",
                        "uq_push_rows_project_run_identity_ref06",
                        "uq_push_semantic_batches_contract_ref06",
                        "uq_push_semantic_attempts_contract_ref06",
                        "uq_push_semantic_results_scope_identity_ref06"
                );
        assertThat(enforce)
                .contains(
                        "NOT VALID",
                        "fk_push_attempt_batch_scope_ref06",
                        "fk_push_result_attempt_contract_ref06",
                        "fk_push_lineage_source_result_ref06",
                        "chk_push_batch_exact_locator_ref06",
                        "chk_push_result_exact_locator_ref06"
                )
                .doesNotContain("VALIDATE CONSTRAINT");
        assertThat(contract)
                .contains(
                        "VALIDATE CONSTRAINT",
                        "ALTER COLUMN project_id SET NOT NULL",
                        "ALTER COLUMN run_id SET NOT NULL",
                        "DROP CONSTRAINT push_semantic_batches_run_id_fkey",
                        "drop_loose_push_semantic_lineage_fks"
                );
    }

    @Test
    void semanticBudgetLedgerIsAttemptScopedAtomicAndTelemetryAware()
            throws IOException {
        String migration = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V510__Create_push_semantic_budget_ledger.sql"
        ));

        assertThat(migration)
                .contains(
                        "CREATE TABLE push_semantic_budget_scopes",
                        "CREATE TABLE push_semantic_budget_reservations",
                        "attempt_id UUID PRIMARY KEY",
                        "reserve_push_semantic_budget_attempt(",
                        "record_push_semantic_budget_usage(",
                        "pg_advisory_xact_lock",
                        "attempt.status = 'QUEUED'",
                        "WHEN run_reserved_calls >= 2000",
                        "run_reserved_tokens + requested_tokens > 5000000",
                        "WHEN row_reserved_calls >= 19",
                        "row_reserved_tokens + requested_tokens > 32000",
                        "row_verifier_calls >= 8",
                        "row_remediation_calls >= 8",
                        "INTERVAL '2 hours'",
                        "SECURITY DEFINER",
                        "REVOKE ALL ON TABLE",
                        "REVOKE ALL PRIVILEGES ON TABLE",
                        "FROM qa_runtime",
                        "GRANT EXECUTE ON FUNCTION"
                )
                .doesNotContain(
                        "title TEXT",
                        "description TEXT",
                        "prompt_text",
                        "raw_response",
                        "chain_of_thought"
                );
    }
}
