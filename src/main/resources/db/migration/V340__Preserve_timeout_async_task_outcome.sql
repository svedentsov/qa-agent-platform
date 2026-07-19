-- TIMEOUT is a typed terminal runtime outcome, not an undifferentiated task failure.
-- Repair only legacy rows for which the task diagnostic, assistant projection and every
-- durable native run agree. Genuine operational failures remain FAILED.
WITH exact_timeouts AS (
    SELECT task.id
    FROM async_tasks AS task
    WHERE task.status = 'FAILED'
      AND task.error_message = 'Agent runtime finished with status TIMEOUT.'
      AND EXISTS (
          SELECT 1
          FROM chat_messages AS message
          WHERE message.task_id = task.id
            AND message.role = 'ASSISTANT'
            AND message.runtime_status = 'TIMEOUT'
      )
      AND EXISTS (
          SELECT 1
          FROM agent_runtime_native_runs AS native_run
          WHERE native_run.task_id = task.id
            AND native_run.status = 'TIMEOUT'
      )
      AND NOT EXISTS (
          SELECT 1
          FROM agent_runtime_native_runs AS native_run
          WHERE native_run.task_id = task.id
            AND native_run.status <> 'TIMEOUT'
      )
)
UPDATE async_tasks AS task
SET status = 'TIMEOUT',
    updated_at = now()
FROM exact_timeouts AS timeout
WHERE task.id = timeout.id;
