-- Repair only the proven legacy cancellation race: the durable UI task is already
-- CANCELLED while its native transcript run is still active. The data-modifying
-- CTE keeps the run checkpoint and its append-only terminal event atomic.
WITH cancelled_runs AS (
    UPDATE agent_runtime_native_runs AS native_run
       SET next_sequence = native_run.next_sequence + 1,
           status = 'CANCELLED',
           failure_code = 'CANCELLED',
           terminal_at = now(),
           lease_owner = NULL,
           lease_token = NULL,
           lease_expires_at = NULL
      FROM async_tasks AS task
     WHERE task.id = native_run.task_id
       AND task.status = 'CANCELLED'
       AND native_run.status IN ('RUNNING', 'RESUME_PENDING', 'PENDING_APPROVAL')
    RETURNING native_run.run_id,
              native_run.session_id,
              native_run.branch_id,
              native_run.turn_id,
              native_run.task_id,
              native_run.next_sequence
)
INSERT INTO agent_runtime_native_events (
    event_id,
    run_id,
    session_id,
    branch_id,
    turn_id,
    task_id,
    sequence,
    event_type,
    action_safety,
    outcome_status,
    failure_code,
    payload
)
SELECT gen_random_uuid(),
       cancelled_run.run_id,
       cancelled_run.session_id,
       cancelled_run.branch_id,
       cancelled_run.turn_id,
       cancelled_run.task_id,
       cancelled_run.next_sequence,
       'RUN_TERMINAL',
       'TERMINAL',
       'CANCELLED',
       'CANCELLED',
       '{"status":"CANCELLED","failureCode":"CANCELLED","reason":"owning_async_task_cancelled","repair":"V335"}'::jsonb
  FROM cancelled_runs AS cancelled_run;
