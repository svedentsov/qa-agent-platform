ALTER TABLE agent_runtime_tasks
    ADD COLUMN IF NOT EXISTS claim_version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE agent_runtime_task_leases
    ADD COLUMN IF NOT EXISTS fencing_token BIGINT NOT NULL DEFAULT 0;

UPDATE agent_runtime_tasks task
SET claim_version = 1
WHERE claim_version = 0
  AND EXISTS (
    SELECT 1 FROM agent_runtime_task_leases lease WHERE lease.task_id = task.id
  );

UPDATE agent_runtime_task_leases lease
SET fencing_token = task.claim_version
FROM agent_runtime_tasks task
WHERE task.id = lease.task_id
  AND lease.fencing_token = 0;

CREATE INDEX IF NOT EXISTS idx_agent_runtime_tasks_claim_version
    ON agent_runtime_tasks(id, status, claim_version);

COMMENT ON COLUMN agent_runtime_tasks.claim_version IS
    'Monotonic claim generation. Every successful claim increments it; stale workers cannot close a newer generation.';

COMMENT ON COLUMN agent_runtime_task_leases.fencing_token IS
    'Claim generation copied from agent_runtime_tasks.claim_version and required by heartbeat/running/terminal CAS operations.';
