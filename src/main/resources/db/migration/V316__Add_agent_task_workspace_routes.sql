ALTER TABLE agent_task_workspaces
    ADD COLUMN IF NOT EXISTS agent_route_id UUID,
    ADD COLUMN IF NOT EXISTS route_status VARCHAR(40),
    ADD COLUMN IF NOT EXISTS agent_route_json TEXT,
    ADD COLUMN IF NOT EXISTS worktree_lifecycle_json TEXT;

ALTER TABLE agent_task_workspace_checks
    ADD COLUMN IF NOT EXISTS route_step_id VARCHAR(120),
    ADD COLUMN IF NOT EXISTS assigned_agent_id VARCHAR(160);

ALTER TABLE agent_task_workspace_defects
    ADD COLUMN IF NOT EXISTS route_step_id VARCHAR(120),
    ADD COLUMN IF NOT EXISTS assigned_agent_id VARCHAR(160);

CREATE INDEX IF NOT EXISTS idx_agent_task_workspaces_route
    ON agent_task_workspaces(agent_route_id, route_status);

CREATE INDEX IF NOT EXISTS idx_agent_task_workspace_checks_route_step
    ON agent_task_workspace_checks(workspace_id, route_step_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_task_workspace_defects_route_step
    ON agent_task_workspace_defects(workspace_id, route_step_id, created_at DESC);

COMMENT ON COLUMN agent_task_workspaces.agent_route_json IS
    'Frozen agent route snapshot with orchestrator, worker, reviewer and gate steps.';
COMMENT ON COLUMN agent_task_workspaces.worktree_lifecycle_json IS
    'Agent workspace lifecycle evidence: base ref verification, lock, liveness marker, include-list and cleanup policy.';
COMMENT ON COLUMN agent_task_workspace_checks.route_step_id IS
    'Route step that owns this check evidence when written by a worker.';
COMMENT ON COLUMN agent_task_workspace_defects.route_step_id IS
    'Route step that owns this defect evidence when written by a worker.';
