CREATE TABLE IF NOT EXISTS agent_async_delegations
(
    handle_id UUID PRIMARY KEY,
    parent_execution_id UUID,
    child_execution_id UUID,
    session_id UUID,
    target VARCHAR(160),
    subtask_preview TEXT,
    status VARCHAR(40) NOT NULL,
    result_summary_preview TEXT,
    failure_reason TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_agent_async_delegations_status'
    ) THEN
        ALTER TABLE agent_async_delegations
            ADD CONSTRAINT chk_agent_async_delegations_status
            CHECK (status IN ('RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'REJECTED')) NOT VALID;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_agent_async_delegations_parent_status
    ON agent_async_delegations(parent_execution_id, status, created_at);

CREATE INDEX IF NOT EXISTS idx_agent_async_delegations_session_status
    ON agent_async_delegations(session_id, status, created_at);

CREATE INDEX IF NOT EXISTS idx_agent_async_delegations_status_updated
    ON agent_async_delegations(status, updated_at DESC);

COMMENT ON TABLE agent_async_delegations IS 'Durable audit/recovery state for background child runtime delegation handles.';
COMMENT ON COLUMN agent_async_delegations.session_id IS 'Session scope used to keep recovered handles isolated after JVM restart.';
