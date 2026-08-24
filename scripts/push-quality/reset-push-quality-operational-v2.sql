\set ON_ERROR_STOP on

-- Required psql variables:
--   scope_mode = PROJECT | ALL
--   project_id = UUID for PROJECT, empty for ALL
--   allow_stale_active_work = True only for a frozen disposable local runtime
-- The caller must have already produced and confirmed a dry-run manifest.

BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '5min';
SELECT pg_advisory_xact_lock(hashtext('push-quality-operational-v2-reset'));

CREATE TEMP TABLE reset_selected_runs ON COMMIT DROP AS
SELECT id, project_id
  FROM push_evaluation_runs
 WHERE (:'scope_mode' = 'ALL')
    OR (:'scope_mode' = 'PROJECT'
        AND project_id = NULLIF(:'project_id', '')::uuid);

CREATE TEMP TABLE reset_selected_content_revisions ON COMMIT DROP AS
SELECT id
  FROM push_content_revisions
 WHERE (:'scope_mode' = 'ALL')
    OR (:'scope_mode' = 'PROJECT'
        AND project_id = NULLIF(:'project_id', '')::uuid);

CREATE TEMP TABLE reset_selected_dataset_test_runs ON COMMIT DROP AS
SELECT id
  FROM push_quality_dataset_test_runs
 WHERE (:'scope_mode' = 'ALL')
    OR (:'scope_mode' = 'PROJECT'
        AND project_id = NULLIF(:'project_id', '')::uuid);

CREATE TEMP TABLE reset_selected_dataset_quality_runs ON COMMIT DROP AS
SELECT id
  FROM push_quality_dataset_quality_runs
 WHERE (:'scope_mode' = 'ALL')
    OR (:'scope_mode' = 'PROJECT'
        AND project_id = NULLIF(:'project_id', '')::uuid);

CREATE TEMP TABLE reset_selected_semantic_artifacts ON COMMIT DROP AS
SELECT artifact_id
  FROM push_semantic_artifact_manifests
 WHERE (:'scope_mode' = 'ALL')
    OR (:'scope_mode' = 'PROJECT'
        AND project_id = NULLIF(:'project_id', '')::uuid);

CREATE TEMP TABLE reset_execution_policy ON COMMIT DROP AS
SELECT :'allow_stale_active_work' = 'True' AS allow_stale_active_work;

LOCK TABLE push_evaluation_runs IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE push_content_revisions IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE push_quality_dataset_test_runs IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE push_quality_dataset_quality_runs IN SHARE ROW EXCLUSIVE MODE;

DO $reset_guard$
BEGIN
    IF NOT (SELECT allow_stale_active_work FROM reset_execution_policy)
       AND (EXISTS (
        SELECT 1
          FROM push_evaluation_runs run
          JOIN reset_selected_runs selected ON selected.id = run.id
         WHERE run.status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
    ) OR EXISTS (
        SELECT 1
          FROM push_evaluation_jobs job
          JOIN reset_selected_runs selected ON selected.id = job.run_id
         WHERE job.status IN ('QUEUED', 'CLAIMED', 'RETRY_WAIT', 'PAUSED')
    ) OR EXISTS (
        SELECT 1
          FROM push_semantic_stage_attempts attempt
          JOIN reset_selected_runs selected ON selected.id = attempt.run_id
         WHERE attempt.status IN ('QUEUED', 'RUNNING', 'RETRYABLE_FAILURE')
    ) OR EXISTS (
        SELECT 1
          FROM push_quality_dataset_test_runs test_run
          JOIN reset_selected_dataset_test_runs selected
            ON selected.id = test_run.id
         WHERE test_run.status IN ('PREPARING', 'RUNNING')
    ))
    THEN
        RAISE EXCEPTION 'PUSH_QUALITY_RESET_ACTIVE_WORK_PRESENT'
            USING ERRCODE = '55006';
    END IF;
END
$reset_guard$;

-- This table intentionally has no FK to the run so that artifact cleanup can
-- be retried independently. Remove only rows selected by exact artifact UUID.
-- The production lifecycle guard rejects direct deletes by design. This
-- local-only hard reset disables exactly that DELETE trigger inside the
-- transaction; PostgreSQL rolls the DDL back if any later statement fails.
ALTER TABLE push_semantic_artifact_manifests
    DISABLE TRIGGER trg_push_direct_delete_guard;

DELETE FROM push_semantic_artifact_manifests manifest
 USING reset_selected_semantic_artifacts selected
 WHERE manifest.artifact_id = selected.artifact_id;

ALTER TABLE push_semantic_artifact_manifests
    ENABLE TRIGGER trg_push_direct_delete_guard;

DELETE FROM push_quality_dataset_test_run_items item
 USING reset_selected_dataset_test_runs selected
 WHERE item.run_id = selected.id;

DELETE FROM push_quality_dataset_test_runs test_run
 USING reset_selected_dataset_test_runs selected
 WHERE test_run.id = selected.id;

-- Predictions cascade from their quality run; datasets, items, revisions and
-- oracle labels are intentionally not touched.
DELETE FROM push_quality_dataset_quality_runs quality_run
 USING reset_selected_dataset_quality_runs selected
 WHERE quality_run.id = selected.id;

DELETE FROM push_profile_preview_requests preview
 WHERE (:'scope_mode' = 'ALL')
    OR (:'scope_mode' = 'PROJECT'
        AND preview.project_id = NULLIF(:'project_id', '')::uuid);

-- These two retention tables deliberately reject ordinary pre-expiry deletes.
-- A confirmed local hard reset temporarily disables only their named DELETE
-- guards. PostgreSQL restores the guards automatically if this transaction
-- rolls back, and the statements below explicitly re-enable them on success.
ALTER TABLE push_user_context_snapshots
    DISABLE TRIGGER trg_push_user_context_snapshots_immutable;
ALTER TABLE push_user_context_snapshots
    DISABLE TRIGGER trg_push_direct_delete_guard;

DELETE FROM push_user_context_snapshots snapshot
 WHERE (:'scope_mode' = 'ALL')
    OR (:'scope_mode' = 'PROJECT'
        AND snapshot.project_id = NULLIF(:'project_id', '')::uuid);

ALTER TABLE push_user_context_snapshots
    ENABLE TRIGGER trg_push_user_context_snapshots_immutable;
ALTER TABLE push_user_context_snapshots
    ENABLE TRIGGER trg_push_direct_delete_guard;

ALTER TABLE push_project_operational_observations
    DISABLE TRIGGER trg_push_project_operational_observations_immutable;
ALTER TABLE push_project_operational_observations
    DISABLE TRIGGER trg_push_direct_delete_guard;

DELETE FROM push_project_operational_observations observation
 WHERE (:'scope_mode' = 'ALL')
    OR (:'scope_mode' = 'PROJECT'
        AND observation.project_id = NULLIF(:'project_id', '')::uuid);

ALTER TABLE push_project_operational_observations
    ENABLE TRIGGER trg_push_project_operational_observations_immutable;
ALTER TABLE push_project_operational_observations
    ENABLE TRIGGER trg_push_direct_delete_guard;

-- All run-bound children use audited ON DELETE CASCADE relations. The
-- dataset test-run RESTRICT edge was removed above. No broad table clearing is used.
DELETE FROM push_evaluation_runs run
 USING reset_selected_runs selected
 WHERE run.id = selected.id
   AND run.project_id = selected.project_id;

-- Content revisions are private operational artifacts, but are intentionally
-- not owned by a run FK. Delete the exact project selection only after every
-- run-bound reference is gone. The leaf-first loop also handles correction
-- lineage without disabling the self-reference constraint.
ALTER TABLE push_content_revisions
    DISABLE TRIGGER trg_push_content_revisions_immutable;
ALTER TABLE push_content_revisions
    DISABLE TRIGGER trg_push_direct_delete_guard;

DO $reset_content_revisions$
DECLARE
    deleted_count BIGINT;
BEGIN
    LOOP
        DELETE FROM push_content_revisions revision
         USING reset_selected_content_revisions selected
         WHERE revision.id = selected.id
           AND NOT EXISTS (
                SELECT 1
                  FROM push_content_revisions child
                 WHERE child.parent_content_revision_id = revision.id
           );
        GET DIAGNOSTICS deleted_count = ROW_COUNT;
        EXIT WHEN deleted_count = 0;
    END LOOP;

    IF EXISTS (
        SELECT 1
          FROM push_content_revisions revision
          JOIN reset_selected_content_revisions selected
            ON selected.id = revision.id
    ) THEN
        RAISE EXCEPTION 'PUSH_QUALITY_RESET_CONTENT_LINEAGE_BLOCKED'
            USING ERRCODE = '23503';
    END IF;
END
$reset_content_revisions$;

ALTER TABLE push_content_revisions
    ENABLE TRIGGER trg_push_content_revisions_immutable;
ALTER TABLE push_content_revisions
    ENABLE TRIGGER trg_push_direct_delete_guard;

-- The orphan cursor is global, therefore a project-scoped reset must not alter
-- it. An ALL reset restarts the scanner after exact artifact cleanup.
DELETE FROM push_retention_orphan_scan
 WHERE :'scope_mode' = 'ALL';

DO $reset_reconcile$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluation_runs run
          JOIN reset_selected_runs selected ON selected.id = run.id
    ) OR EXISTS (
        SELECT 1
          FROM push_quality_dataset_test_runs test_run
          JOIN reset_selected_dataset_test_runs selected
            ON selected.id = test_run.id
    ) OR EXISTS (
        SELECT 1
          FROM push_quality_dataset_quality_runs quality_run
          JOIN reset_selected_dataset_quality_runs selected
            ON selected.id = quality_run.id
    ) OR EXISTS (
        SELECT 1
          FROM push_semantic_artifact_manifests manifest
          JOIN reset_selected_semantic_artifacts selected
            ON selected.artifact_id = manifest.artifact_id
    ) OR EXISTS (
        SELECT 1
          FROM push_content_revisions revision
          JOIN reset_selected_content_revisions selected
            ON selected.id = revision.id
    )
    THEN
        RAISE EXCEPTION 'PUSH_QUALITY_RESET_RECONCILIATION_FAILED'
            USING ERRCODE = '23514';
    END IF;
END
$reset_reconcile$;

COMMIT;
