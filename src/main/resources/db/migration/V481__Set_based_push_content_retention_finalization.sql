-- V480 bounds every lookup, but the terminal trigger still invoked the
-- canonical resolver once (and the immutable guard once again) per revision.
-- At the 100,000-row contract limit that remains unnecessarily expensive.
-- Compute canonical deadlines as one set and reserve the fast guard path for
-- the table-owning SECURITY DEFINER finalizer.  Runtime callers continue to
-- use the independently resolved, fail-closed path.

CREATE OR REPLACE FUNCTION guard_push_content_revision_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_content_revision$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'push content revisions cannot be deleted directly'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.retention_deadline IS NOT NULL
        AND (
            OLD.retention_deadline IS NULL
            OR NEW.retention_deadline < OLD.retention_deadline
        )
        AND OLD.content_visibility = 'AVAILABLE'
        AND (
            to_jsonb(NEW) - 'retention_deadline'
        ) IS NOT DISTINCT FROM (
            to_jsonb(OLD) - 'retention_deadline'
        )
        AND current_user = pg_get_userbyid((
            SELECT relation.relowner
              FROM pg_class relation
             WHERE relation.oid = TG_RELID
        ))
    THEN
        RETURN NEW;
    END IF;

    IF NEW.retention_deadline IS NOT NULL
        AND (
            OLD.retention_deadline IS NULL
            OR NEW.retention_deadline < OLD.retention_deadline
        )
        AND OLD.content_visibility = 'AVAILABLE'
        AND (
            to_jsonb(NEW) - 'retention_deadline'
        ) IS NOT DISTINCT FROM (
            to_jsonb(OLD) - 'retention_deadline'
        )
        AND NEW.retention_deadline = resolve_push_content_revision_retention(
            OLD.project_id,
            OLD.id
        )
    THEN
        RETURN NEW;
    END IF;

    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.origin_row_id IS DISTINCT FROM OLD.origin_row_id
        OR NEW.parent_content_revision_id IS DISTINCT FROM OLD.parent_content_revision_id
        OR NEW.content_hash IS DISTINCT FROM OLD.content_hash
        OR NEW.encrypted_artifact_locator IS DISTINCT FROM OLD.encrypted_artifact_locator
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR NEW.retention_deadline IS DISTINCT FROM OLD.retention_deadline
        OR NOT (
            OLD.content_visibility = NEW.content_visibility
            OR (
                OLD.content_visibility = 'AVAILABLE'
                AND NEW.content_visibility IN ('EXPIRED', 'DELETED')
            )
            OR (
                OLD.content_visibility = 'EXPIRED'
                AND NEW.content_visibility = 'DELETED'
            )
        )
    THEN
        RAISE EXCEPTION 'push content revision facts are immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$guard_content_revision$;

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
    'Set-based owner-only finalization of canonical Push content retention.';
