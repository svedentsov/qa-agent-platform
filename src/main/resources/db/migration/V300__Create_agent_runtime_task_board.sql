CREATE TABLE IF NOT EXISTS agent_runtime_task_boards
(
    id UUID PRIMARY KEY,
    tenant_id VARCHAR(120),
    project_id UUID,
    workspace_id VARCHAR(120),
    session_id UUID,
    name VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agent_runtime_tasks
(
    id UUID PRIMARY KEY,
    board_id UUID NOT NULL REFERENCES agent_runtime_task_boards(id) ON DELETE CASCADE,
    parent_task_id UUID REFERENCES agent_runtime_tasks(id) ON DELETE SET NULL,
    status VARCHAR(40) NOT NULL,
    assigned_agent VARCHAR(160),
    capability_profile VARCHAR(40),
    input_payload TEXT,
    result_payload TEXT,
    failure_count INTEGER NOT NULL DEFAULT 0,
    blocked_reason TEXT,
    trace_id VARCHAR(160),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agent_runtime_task_leases
(
    task_id UUID PRIMARY KEY REFERENCES agent_runtime_tasks(id) ON DELETE CASCADE,
    worker_id VARCHAR(160) NOT NULL,
    claimed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    heartbeat_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_agent_runtime_tasks_status'
    ) THEN
        ALTER TABLE agent_runtime_tasks
            ADD CONSTRAINT chk_agent_runtime_tasks_status
            CHECK (status IN ('QUEUED', 'CLAIMED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'BLOCKED', 'CANCELLED')) NOT VALID;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_agent_runtime_tasks_capability_profile'
    ) THEN
        ALTER TABLE agent_runtime_tasks
            ADD CONSTRAINT chk_agent_runtime_tasks_capability_profile
            CHECK (capability_profile IS NULL OR capability_profile IN ('CHAT', 'AGENT', 'TMS', 'CI_CD', 'ADMIN', 'TASK_WORKER', 'WEBHOOK_SAFE')) NOT VALID;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_agent_runtime_task_boards_scope
    ON agent_runtime_task_boards(tenant_id, project_id, workspace_id, session_id);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_tasks_board_status
    ON agent_runtime_tasks(board_id, status, created_at);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_tasks_profile_status
    ON agent_runtime_tasks(capability_profile, status, created_at);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_task_leases_expires
    ON agent_runtime_task_leases(expires_at);
