-- Cancellation must leave no active semantic child lifecycle behind. The
-- transactional command now enforces this for new cancellations; this
-- forward-only repair closes rows produced before that invariant existed or
-- by a process that disappeared while cancellation was being recorded.

WITH interrupted_attempts AS (
    SELECT attempt.id,
           run.status AS run_status,
           GREATEST(
               attempt.started_at,
               COALESCE(
                   run.completed_at,
                   run.updated_at,
                   clock_timestamp()
               )
           ) AS terminal_at
      FROM push_semantic_stage_attempts attempt
      JOIN push_evaluation_runs run
        ON run.id = attempt.run_id
       AND run.project_id = attempt.project_id
     WHERE attempt.status IN ('QUEUED', 'RUNNING')
       AND run.status IN (
           'COMPLETED',
           'COMPLETED_WITH_WARNINGS',
           'FAILED',
           'CANCELLED'
       )
)
UPDATE push_semantic_stage_attempts attempt
   SET status = CASE
           WHEN interrupted.run_status = 'CANCELLED' THEN 'FAILED'
           ELSE 'RETRYABLE_FAILURE'
       END,
       failure_reason_code = CASE
           WHEN interrupted.run_status = 'CANCELLED' THEN 'CANCELLED'
           ELSE 'UNKNOWN_RUNTIME_FAILURE'
       END,
       output_fingerprint = NULL,
       latency_millis = GREATEST(
           attempt.latency_millis,
           0,
           FLOOR(
               EXTRACT(EPOCH FROM (
                   interrupted.terminal_at - attempt.started_at
               )) * 1000
           )::BIGINT
       ),
       completed_at = interrupted.terminal_at
  FROM interrupted_attempts interrupted
 WHERE attempt.id = interrupted.id
   AND attempt.status IN ('QUEUED', 'RUNNING');

WITH interrupted_evaluations AS (
    SELECT evaluation.id,
           run.status AS run_status,
           run.failure_code AS run_failure_code,
           GREATEST(
               COALESCE(evaluation.started_at, evaluation.created_at),
               COALESCE(
                   run.completed_at,
                   run.updated_at,
                   clock_timestamp()
               )
           ) AS terminal_at
      FROM push_row_evaluations evaluation
      JOIN push_evaluation_runs run
        ON run.id = evaluation.source_run_id
       AND run.project_id = evaluation.project_id
     WHERE evaluation.status IN (
           'QUEUED',
           'VALIDATING',
           'EVALUATING',
           'AGGREGATING'
       )
       AND run.status IN (
           'COMPLETED',
           'COMPLETED_WITH_WARNINGS',
           'FAILED',
           'CANCELLED'
       )
)
UPDATE push_row_evaluations evaluation
   SET status = CASE
           WHEN interrupted.run_status = 'CANCELLED' THEN 'CANCELLED'
           ELSE 'FAILED'
       END,
       semantic_state = CASE
           WHEN evaluation.semantic_state IN ('QUEUED', 'RUNNING')
               THEN 'FAILED'
           ELSE evaluation.semantic_state
       END,
       failure_code = COALESCE(
           evaluation.failure_code,
           interrupted.run_failure_code,
           CASE
               WHEN interrupted.run_status = 'CANCELLED'
                   THEN 'CANCELLED'
               ELSE 'RUN_TERMINATED_DURING_EVALUATION'
           END
       ),
       started_at = COALESCE(
           evaluation.started_at,
           interrupted.terminal_at
       ),
       completed_at = interrupted.terminal_at,
       version = evaluation.version + 1
  FROM interrupted_evaluations interrupted
 WHERE evaluation.id = interrupted.id
   AND evaluation.status IN (
       'QUEUED',
       'VALIDATING',
       'EVALUATING',
       'AGGREGATING'
   );

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_semantic_stage_attempts attempt
          JOIN push_evaluation_runs run
            ON run.id = attempt.run_id
           AND run.project_id = attempt.project_id
         WHERE attempt.status IN ('QUEUED', 'RUNNING')
           AND run.status IN (
               'COMPLETED',
               'COMPLETED_WITH_WARNINGS',
               'FAILED',
               'CANCELLED'
           )
    ) THEN
        RAISE EXCEPTION
            'terminal push runs still own active semantic attempts';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_row_evaluations evaluation
          JOIN push_evaluation_runs run
            ON run.id = evaluation.source_run_id
           AND run.project_id = evaluation.project_id
         WHERE evaluation.status IN (
               'QUEUED',
               'VALIDATING',
               'EVALUATING',
               'AGGREGATING'
           )
           AND run.status IN (
               'COMPLETED',
               'COMPLETED_WITH_WARNINGS',
               'FAILED',
               'CANCELLED'
           )
    ) THEN
        RAISE EXCEPTION
            'terminal push runs still own active row evaluations';
    END IF;
END
$$;
