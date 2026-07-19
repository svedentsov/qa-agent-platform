-- CONTROLLED_STOP is a typed, terminal runtime outcome. Before TaskStatus gained the
-- same value, the workflow boundary had to persist it as FAILED. Repair only rows for
-- which the async-task diagnostic, assistant message and native transcript all agree;
-- this deliberately leaves genuine operational failures untouched.
WITH exact_controlled_stops AS (
    SELECT task.id
    FROM async_tasks AS task
    WHERE task.status = 'FAILED'
      AND task.error_message = 'Agent runtime finished with status CONTROLLED_STOP.'
      AND EXISTS (
          SELECT 1
          FROM chat_messages AS message
          WHERE message.task_id = task.id
            AND message.role = 'ASSISTANT'
            AND message.runtime_status = 'CONTROLLED_STOP'
      )
      AND EXISTS (
          SELECT 1
          FROM agent_runtime_native_runs AS native_run
          WHERE native_run.task_id = task.id
            AND native_run.status = 'CONTROLLED_STOP'
      )
      AND NOT EXISTS (
          SELECT 1
          FROM agent_runtime_native_runs AS native_run
          WHERE native_run.task_id = task.id
            AND native_run.status <> 'CONTROLLED_STOP'
      )
)
UPDATE async_tasks AS task
SET status = 'CONTROLLED_STOP',
    error_message = NULL,
    updated_at = now()
FROM exact_controlled_stops AS controlled_stop
WHERE task.id = controlled_stop.id;

-- A repairable planner checkpoint is persisted as a FAILURE observation so that replay can
-- reproduce the retry. It must not poison a later authoritative COMPLETED outcome. Repair the
-- derived trajectory artifacts only when every durable outcome agrees on COMPLETED and every
-- failure-shaped trace event is an explicitly repairable planner checkpoint.
WITH completed_repaired_trajectories AS (
    SELECT trajectory.id,
           (
               SELECT jsonb_agg(
                       CASE assertion->>'type'
                           WHEN 'status' THEN jsonb_set(
                                   assertion,
                                   '{expected}',
                                   to_jsonb('COMPLETED'::text),
                                   true
                               )
                           WHEN 'fixtureType' THEN jsonb_set(
                                   assertion,
                                   '{expected}',
                                   to_jsonb('successful-turn'::text),
                                   true
                               )
                           ELSE assertion
                       END
                       ORDER BY ordinal
               )
               FROM jsonb_array_elements(
                       trajectory.replay_fixture_json->'regressionAssertions'
                    ) WITH ORDINALITY AS assertions(assertion, ordinal)
           ) AS regression_assertions
    FROM agent_runtime_trajectories AS trajectory
    JOIN async_tasks AS task
      ON task.id = trajectory.task_id
    JOIN chat_messages AS message
      ON message.id = trajectory.assistant_message_id
    WHERE trajectory.status = 'FAILED'
      AND trajectory.contains_error
      AND task.status = 'COMPLETED'
      AND message.role = 'ASSISTANT'
      AND message.runtime_status = 'COMPLETED'
      AND jsonb_typeof(trajectory.trace_json) = 'array'
      AND jsonb_typeof(trajectory.replay_fixture_json) = 'object'
      AND jsonb_typeof(trajectory.replay_fixture_json->'regressionAssertions') = 'array'
      AND jsonb_array_length(trajectory.replay_fixture_json->'regressionAssertions') > 0
      AND jsonb_typeof(trajectory.eval_summary_json) = 'object'
      AND COALESCE(
              trajectory.trace_json->-1->>'runtimeStatus',
              trajectory.trace_json->-1->'details'->>'runtimeStatus',
              trajectory.trace_json->-1->'details'->'details'->>'runtimeStatus'
          ) = 'COMPLETED'
      AND EXISTS (
          SELECT 1
          FROM agent_runtime_native_runs AS native_run
          WHERE native_run.task_id = trajectory.task_id
            AND native_run.status = 'COMPLETED'
      )
      AND NOT EXISTS (
          SELECT 1
          FROM agent_runtime_native_runs AS native_run
          WHERE native_run.task_id = trajectory.task_id
            AND native_run.status <> 'COMPLETED'
      )
      AND EXISTS (
          SELECT 1
          FROM jsonb_array_elements(trajectory.trace_json) AS trace(event)
          WHERE lower(trace.event->'details'->>'capabilityName') = 'runtime_planner_repair'
            AND upper(trace.event->'details'->>'status') = 'FAILURE'
            AND lower(COALESCE(
                    trace.event->'details'->>'repairable',
                    trace.event->'details'->'details'->>'repairable',
                    'false'
                )) = 'true'
      )
      AND NOT EXISTS (
          SELECT 1
          FROM jsonb_array_elements(trajectory.trace_json) AS trace(event)
          WHERE (
                    lower(COALESCE(trace.event->>'event', trace.event->>'eventType', ''))
                        ~ '(error|failed|failure)'
                 OR upper(COALESCE(trace.event->>'status', '')) IN ('FAILURE', 'FAILED', 'ERROR')
                 OR upper(COALESCE(trace.event->'details'->>'status', '')) IN ('FAILURE', 'FAILED', 'ERROR')
                 OR upper(COALESCE(trace.event->'details'->'details'->>'status', '')) IN ('FAILURE', 'FAILED', 'ERROR')
                 OR trace.event ?| ARRAY['errorType', 'errorCode', 'errorMessage']
                 OR trace.event->'details' ?| ARRAY['errorType', 'errorCode', 'errorMessage']
                 OR trace.event->'details'->'details' ?| ARRAY['errorType', 'errorCode', 'errorMessage']
              )
            AND NOT (
                    lower(trace.event->'details'->>'capabilityName') = 'runtime_planner_repair'
                AND upper(trace.event->'details'->>'status') = 'FAILURE'
                AND lower(COALESCE(
                        trace.event->'details'->>'repairable',
                        trace.event->'details'->'details'->>'repairable',
                        'false'
                    )) = 'true'
            )
      )
      AND NOT EXISTS (
          SELECT 1
          FROM jsonb_array_elements(trajectory.trace_json) AS trace(event)
          WHERE COALESCE(
                    trace.event->>'runtimeStatus',
                    trace.event->'details'->>'runtimeStatus',
                    trace.event->'details'->'details'->>'runtimeStatus',
                    ''
                ) IN (
                    'CONTROLLED_STOP', 'PROVIDER_ERROR', 'BUDGET_EXHAUSTED',
                    'TIMEOUT', 'CANCELLED', 'INCOMPLETE', 'FAILED'
                )
      )
)
UPDATE agent_runtime_trajectories AS trajectory
SET status = 'COMPLETED',
    contains_error = FALSE,
    replay_fixture_json = jsonb_set(
        jsonb_set(
            jsonb_set(
                jsonb_set(
                    jsonb_set(
                        trajectory.replay_fixture_json,
                        '{status}',
                        to_jsonb('COMPLETED'::text),
                        true
                    ),
                    '{expectedStatus}',
                    to_jsonb('COMPLETED'::text),
                    true
                ),
                '{fixtureType}',
                to_jsonb('successful-turn'::text),
                true
            ),
            '{failureSignals,containsError}',
            'false'::jsonb,
            true
        ),
        '{regressionAssertions}',
        repaired.regression_assertions,
        true
    ),
    eval_summary_json = jsonb_set(
        jsonb_set(
            jsonb_set(
                jsonb_set(
                    trajectory.eval_summary_json,
                    '{status}',
                    to_jsonb('COMPLETED'::text),
                    true
                ),
                '{containsError}',
                'false'::jsonb,
                true
            ),
            '{fixtureType}',
            to_jsonb('successful-turn'::text),
            true
        ),
        '{failureFixture}',
        'false'::jsonb,
        true
    )
FROM completed_repaired_trajectories AS repaired
WHERE trajectory.id = repaired.id;
