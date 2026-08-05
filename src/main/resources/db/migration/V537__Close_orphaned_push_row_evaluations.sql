-- A terminal batch run must not leave an active row revision behind. Such a
-- revision holds uq_push_row_evaluations_active_origin and prevents a later
-- full rescore of the same immutable origin.

UPDATE push_row_evaluations evaluation
   SET status = CASE
           WHEN run.status = 'CANCELLED' THEN 'CANCELLED'
           ELSE 'FAILED'
       END,
       semantic_state = CASE
           WHEN evaluation.semantic_state IN ('QUEUED', 'RUNNING')
               THEN 'FAILED'
           ELSE evaluation.semantic_state
       END,
       failure_code = COALESCE(
           evaluation.failure_code,
           run.failure_code,
           'BATCH_RUN_TERMINATED'
       ),
       completed_at = COALESCE(
           evaluation.completed_at,
           run.completed_at,
           run.updated_at
       ),
       version = evaluation.version + 1
  FROM push_evaluation_runs run
 WHERE run.id = evaluation.source_run_id
   AND run.project_id = evaluation.project_id
   AND run.status IN ('FAILED', 'CANCELLED')
   AND evaluation.status IN (
       'QUEUED', 'VALIDATING', 'EVALUATING', 'AGGREGATING'
   );
