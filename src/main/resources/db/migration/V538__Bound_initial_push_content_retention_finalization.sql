-- The initial terminal transition used the full shared-lineage reconciliation
-- twice.  On a 100k-row run that work exceeded the worker lease even though
-- the initial transition can only introduce or shorten a deadline.  Keep the
-- exact shared-lineage/extension guard for later deadline changes, but use a
-- bounded indexed path while OLD.source_expires_at is still NULL.

CREATE OR REPLACE FUNCTION finalize_push_content_revision_retention()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $finalize_content_retention$
DECLARE
    attempted_extension BOOLEAN;
BEGIN
    IF NEW.source_expires_at IS NULL
        OR NEW.status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
    THEN
        RETURN NEW;
    END IF;

    IF OLD.source_expires_at IS NULL THEN
        UPDATE push_content_revisions revision
           SET retention_deadline = NEW.source_expires_at
          FROM push_row_evaluations evaluation
         WHERE evaluation.project_id = NEW.project_id
           AND evaluation.source_run_id = NEW.id
           AND revision.id = evaluation.content_revision_id
           AND revision.project_id = NEW.project_id
           AND revision.content_visibility = 'AVAILABLE'
           AND (
               revision.retention_deadline IS NULL
               OR NEW.source_expires_at < revision.retention_deadline
           );

        UPDATE push_content_revisions revision
           SET retention_deadline = NEW.source_expires_at
          FROM push_evaluation_rows evaluation_row
         WHERE evaluation_row.project_id = NEW.project_id
           AND evaluation_row.run_id = NEW.id
           AND revision.project_id = evaluation_row.project_id
           AND revision.origin_row_id = evaluation_row.origin_row_id
           AND revision.content_hash = evaluation_row.content_hash
           AND revision.content_visibility = 'AVAILABLE'
           AND (
               revision.retention_deadline IS NULL
               OR NEW.source_expires_at < revision.retention_deadline
           );

        RETURN NEW;
    END IF;

    WITH target_revision_ids AS MATERIALIZED (
        SELECT evaluation.content_revision_id AS id
          FROM push_row_evaluations evaluation
         WHERE evaluation.project_id = NEW.project_id
           AND evaluation.source_run_id = NEW.id

        UNION

        SELECT revision.id
          FROM push_evaluation_rows evaluation_row
          JOIN push_content_revisions revision
            ON revision.project_id = evaluation_row.project_id
           AND revision.origin_row_id = evaluation_row.origin_row_id
           AND revision.content_hash = evaluation_row.content_hash
         WHERE evaluation_row.project_id = NEW.project_id
           AND evaluation_row.run_id = NEW.id
    ),
    target_revisions AS MATERIALIZED (
        SELECT revision.id,
               revision.project_id,
               revision.origin_row_id,
               revision.content_hash,
               revision.retention_deadline
          FROM target_revision_ids target
          JOIN push_content_revisions revision
            ON revision.id = target.id
         WHERE revision.content_visibility = 'AVAILABLE'
    ),
    linked_root_deadlines AS (
        SELECT target.id,
               root_run.source_expires_at
          FROM target_revisions target
          JOIN push_row_evaluations evaluation
            ON evaluation.project_id = target.project_id
           AND evaluation.content_revision_id = target.id
          JOIN push_evaluation_runs root_run
            ON root_run.project_id = evaluation.project_id
           AND root_run.id = evaluation.root_run_id

        UNION ALL

        SELECT target.id,
               root_run.source_expires_at
          FROM target_revisions target
          JOIN push_evaluation_rows evaluation_row
            ON evaluation_row.project_id = target.project_id
           AND evaluation_row.origin_row_id = target.origin_row_id
           AND evaluation_row.content_hash = target.content_hash
          JOIN push_evaluation_runs source_run
            ON source_run.project_id = evaluation_row.project_id
           AND source_run.id = evaluation_row.run_id
          JOIN push_evaluation_runs root_run
            ON root_run.project_id = source_run.project_id
           AND root_run.id = COALESCE(source_run.root_run_id, source_run.id)
    ),
    canonical_deadlines AS (
        SELECT target.id,
               target.retention_deadline,
               MIN(linked.source_expires_at) AS source_expires_at
          FROM target_revisions target
          LEFT JOIN linked_root_deadlines linked
            ON linked.id = target.id
         GROUP BY target.id, target.retention_deadline
    )
    SELECT EXISTS (
        SELECT 1
          FROM canonical_deadlines deadline
         WHERE deadline.source_expires_at IS NOT NULL
           AND deadline.retention_deadline
               < deadline.source_expires_at
    )
      INTO attempted_extension;

    IF attempted_extension THEN
        RAISE EXCEPTION 'canonical content retention deadline cannot be extended'
            USING ERRCODE = '23514';
    END IF;

    WITH target_revision_ids AS MATERIALIZED (
        SELECT evaluation.content_revision_id AS id
          FROM push_row_evaluations evaluation
         WHERE evaluation.project_id = NEW.project_id
           AND evaluation.source_run_id = NEW.id

        UNION

        SELECT revision.id
          FROM push_evaluation_rows evaluation_row
          JOIN push_content_revisions revision
            ON revision.project_id = evaluation_row.project_id
           AND revision.origin_row_id = evaluation_row.origin_row_id
           AND revision.content_hash = evaluation_row.content_hash
         WHERE evaluation_row.project_id = NEW.project_id
           AND evaluation_row.run_id = NEW.id
    ),
    target_revisions AS MATERIALIZED (
        SELECT revision.id,
               revision.project_id,
               revision.origin_row_id,
               revision.content_hash
          FROM target_revision_ids target
          JOIN push_content_revisions revision
            ON revision.id = target.id
         WHERE revision.content_visibility = 'AVAILABLE'
    ),
    linked_root_deadlines AS (
        SELECT target.id,
               root_run.source_expires_at
          FROM target_revisions target
          JOIN push_row_evaluations evaluation
            ON evaluation.project_id = target.project_id
           AND evaluation.content_revision_id = target.id
          JOIN push_evaluation_runs root_run
            ON root_run.project_id = evaluation.project_id
           AND root_run.id = evaluation.root_run_id

        UNION ALL

        SELECT target.id,
               root_run.source_expires_at
          FROM target_revisions target
          JOIN push_evaluation_rows evaluation_row
            ON evaluation_row.project_id = target.project_id
           AND evaluation_row.origin_row_id = target.origin_row_id
           AND evaluation_row.content_hash = target.content_hash
          JOIN push_evaluation_runs source_run
            ON source_run.project_id = evaluation_row.project_id
           AND source_run.id = evaluation_row.run_id
          JOIN push_evaluation_runs root_run
            ON root_run.project_id = source_run.project_id
           AND root_run.id = COALESCE(source_run.root_run_id, source_run.id)
    ),
    canonical_deadlines AS (
        SELECT target.id,
               MIN(linked.source_expires_at) AS source_expires_at
          FROM target_revisions target
          LEFT JOIN linked_root_deadlines linked
            ON linked.id = target.id
         GROUP BY target.id
    )
    UPDATE push_content_revisions revision
       SET retention_deadline = deadline.source_expires_at
      FROM canonical_deadlines deadline
     WHERE revision.id = deadline.id
       AND deadline.source_expires_at IS NOT NULL
       AND (
           revision.retention_deadline IS NULL
           OR deadline.source_expires_at < revision.retention_deadline
       );

    RETURN NEW;
END
$finalize_content_retention$;

REVOKE ALL ON FUNCTION finalize_push_content_revision_retention()
    FROM PUBLIC;

COMMENT ON FUNCTION finalize_push_content_revision_retention() IS
    'Bounded initial and exact subsequent finalization of canonical Push content retention.';
