-- A rejected approval is a typed terminal runtime outcome, not an active approval.
-- V332 originally omitted CONTROLLED_STOP from the PENDING_APPROVAL transition set,
-- which made a correct rejection impossible to persist in the native transcript.
CREATE OR REPLACE FUNCTION enforce_agent_runtime_native_run_update()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.run_id IS DISTINCT FROM OLD.run_id
        OR NEW.session_id IS DISTINCT FROM OLD.session_id
        OR NEW.branch_id IS DISTINCT FROM OLD.branch_id
        OR NEW.turn_id IS DISTINCT FROM OLD.turn_id
        OR NEW.task_id IS DISTINCT FROM OLD.task_id
        OR NEW.schema_version IS DISTINCT FROM OLD.schema_version
        OR NEW.capability_profile IS DISTINCT FROM OLD.capability_profile
        OR NEW.toolset_fingerprint IS DISTINCT FROM OLD.toolset_fingerprint
        OR NEW.seed_payload IS DISTINCT FROM OLD.seed_payload
        OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'agent runtime native run identity/seed is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status NOT IN ('RUNNING', 'RESUME_PENDING', 'PENDING_APPROVAL') THEN
        RAISE EXCEPTION 'terminal agent runtime native run is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'RESUME_PENDING'
        AND NEW.status NOT IN (
            'RESUME_PENDING', 'RUNNING', 'RECOVERY_ACTION_REQUIRED',
            'FAILED', 'CANCELLED', 'TIMEOUT', 'INCOMPLETE'
        ) THEN
        RAISE EXCEPTION 'invalid RESUME_PENDING native run transition'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'PENDING_APPROVAL'
        AND NEW.status NOT IN (
            'PENDING_APPROVAL', 'RUNNING', 'COMPLETED', 'CONTROLLED_STOP',
            'FAILED', 'CANCELLED', 'TIMEOUT', 'INCOMPLETE'
        ) THEN
        RAISE EXCEPTION 'invalid PENDING_APPROVAL native run transition'
            USING ERRCODE = '23514';
    END IF;

    NEW.updated_at := now();
    NEW.optimistic_version := OLD.optimistic_version + 1;
    RETURN NEW;
END;
$$;

-- Repair only historically rejected runtime approvals. Approved actions are not
-- backfilled because a crash around an external side effect has an ambiguous outcome.
CREATE OR REPLACE FUNCTION pg_temp.agent_runtime_try_jsonb(value TEXT)
RETURNS JSONB
LANGUAGE plpgsql
AS $$
BEGIN
    RETURN value::JSONB;
EXCEPTION WHEN OTHERS THEN
    RETURN NULL;
END;
$$;

WITH rejected_approvals AS (
    SELECT approval.id AS approval_id,
           pg_temp.agent_runtime_try_jsonb(approval.context) AS context_json
    FROM pending_approvals AS approval
    WHERE approval.status = 'REJECTED'
      AND approval.context IS NOT NULL
),
eligible AS (
    SELECT native_run.run_id,
           native_run.session_id,
           native_run.branch_id,
           native_run.turn_id,
           native_run.task_id,
           approval_event.tool_call_id,
           rejected.approval_id
    FROM rejected_approvals AS rejected
    JOIN agent_runtime_native_runs AS native_run
      ON native_run.run_id::text = lower(rejected.context_json #>> '{resume,runtimeCorrelation,runId}')
     AND native_run.session_id::text = lower(rejected.context_json #>> '{resume,runtimeCorrelation,sessionId}')
     AND native_run.branch_id::text = lower(rejected.context_json #>> '{resume,runtimeCorrelation,branchId}')
     AND native_run.turn_id::text = lower(rejected.context_json #>> '{resume,runtimeCorrelation,turnId}')
     AND native_run.task_id::text = lower(rejected.context_json #>> '{resume,runtimeCorrelation,taskId}')
    JOIN async_tasks AS task
      ON task.id = native_run.task_id
     AND task.session_id = native_run.session_id
     AND task.status = 'PENDING_APPROVAL'
    JOIN agent_runtime_native_events AS approval_event
      ON approval_event.run_id = native_run.run_id
     AND approval_event.session_id = native_run.session_id
     AND approval_event.branch_id = native_run.branch_id
     AND approval_event.turn_id = native_run.turn_id
     AND approval_event.task_id = native_run.task_id
     AND approval_event.tool_call_id::text = lower(
            rejected.context_json #>> '{resume,runtimeCorrelation,toolCallId}'
         )
     AND approval_event.event_type = 'OBSERVATION_COMMITTED'
     AND approval_event.outcome_status = 'PENDING_APPROVAL'
    WHERE rejected.context_json->>'source' = 'agent-runtime'
      AND native_run.status = 'PENDING_APPROVAL'
    FOR UPDATE OF native_run, task
),
advanced_run AS (
    UPDATE agent_runtime_native_runs AS native_run
       SET next_sequence = native_run.next_sequence + 1,
           status = 'CONTROLLED_STOP',
           final_answer = 'Approval rejected; the gated side effect was not executed.',
           failure_code = 'CONTROLLED_STOP',
           terminal_at = now(),
           lease_owner = NULL,
           lease_token = NULL,
           lease_expires_at = NULL
      FROM eligible
     WHERE native_run.run_id = eligible.run_id
       AND native_run.session_id = eligible.session_id
       AND native_run.branch_id = eligible.branch_id
       AND native_run.turn_id = eligible.turn_id
       AND native_run.task_id = eligible.task_id
       AND native_run.status = 'PENDING_APPROVAL'
    RETURNING native_run.*, eligible.tool_call_id, eligible.approval_id
),
advanced_task AS (
    UPDATE async_tasks AS task
       SET status = 'CONTROLLED_STOP',
           error_message = NULL,
           updated_at = now()
      FROM eligible
     WHERE task.id = eligible.task_id
       AND task.session_id = eligible.session_id
       AND task.status = 'PENDING_APPROVAL'
    RETURNING task.id, task.session_id
)
INSERT INTO agent_runtime_native_events (
    event_id, run_id, session_id, branch_id, turn_id, task_id,
    sequence, event_type, tool_call_id, action_safety, outcome_status,
    failure_code, payload
)
SELECT gen_random_uuid(), advanced_run.run_id, advanced_run.session_id,
       advanced_run.branch_id, advanced_run.turn_id, advanced_run.task_id,
       advanced_run.next_sequence, 'RUN_TERMINAL', advanced_run.tool_call_id,
       'TERMINAL', 'CONTROLLED_STOP', 'CONTROLLED_STOP',
       jsonb_build_object(
           'status', 'CONTROLLED_STOP',
           'reason', 'rejected_approval_terminalized',
           'approvalId', advanced_run.approval_id,
           'repair', 'V338'
       )
FROM advanced_run
JOIN advanced_task
  ON advanced_task.id = advanced_run.task_id
 AND advanced_task.session_id = advanced_run.session_id;
