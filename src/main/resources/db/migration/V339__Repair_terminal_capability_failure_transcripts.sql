-- A terminal explicit capability call could be grounded a second time after its FAILURE
-- observation. The synthetic grounding-repair iteration was not a durable checkpoint, so a
-- subsequent planner-repair CAS failed and the stream cancellation race left the owning task
-- CANCELLED while the native run remained RUNNING.
--
-- Repair only the fully proven shape: the final durable event is the observed contract failure
-- of the matching explicit terminal CALL_AGENT decision, every pending decision has an
-- observation, and no terminal event exists. This deliberately excludes ordinary user
-- cancellations, unobserved side effects, provider failures, and non-terminal planner calls.
WITH eligible AS MATERIALIZED (
    SELECT native_run.run_id,
           native_run.session_id,
           native_run.branch_id,
           native_run.turn_id,
           native_run.task_id,
           COALESCE(
               NULLIF(last_event.payload #>> '{observation,summary}', ''),
               'Capability execution failed.'
           ) AS final_answer
    FROM agent_runtime_native_runs AS native_run
    JOIN async_tasks AS task
      ON task.id = native_run.task_id
    JOIN LATERAL (
        SELECT event.*
        FROM agent_runtime_native_events AS event
        WHERE event.run_id = native_run.run_id
        ORDER BY event.sequence DESC
        LIMIT 1
    ) AS last_event ON TRUE
    JOIN agent_runtime_native_events AS decision_event
      ON decision_event.run_id = native_run.run_id
     AND decision_event.tool_call_id = last_event.tool_call_id
     AND decision_event.event_type = 'DECISION_PENDING'
    WHERE task.status = 'CANCELLED'
      AND task.error_message IS NULL
      AND native_run.status IN ('RUNNING', 'RESUME_PENDING')
      AND native_run.terminal_at IS NULL
      AND last_event.event_type = 'OBSERVATION_COMMITTED'
      AND last_event.outcome_status = 'FAILURE'
      AND last_event.failure_code = 'CAPABILITY_FAILURE'
      AND decision_event.payload #>> '{decision,type}' = 'CALL_AGENT'
      AND decision_event.payload #>> '{decision,arguments,terminalAnswer}' = 'true'
      AND decision_event.payload #>> '{decision,arguments,explicitAgentCall}' = 'true'
      AND decision_event.payload #>> '{decision,arguments,terminalFailureReason}' =
          'EXPLICIT_AGENT_CALL_FAILURE'
      AND last_event.payload #>> '{observation,details,terminalAnswer}' = 'true'
      AND last_event.payload #>> '{observation,details,terminalAnswerReason}' =
          'EXPLICIT_AGENT_CALL_FAILURE'
      AND last_event.payload #>> '{observation,details,contractValidation}' =
          'missing_required_fields'
      AND last_event.payload #>> '{observation,details,controlledObservation}' = 'true'
      AND NOT EXISTS (
          SELECT 1
          FROM agent_runtime_native_events AS terminal_event
          WHERE terminal_event.run_id = native_run.run_id
            AND terminal_event.event_type = 'RUN_TERMINAL'
      )
      AND NOT EXISTS (
          SELECT 1
          FROM agent_runtime_native_events AS pending_decision
          WHERE pending_decision.run_id = native_run.run_id
            AND pending_decision.event_type = 'DECISION_PENDING'
            AND NOT EXISTS (
                SELECT 1
                FROM agent_runtime_native_events AS observation
                WHERE observation.run_id = pending_decision.run_id
                  AND observation.tool_call_id = pending_decision.tool_call_id
                  AND observation.event_type = 'OBSERVATION_COMMITTED'
            )
      )
    FOR UPDATE OF native_run, task
),
repaired_tasks AS (
    UPDATE async_tasks AS task
       SET status = 'FAILED',
           error_message = 'Agent runtime finished with status FAILED.',
           updated_at = now()
      FROM eligible
     WHERE task.id = eligible.task_id
       AND task.status = 'CANCELLED'
       AND task.error_message IS NULL
    RETURNING task.id
),
repaired_runs AS (
    UPDATE agent_runtime_native_runs AS native_run
       SET next_sequence = native_run.next_sequence + 1,
           status = 'FAILED',
           final_answer = eligible.final_answer,
           failure_code = 'FAILED',
           terminal_at = now(),
           lease_owner = NULL,
           lease_token = NULL,
           lease_expires_at = NULL
      FROM eligible
      JOIN repaired_tasks AS repaired_task
        ON repaired_task.id = eligible.task_id
     WHERE native_run.run_id = eligible.run_id
       AND native_run.status IN ('RUNNING', 'RESUME_PENDING')
       AND native_run.terminal_at IS NULL
    RETURNING native_run.run_id,
              native_run.session_id,
              native_run.branch_id,
              native_run.turn_id,
              native_run.task_id,
              native_run.next_sequence,
              native_run.final_answer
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
       repaired_run.run_id,
       repaired_run.session_id,
       repaired_run.branch_id,
       repaired_run.turn_id,
       repaired_run.task_id,
       repaired_run.next_sequence,
       'RUN_TERMINAL',
       'TERMINAL',
       'FAILED',
       'FAILED',
       jsonb_build_object(
           'answer', repaired_run.final_answer,
           'status', 'FAILED',
           'failureCode', 'FAILED',
           'reason', 'terminal_capability_contract_failure',
           'repair', 'V339'
       )
FROM repaired_runs AS repaired_run;
