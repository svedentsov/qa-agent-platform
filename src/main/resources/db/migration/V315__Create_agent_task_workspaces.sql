CREATE TABLE IF NOT EXISTS agent_task_workspaces
(
    id UUID PRIMARY KEY,
    task_board_id UUID REFERENCES agent_runtime_task_boards(id) ON DELETE SET NULL,
    task_id UUID REFERENCES agent_runtime_tasks(id) ON DELETE SET NULL,
    task_title VARCHAR(255),
    status VARCHAR(40) NOT NULL,
    repo_root TEXT NOT NULL,
    worktree_path TEXT NOT NULL,
    base_ref VARCHAR(255) NOT NULL,
    branch_name VARCHAR(255) NOT NULL,
    runtime_mode_id VARCHAR(80) NOT NULL,
    runtime_mode_fingerprint VARCHAR(120) NOT NULL,
    runtime_profile_status VARCHAR(40) NOT NULL,
    runtime_profile_json TEXT NOT NULL,
    created_by VARCHAR(160),
    last_run_id UUID,
    cleanup_required BOOLEAN NOT NULL DEFAULT FALSE,
    failure_type VARCHAR(120),
    failure_message TEXT,
    warnings_json TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agent_task_workspace_events
(
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE CASCADE,
    event_type VARCHAR(80) NOT NULL,
    actor VARCHAR(160),
    reason TEXT,
    status_before VARCHAR(40),
    status_after VARCHAR(40),
    details_json TEXT,
    evidence_refs_json TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agent_task_workspace_checks
(
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE CASCADE,
    check_type VARCHAR(80) NOT NULL,
    command TEXT,
    status VARCHAR(40) NOT NULL,
    exit_code INTEGER,
    started_at TIMESTAMP WITH TIME ZONE,
    finished_at TIMESTAMP WITH TIME ZONE,
    summary TEXT,
    log_ref TEXT,
    evidence_json TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agent_task_workspace_defects
(
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES agent_task_workspaces(id) ON DELETE CASCADE,
    scenario_id VARCHAR(120),
    severity VARCHAR(20) NOT NULL,
    status VARCHAR(40) NOT NULL,
    observed TEXT,
    expected TEXT,
    fix_summary TEXT,
    retest_status VARCHAR(40),
    evidence_json TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    closed_at TIMESTAMP WITH TIME ZONE
);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_agent_task_workspaces_status'
    ) THEN
        ALTER TABLE agent_task_workspaces
            ADD CONSTRAINT chk_agent_task_workspaces_status
            CHECK (status IN (
                'REQUESTED', 'PREPARING', 'READY', 'RUNNING', 'CHECKING',
                'DEFECT_FOUND', 'READY_FOR_REVIEW', 'MERGE_BLOCKED', 'MERGING',
                'MERGED', 'ABANDONED', 'CLEANED', 'FAILED'
            )) NOT VALID;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_agent_task_workspace_checks_status'
    ) THEN
        ALTER TABLE agent_task_workspace_checks
            ADD CONSTRAINT chk_agent_task_workspace_checks_status
            CHECK (status IN ('PENDING', 'RUNNING', 'PASSED', 'FAILED', 'SKIPPED')) NOT VALID;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_agent_task_workspace_defects_status'
    ) THEN
        ALTER TABLE agent_task_workspace_defects
            ADD CONSTRAINT chk_agent_task_workspace_defects_status
            CHECK (status IN ('OPEN', 'FIXED', 'RETEST_PASSED', 'RETEST_FAILED', 'CLOSED')) NOT VALID;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_agent_task_workspaces_status_updated
    ON agent_task_workspaces(status, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_task_workspaces_task
    ON agent_task_workspaces(task_board_id, task_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_task_workspaces_runtime_mode
    ON agent_task_workspaces(runtime_mode_id, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_task_workspace_events_workspace_created
    ON agent_task_workspace_events(workspace_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_task_workspace_checks_workspace_status
    ON agent_task_workspace_checks(workspace_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_task_workspace_defects_workspace_status
    ON agent_task_workspace_defects(workspace_id, status, created_at DESC);

COMMENT ON TABLE agent_task_workspaces IS 'Isolated Git worktree execution workspaces for agent task runs.';
COMMENT ON TABLE agent_task_workspace_events IS 'Audit timeline for task workspace lifecycle transitions and operator actions.';
COMMENT ON TABLE agent_task_workspace_checks IS 'Evidence-backed checks linked to isolated task workspaces.';
COMMENT ON TABLE agent_task_workspace_defects IS 'UI/test defects and retest status linked to isolated task workspaces.';
