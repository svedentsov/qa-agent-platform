-- Runs created before terminal retention deadlines became mandatory can reach
-- AGGREGATING with NULL deadlines on every content revision.  Backfill those
-- rows outside the fenced worker transaction so recovery of a large run does
-- not spend its lease writing historical metadata.

WITH active_revision_deadlines AS MATERIALIZED (
    SELECT evaluation.content_revision_id AS revision_id,
           MIN(COALESCE(
               run.retention_deadline,
               run.uploaded_at + interval '7 days'
           )) AS retention_deadline
      FROM push_row_evaluations evaluation
      JOIN push_evaluation_runs run
        ON run.project_id = evaluation.project_id
       AND run.id = evaluation.source_run_id
     WHERE run.status IN ('VALIDATING', 'EVALUATING', 'AGGREGATING')
       AND run.deleted_at IS NULL
     GROUP BY evaluation.content_revision_id
)
UPDATE push_content_revisions revision
   SET retention_deadline = deadline.retention_deadline
  FROM active_revision_deadlines deadline
 WHERE revision.id = deadline.revision_id
   AND revision.content_visibility = 'AVAILABLE'
   AND revision.retention_deadline IS NULL
   AND deadline.retention_deadline IS NOT NULL;

COMMENT ON COLUMN push_content_revisions.retention_deadline IS
    'Canonical non-extending deadline; active legacy NULL values are backfilled before worker recovery.';
