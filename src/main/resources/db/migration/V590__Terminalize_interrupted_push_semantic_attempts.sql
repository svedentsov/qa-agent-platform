-- Close semantic attempts whose owning process disappeared after the parent
-- run had already reached a terminal state. Runtime recovery now performs the
-- same transition before replay/retry; this migration repairs historical rows
-- created before that invariant existed.

WITH interrupted AS (
    SELECT attempt.id,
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
   SET status = 'RETRYABLE_FAILURE',
       failure_reason_code = 'UNKNOWN_RUNTIME_FAILURE',
       output_fingerprint = NULL,
       latency_millis = GREATEST(
           0,
           FLOOR(
               EXTRACT(EPOCH FROM (
                   interrupted.terminal_at - attempt.started_at
               )) * 1000
           )::BIGINT
       ),
       completed_at = interrupted.terminal_at
  FROM interrupted
 WHERE attempt.id = interrupted.id
   AND attempt.status IN ('QUEUED', 'RUNNING');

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
END
$$;
